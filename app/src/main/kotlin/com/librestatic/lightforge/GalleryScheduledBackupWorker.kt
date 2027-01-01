package com.librestatic.lightforge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.Manifest
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.preferences.AudioSettings
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import com.librestatic.lightforge.core.remotestorage.AndroidRemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.OwnStorageConnectionFactory
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import com.librestatic.lightforge.feature.scheduledbackup.BackupAttentionReason
import com.librestatic.lightforge.feature.scheduledbackup.BackupCandidate
import com.librestatic.lightforge.feature.scheduledbackup.BackupMediaSource
import com.librestatic.lightforge.feature.scheduledbackup.BackupRun
import com.librestatic.lightforge.feature.scheduledbackup.BackupRunEnd
import com.librestatic.lightforge.feature.scheduledbackup.BackupRunState
import com.librestatic.lightforge.feature.scheduledbackup.EngineOutcome
import com.librestatic.lightforge.feature.scheduledbackup.OpenedBackupMedia
import com.librestatic.lightforge.feature.scheduledbackup.ScheduledBackupEngine
import com.librestatic.lightforge.feature.scheduledbackup.ServerSettingsUpload
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.librestatic.lightforge.feature.scheduledbackup.R as BackupR

/**
 * Runs the scheduled own-server backup. Cancelling is done through [cancelRunning] (not by
 * cancelling the work id), because cancelling a periodic work id would end the whole schedule.
 */
class GalleryScheduledBackupWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    private var lastForegroundUpdate = 0L

    override suspend fun doWork(): Result {
        // Work saved by a version that kept one schedule for the whole app has no server to go to.
        val server = inputData.getString(ScheduledBackupInstaller.ServerKey) ?: return Result.success()
        // One run per server; another one of the same server waits for its turn.
        if (!running.add(server)) return Result.retry()
        try {
            return withContext(Dispatchers.IO) { run(server) }
        } finally {
            active.remove(server)
            running.remove(server)
        }
    }

    private val server: String
        get() = inputData.getString(ScheduledBackupInstaller.ServerKey).orEmpty()

    private suspend fun run(server: String): Result {
        val context = applicationContext
        val stores = ScheduledBackupStores.of(context)
        val schedule = stores.schedule(server).schedule.value.copy(profileId = server)
        val status = stores.status(server)
        val chosenFile = inputData.getString(ScheduledBackupInstaller.ChosenKey)?.let { ScheduledBackupStores.chosen(context, it) }
        val chosen = chosenFile?.let { file -> runCatching { file.readLines().map(String::toLong).toSet() }.getOrNull() ?: return Result.success() }
        val database = GalleryDatabaseFactory.open(context)
        val created =
            ScheduledBackupEngine(
                OwnStorageConnectionFactory(),
                AndroidRemoteCredentialVault(context),
                { RemoteBackupProfiles.read(context) },
                RoomBackupMediaSource(
                    context,
                    database.libraryDao(),
                    audio = { audioForBackup(GallerySettingsRepository(context).settings.first().audio, database.audioDao()::backupItems) },
                ),
                stores.ledgers,
                status,
                { ownStorageNetworkAllowed(context) },
                locationGranted = {
                    context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) ==
                        PackageManager.PERMISSION_GRANTED
                },
                history = stores.history(server),
                unfinished = stores.unfinished(server),
                remover = { profile, names -> removeUnfinished(context, profile, names) },
                settings =
                    ServerSettingsUpload(stores.settingsSent(server)) {
                        // No time of writing in it: the same settings give the same file, which is not sent again.
                        settingsBackupFile(
                            context,
                            GallerySettingsRepository(context).exportJson(),
                            database.libraryDao().favoriteMediaForBackup(),
                            createdAtMillis = 0,
                        ).toByteArray(Charsets.UTF_8)
                    },
            )
        active[server] = created
        userStopped.remove(server)
        context.getSystemService(NotificationManager::class.java).cancel(server, PausedId)
        runCatching { setForeground(foreground(0, 0)) }
        val outcome = coroutineScope {
            // WorkManager stops a worker by cancelling this coroutine: cancellation, constraints no
            // longer met and the Android 15 dataSync time limit (STOP_REASON_FOREGROUND_SERVICE_TIMEOUT)
            // all arrive here. Abort the network transfer too; the ledger is written per item and
            // WorkManager keeps the periodic work, so the next window resumes where this one stopped.
            val watcher = launch {
                try {
                    awaitCancellation()
                } finally {
                    if (isStopped) created.cancel()
                }
            }
            try {
                created.run(schedule, runAttemptCount, chosen) { done, total, _ ->
                    val now = System.currentTimeMillis()
                    if (now - lastForegroundUpdate >= 1_000) {
                        lastForegroundUpdate = now
                        runCatching { setForegroundAsync(foreground(done, total)) }
                    }
                }
            } catch (e: CancellationException) {
                markInterruptedIfSystemStop(status)
                stores.history(server).add(
                    BackupRun(
                        System.currentTimeMillis(),
                        BackupRunEnd.Interrupted,
                        status.status.value.itemsCopied,
                        status.status.value.pending,
                    )
                )
                throw e
            } finally {
                watcher.cancel()
            }
        }
        if (outcome !is EngineOutcome.Retry && chosenFile != null) chosenFile.delete()
        return when (outcome) {
            is EngineOutcome.Success -> {
                notifyDone(outcome.copied, outcome.failed)
                Result.success()
            }
            EngineOutcome.Retry -> Result.retry()
            EngineOutcome.GiveUp -> Result.success()
            is EngineOutcome.NeedsAttention -> {
                notifyAttention(outcome.reason)
                Result.success()
            }
            is EngineOutcome.Cancelled -> {
                markInterruptedIfSystemStop(status)
                Result.success()
            }
        }
    }

    /**
     * A stop that was not the user's Cancel (that goes through [cancelRunning]): the system's
     * foreground-service time limit, constraints no longer met. Keeps how many items are left so the
     * app can offer to continue; the periodic schedule goes on from the ledger by itself.
     */
    private fun markInterruptedIfSystemStop(status: com.librestatic.lightforge.feature.scheduledbackup.BackupStatusStore) {
        if (!isStopped || server in userStopped) return
        status.update {
            it.copy(
                state = BackupRunState.Interrupted,
                attention = null,
                pending = (it.progressTotal - it.progressDone).coerceAtLeast(0),
            )
        }
        val left = status.status.value.pending
        val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) stopReason else WorkInfo.STOP_REASON_UNKNOWN
        val text =
            when (interruptionKind(reason, left)) {
                InterruptionKind.Timeout ->
                    applicationContext.getString(BackupR.string.sb_notif_paused_timeout, left)
                InterruptionKind.Generic ->
                    applicationContext.getString(BackupR.string.sb_notif_paused, left)
                InterruptionKind.NothingLeft ->
                    applicationContext.getString(BackupR.string.sb_notif_paused_generic)
            }
        applicationContext
            .getSystemService(NotificationManager::class.java)
            .notify(server, PausedId, simple(applicationContext.getString(BackupR.string.sb_notif_title), text))
    }

    private fun channel(): String {
        val context = applicationContext
        context
            .getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    ChannelId,
                    context.getString(BackupR.string.sb_notif_channel),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        return ChannelId
    }

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun foreground(done: Int, total: Int): ForegroundInfo {
        val context = applicationContext
        val cancel =
            PendingIntent.getBroadcast(
                context,
                foregroundId(),
                Intent(context, ScheduledBackupCancelReceiver::class.java)
                    .setPackage(context.packageName)
                    .putExtra(ScheduledBackupInstaller.ServerKey, server),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val builder =
            NotificationCompat.Builder(context, channel())
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(context.getString(BackupR.string.sb_notif_title))
                .setContentIntent(openApp())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .addAction(0, context.getString(BackupR.string.sb_notif_cancel), cancel)
        if (total > 0) {
            builder
                .setContentText(context.getString(BackupR.string.sb_notif_progress, done, total))
                .setProgress(total, done, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return ForegroundInfo(foregroundId(), builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    /** Two servers can copy at the same time, each with its own notification. */
    private fun foregroundId() = ForegroundId + (server.hashCode() and 0xffff)

    private fun notifyDone(copied: Int, failed: Int) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.cancel(server, AttentionId)
        manager.cancel(server, PausedId)
        if (copied == 0 && failed == 0) return
        val text =
            if (failed == 0) applicationContext.getString(BackupR.string.sb_notif_done, copied)
            else applicationContext.getString(BackupR.string.sb_notif_done_failed, copied, failed)
        manager.notify(server, DoneId, simple(applicationContext.getString(BackupR.string.sb_notif_title), text))
    }

    private fun notifyAttention(reason: BackupAttentionReason) {
        val context = applicationContext
        val label =
            context.getString(
                when (reason) {
                    BackupAttentionReason.Credentials -> BackupR.string.sb_attention_credentials
                    BackupAttentionReason.HostKey -> BackupR.string.sb_attention_host_key
                    BackupAttentionReason.Permission -> BackupR.string.sb_attention_permission
                    BackupAttentionReason.Unsupported -> BackupR.string.sb_attention_unsupported
                    BackupAttentionReason.Network -> BackupR.string.sb_attention_network
                    BackupAttentionReason.Folder -> BackupR.string.sb_attention_folder
                    BackupAttentionReason.Full -> BackupR.string.sb_attention_full
                    BackupAttentionReason.Refused -> BackupR.string.sb_attention_refused
                }
            )
        context
            .getSystemService(NotificationManager::class.java)
            .notify(
                server,
                AttentionId,
                simple(
                    context.getString(BackupR.string.sb_notif_attention_title),
                    context.getString(BackupR.string.sb_notif_attention_text, label),
                ),
            )
    }

    private fun simple(title: String, text: String): Notification =
        NotificationCompat.Builder(applicationContext, channel())
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()

    companion object {
        private const val ChannelId = "scheduled-backup"
        private const val ForegroundId = 0x50010000
        private const val DoneId = 0x50000002
        private const val AttentionId = 0x50000003
        private const val PausedId = 0x50000004

        /** Takes away the notice that a server needs the person, once they dealt with it. */
        fun dismissAttention(context: Context, server: String) =
            context.getSystemService(NotificationManager::class.java).cancel(server, AttentionId)
        private val running: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val active = ConcurrentHashMap<String, ScheduledBackupEngine>()
        private val userStopped: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun isRunning(server: String) = server in running

        /** Stops the running backup of a server, if any, without ending its periodic schedule. */
        fun cancelRunning(server: String, pause: Boolean = false) {
            val engine = active[server] ?: return
            userStopped += server
            if (pause) engine.pause() else engine.cancel()
        }
    }
}

class ScheduledBackupCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.getStringExtra(ScheduledBackupInstaller.ServerKey)?.let { GalleryScheduledBackupWorker.cancelRunning(it) }
    }
}

/** The audio files that a backup takes along: the kinds the person chose to see, and only if they asked for audio. */
internal suspend fun audioForBackup(
    settings: AudioSettings,
    read: suspend (kinds: List<String>) -> List<AudioItemEntity>,
): List<BackupCandidate> {
    if (!settings.includeInBackups) return emptyList()
    return read(settings.kinds.map { it.key }).map {
        BackupCandidate(
            mediaStoreId = it.mediaStoreId,
            volumeName = it.volumeName,
            generationModified = it.generationModified,
            displayName = it.displayName,
            sizeBytes = it.sizeBytes,
            bucketId = it.bucketId,
            trashed = it.isTrashed,
            mime = it.mimeType,
            mediaType = MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO,
            modifiedSeconds = it.dateModifiedSeconds,
        )
    }
}

/** Reads originals through MediaStore; no redaction and no EXIF stripping. */
internal class RoomBackupMediaSource(
    private val context: Context,
    private val dao: com.librestatic.lightforge.core.database.LibraryDao,
    /** The audio files to copy too; none unless the person turned that on. */
    private val audio: suspend () -> List<BackupCandidate>,
) : BackupMediaSource {
    override suspend fun candidates(): List<BackupCandidate> =
        dao.scheduledBackupCandidates().map {
            BackupCandidate(
                mediaStoreId = it.mediaStoreId,
                volumeName = it.volumeName,
                generationModified = it.generationModified,
                displayName = it.displayName,
                sizeBytes = it.sizeBytes,
                bucketId = it.bucketId,
                trashed = it.isTrashed,
                mime = it.mimeType,
                mediaType = it.mediaType,
                modifiedSeconds = it.dateModifiedSeconds,
            )
        } + audio()

    override fun open(candidate: BackupCandidate): OpenedBackupMedia {
        if (candidate.mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO) {
            // Android takes nothing out of an audio file, so what is read is always the original.
            val file = ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(candidate.volumeName), candidate.mediaStoreId)
            return OpenedBackupMedia(context.contentResolver.openInputStream(file) ?: throw java.io.FileNotFoundException(), false)
        }
        // Where Android filed it, which for a mislabelled file is not what the library lists it as.
        val video = com.librestatic.lightforge.core.model.MislabelledMedia.indexedAsVideo(
            candidate.volumeName, candidate.mediaStoreId, candidate.mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
        )
        val base =
            when {
                candidate.mediaType != MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO &&
                    candidate.mediaType != MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Files.getContentUri(candidate.volumeName)
                video -> MediaStore.Video.Media.getContentUri(candidate.volumeName)
                else -> MediaStore.Images.Media.getContentUri(candidate.volumeName)
            }
        val uri = ContentUris.withAppendedId(base, candidate.mediaStoreId)
        val original: Uri? =
            try {
                MediaStore.setRequireOriginal(uri)
            } catch (_: UnsupportedOperationException) {
                null
            } catch (_: SecurityException) {
                null
            }
        if (original != null) {
            try {
                context.contentResolver.openInputStream(original)?.let { return OpenedBackupMedia(it, false) }
            } catch (_: UnsupportedOperationException) {
                // Fall through to the redacted copy.
            } catch (_: SecurityException) {
                // ACCESS_MEDIA_LOCATION missing: the original with GPS cannot be read.
            }
        }
        val plain = context.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException()
        return OpenedBackupMedia(plain, true)
    }
}

internal enum class InterruptionKind {
    /** Android 15 dataSync foreground-service time limit. */
    Timeout,
    Generic,
    NothingLeft,
}

/** Maps WorkManager's stop reason (API 31+, else STOP_REASON_UNKNOWN) and the items left to a notification text. */
internal fun interruptionKind(stopReason: Int, left: Int): InterruptionKind =
    when {
        left <= 0 -> InterruptionKind.NothingLeft
        stopReason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT -> InterruptionKind.Timeout
        else -> InterruptionKind.Generic
    }
