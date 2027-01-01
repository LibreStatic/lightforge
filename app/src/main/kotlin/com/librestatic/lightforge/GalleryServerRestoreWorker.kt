package com.librestatic.lightforge

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import com.librestatic.lightforge.feature.scheduledbackup.LedgerEntry
import com.librestatic.lightforge.feature.scheduledbackup.ServerCopy
import com.librestatic.lightforge.feature.scheduledbackup.ServerRestoring
import com.librestatic.lightforge.feature.scheduledbackup.UploadLedger
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import com.librestatic.lightforge.feature.scheduledbackup.R as BackupR

/**
 * Brings copies back from a server to the gallery or to a folder of the phone. It only reads the
 * server, never replaces a file on the phone, and goes on from where it was if it is interrupted.
 */
class GalleryServerRestoreWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val server = inputData.getString(ServerKey).orEmpty()
    private val folder = inputData.getString(FolderKey)?.let(Uri::parse)
    private var progress = ServerRestoring(running = true, toFolder = folder != null)
    private var lastUpdate = 0L

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val list = inputData.getString(ListKey)?.let { listFile(applicationContext, it) }
            val copies = runCatching { list!!.readLines().mapNotNull(::decode) }.getOrNull() ?: return@withContext Result.failure()
            val finished = File(list!!.path + ".done")
            val profile = RemoteBackupProfiles.read(applicationContext).firstOrNull { it.id == server }
            if (profile == null || !ownStorageNetworkAllowed(applicationContext)) return@withContext end(list, finished, copies.size)
            // One line per file that was dealt with: an attempt after an interruption skips them.
            val before = runCatching { finished.readLines() }.getOrDefault(emptyList()).associate { it.drop(1) to it.first() }
            progress =
                progress.copy(
                    total = copies.size,
                    done = before.size,
                    restored = before.values.count { it == Restored },
                    alreadyThere = before.values.count { it == There },
                    failed = before.values.count { it == Failed },
                )
            runCatching { setForeground(foreground()) }
            tell(force = true)
            val session = ServerSession.saved(applicationContext, profile)
            try {
                val root = RemotePath.parse(profile.root)
                for (copy in copies) {
                    if (copy.remoteName in before) continue
                    ensureActive()
                    val result =
                        try {
                            if (folder == null && isOnPhone(copy)) There
                            else {
                                bringBack(session, root, copy)
                                Restored
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: RemoteStorageException) {
                            // Without a server there is nothing to try with the rest; the wait may solve it.
                            if (error.failure == RemoteFailure.CONNECTION && runAttemptCount < 5) return@withContext Result.retry()
                            if (error.failure in Hopeless) return@withContext end(list, finished, copies.size)
                            Failed
                        } catch (error: Exception) {
                            android.util.Log.w("ServerRestore", "One copy could not be brought back", error)
                            Failed
                        }
                    finished.appendText("$result${copy.remoteName}\n")
                    progress =
                        progress.copy(
                            done = progress.done + 1,
                            restored = progress.restored + if (result == Restored) 1 else 0,
                            alreadyThere = progress.alreadyThere + if (result == There) 1 else 0,
                            failed = progress.failed + if (result == Failed) 1 else 0,
                        )
                    tell()
                }
            } finally {
                session.close()
            }
            end(list, finished, copies.size)
        }

    /** What was not reached counts as not brought back. */
    private fun end(list: File, finished: File, total: Int): Result {
        list.delete()
        finished.delete()
        progress = progress.copy(running = false, total = total, done = total, failed = total - progress.restored - progress.alreadyThere)
        val context = applicationContext
        val text =
            listOfNotNull(
                    BackupR.plurals.server_restored_count.takeIf { progress.restored > 0 }?.let { it to progress.restored },
                    BackupR.plurals.server_restored_already.takeIf { progress.alreadyThere > 0 }?.let { it to progress.alreadyThere },
                    BackupR.plurals.server_restored_failed.takeIf { progress.failed > 0 }?.let { it to progress.failed },
                )
                .joinToString(" · ") { (id, count) -> context.resources.getQuantityString(id, count, count) }
        context
            .getSystemService(NotificationManager::class.java)
            .notify(
                server,
                DoneId,
                notification()
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(context.getString(if (progress.restored > 0) BackupR.string.server_restored else BackupR.string.server_restored_none))
                    .setContentText(text)
                    .setAutoCancel(true)
                    .build(),
            )
        return Result.success(progress.data())
    }

    private suspend fun tell(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUpdate < 700) return
        lastUpdate = now
        setProgress(progress.data())
        runCatching { setForegroundAsync(foreground()) }
    }

    /** The same photo is still there, or was already brought back. */
    private fun isOnPhone(copy: ServerCopy): Boolean =
        applicationContext.contentResolver
            .query(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.SIZE}=?",
                arrayOf(copy.name, copy.size.toString()),
                null,
            )
            ?.use { it.moveToFirst() } == true

    private suspend fun bringBack(session: ServerSession, root: RemotePath, copy: ServerCopy) {
        if (folder != null) toFolder(session, root, copy, folder) else toGallery(session, root, copy)
    }

    private suspend fun toGallery(session: ServerSession, root: RemotePath, copy: ServerCopy) {
        val resolver = applicationContext.contentResolver
        val mime = mimeOf(copy.name)
        val (collection, directory) =
            when {
                mime.startsWith("video/") ->
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES
                mime.startsWith("image/") ->
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_PICTURES
                mime.startsWith("audio/") ->
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MUSIC
                else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_DOWNLOADS
            }
        val uri =
            resolver.insert(
                collection,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, copy.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$directory/Lightforge")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                },
            ) ?: throw IOException("No place for the file")
        try {
            (resolver.openOutputStream(uri, "w") ?: throw IOException("No output")).use { read(session, root, copy, it) }
            copy.modifiedSeconds?.let { giveDateBack(uri, it) }
            val published = resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            if (published != 1) throw IOException("Not published")
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        remember(uri, copy)
    }

    /** Before it is published, because that is when the phone reads it. A photo with today's date is still better than none. */
    private fun giveDateBack(uri: Uri, seconds: Long) {
        runCatching {
            @Suppress("DEPRECATION")
            val path =
                applicationContext.contentResolver
                    .query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            path?.let { File(it).setLastModified(seconds * 1000) }
        }
    }

    /** It came from the server, so the next backup does not have to send it again. */
    private fun remember(uri: Uri, copy: ServerCopy) {
        if (GalleryScheduledBackupWorker.isRunning(server)) return // it owns the list while it copies
        runCatching {
            val generation =
                applicationContext.contentResolver
                    .query(uri, arrayOf(MediaStore.MediaColumns.GENERATION_MODIFIED), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return
            val ledgers = ScheduledBackupStores.of(applicationContext).ledgers
            val entry = LedgerEntry(copy.remoteName, copy.size.coerceAtLeast(0), System.currentTimeMillis())
            ledgers.save(server, ledgers.load(server).plus(UploadLedger.ledgerKey(ContentUris.parseId(uri), generation), entry))
        }
    }

    private suspend fun toFolder(session: ServerSession, root: RemotePath, copy: ServerCopy, tree: Uri) {
        val resolver = applicationContext.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        // The system gives it another name when there is already a file with this one.
        val uri = DocumentsContract.createDocument(resolver, parent, mimeOf(copy.name), copy.name) ?: throw IOException("No place for the file")
        try {
            (resolver.openOutputStream(uri, "w") ?: throw IOException("No output")).use { read(session, root, copy, it) }
        } catch (error: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw error
        }
    }

    private suspend fun read(session: ServerSession, root: RemotePath, copy: ServerCopy, output: OutputStream) {
        val coroutine = kotlinx.coroutines.currentCoroutineContext()
        session.use { browser ->
            browser.open(root.child(copy.remoteName)).use { source ->
                val buffer = ByteArray(128 * 1024)
                var position = 0L
                while (true) {
                    coroutine.ensureActive()
                    val count = source.read(position, buffer, 0, buffer.size)
                    if (count < 0) break
                    if (count == 0) {
                        if (position >= source.size) break
                        throw RemoteStorageException(RemoteFailure.CONNECTION)
                    }
                    output.write(buffer, 0, count)
                    position += count
                }
                if (position != source.size) throw IOException("The file arrived incomplete")
            }
        }
    }

    private fun notification(): NotificationCompat.Builder {
        val context = applicationContext
        context
            .getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(Channel, context.getString(BackupR.string.server_restore_channel), NotificationManager.IMPORTANCE_LOW)
            )
        return NotificationCompat.Builder(context, Channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
    }

    private fun foreground(): ForegroundInfo {
        val context = applicationContext
        val builder =
            notification()
                .setContentTitle(context.getString(BackupR.string.server_restoring))
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setProgress(progress.total, progress.done, progress.total == 0)
                .addAction(0, context.getString(BackupR.string.server_restore_stop), WorkManager.getInstance(context).createCancelPendingIntent(id))
        if (progress.total > 0) builder.setContentText(context.getString(BackupR.string.server_restoring_count, progress.done, progress.total))
        return ForegroundInfo(ForegroundId + (server.hashCode() and 0xffff), builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        private const val ServerKey = "server"
        private const val ListKey = "list"
        private const val FolderKey = "folder"
        private const val Channel = "server-restore"
        private const val ForegroundId = 0x50020000
        private const val DoneId = 0x50000005
        private const val StaleMillis = 7L * 24 * 60 * 60 * 1000
        private const val Restored = 'r'
        private const val There = 't'
        private const val Failed = 'f'
        private val Hopeless =
            setOf(
                RemoteFailure.CONNECTION,
                RemoteFailure.AUTHENTICATION,
                RemoteFailure.IDENTITY_REQUIRED,
                RemoteFailure.IDENTITY_CHANGED,
                RemoteFailure.CANCELLED,
            )

        private fun name(server: String) = "server-restore-$server"

        private fun listFile(context: Context, id: String) =
            File(context.applicationContext.filesDir, "scheduled-backup/restore-${UUID.fromString(id)}.txt")

        private fun encode(copy: ServerCopy) = "${copy.size}\t${copy.savedAt}\t${copy.remoteName}"

        private fun decode(line: String): ServerCopy? {
            val (size, savedAt, name) = line.split('\t', limit = 3)
            return ServerCopy.of(name, size.toLong(), savedAt.toLong())
        }

        /** [folder] is a tree of the phone that this app may write to; null for the gallery. */
        fun start(context: Context, server: String, copies: List<ServerCopy>, folder: Uri?) {
            val id = UUID.randomUUID().toString()
            // Lists of earlier times that were stopped; one server at a time is the common case.
            File(context.filesDir, "scheduled-backup")
                .listFiles { file -> file.name.startsWith("restore-") && System.currentTimeMillis() - file.lastModified() > StaleMillis }
                ?.forEach { it.delete() }
            listFile(context, id).apply { parentFile?.mkdirs() }.writeText(copies.joinToString("\n", transform = ::encode))
            context.getSystemService(NotificationManager::class.java).cancel(server, DoneId)
            WorkManager.getInstance(context)
                .enqueueUniqueWork(
                    name(server),
                    ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<GalleryServerRestoreWorker>()
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .setInputData(workDataOf(ServerKey to server, ListKey to id, FolderKey to folder?.toString()))
                        .build(),
                )
        }

        fun stop(context: Context, server: String) {
            WorkManager.getInstance(context).cancelUniqueWork(name(server))
        }

        /** The last one, running or finished; null when there never was one. */
        fun state(context: Context, server: String): Flow<ServerRestoring?> =
            WorkManager.getInstance(context.applicationContext).getWorkInfosForUniqueWorkFlow(name(server)).map { infos ->
                val info = infos.lastOrNull() ?: return@map null
                when (info.state) {
                    WorkInfo.State.SUCCEEDED -> info.outputData.restoring(running = false)
                    WorkInfo.State.CANCELLED,
                    WorkInfo.State.FAILED -> info.progress.restoring(running = false).copy(stopped = info.state == WorkInfo.State.CANCELLED)
                    WorkInfo.State.RUNNING -> info.progress.restoring(running = true)
                    WorkInfo.State.ENQUEUED,
                    WorkInfo.State.BLOCKED -> info.progress.restoring(running = true).copy(waiting = true)
                }
            }

        private fun ServerRestoring.data(): Data =
            workDataOf(
                "done" to done,
                "total" to total,
                "restored" to restored,
                "there" to alreadyThere,
                "failed" to failed,
                "folder" to toFolder,
            )

        private fun Data.restoring(running: Boolean) =
            ServerRestoring(
                running = running,
                done = getInt("done", 0),
                total = getInt("total", 0),
                restored = getInt("restored", 0),
                alreadyThere = getInt("there", 0),
                failed = getInt("failed", 0),
                toFolder = getBoolean("folder", false),
            )

        internal fun mimeOf(name: String): String {
            val extension = name.substringAfterLast('.', "").lowercase()
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?: when (extension) {
                    "jxl" -> "image/jxl"
                    "dng" -> "image/x-adobe-dng"
                    "avif" -> "image/avif"
                    "heic" -> "image/heic"
                    "heif" -> "image/heif"
                    "mkv" -> "video/x-matroska"
                    else -> "application/octet-stream"
                }
        }
    }
}
