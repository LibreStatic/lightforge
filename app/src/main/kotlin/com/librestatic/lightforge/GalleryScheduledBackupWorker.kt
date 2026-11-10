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
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.remotestorage.AndroidRemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.OwnStorageConnectionFactory
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import com.librestatic.lightforge.feature.scheduledbackup.BackupAttentionReason
import com.librestatic.lightforge.feature.scheduledbackup.BackupCandidate
import com.librestatic.lightforge.feature.scheduledbackup.BackupMediaSource
import com.librestatic.lightforge.feature.scheduledbackup.BackupRunState
import com.librestatic.lightforge.feature.scheduledbackup.EngineOutcome
import com.librestatic.lightforge.feature.scheduledbackup.FileUploadLedgerStore
import com.librestatic.lightforge.feature.scheduledbackup.OpenedBackupMedia
import com.librestatic.lightforge.feature.scheduledbackup.ScheduledBackupEngine
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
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
        if (!runLock.tryLock()) return Result.retry()
        try {
            return withContext(Dispatchers.IO) { run() }
        } finally {
            active = null
            runLock.unlock()
        }
    }

    private suspend fun run(): Result {
        val context = applicationContext
        val schedule = ScheduledBackupStores.schedule(context).schedule.value
        val status = ScheduledBackupStores.status(context)
        val dir = ScheduledBackupStores.dir(context)
        val database = GalleryDatabaseFactory.open(context)
        val created =
            ScheduledBackupEngine(
                OwnStorageConnectionFactory(),
                AndroidRemoteCredentialVault(context),
                { RemoteBackupProfiles.read(context) },
                RoomBackupMediaSource(context, database.libraryDao()),
                FileUploadLedgerStore(File(dir, "ledgers").apply { mkdirs() }),
                status,
                { ownStorageNetworkAllowed(context) },
                locationGranted = {
                    context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) ==
                        PackageManager.PERMISSION_GRANTED
                },
            )
        active = created
        userCancelled = false
        context.getSystemService(NotificationManager::class.java).cancel(PausedId)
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
                created.run(schedule, runAttemptCount) { done, total, _ ->
                    val now = System.currentTimeMillis()
                    if (now - lastForegroundUpdate >= 1_000) {
                        lastForegroundUpdate = now
                        runCatching { setForegroundAsync(foreground(done, total)) }
                    }
                }
            } catch (e: CancellationException) {
                markInterruptedIfSystemStop(status)
                throw e
            } finally {
                watcher.cancel()
            }
        }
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
        if (!isStopped || userCancelled) return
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
            .notify(PausedId, simple(applicationContext.getString(BackupR.string.sb_notif_title), text))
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
                0,
                Intent(context, ScheduledBackupCancelReceiver::class.java).setPackage(context.packageName),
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
        return ForegroundInfo(ForegroundId, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun notifyDone(copied: Int, failed: Int) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.cancel(AttentionId)
        manager.cancel(PausedId)
        if (copied == 0 && failed == 0) return
        val text =
            if (failed == 0) applicationContext.getString(BackupR.string.sb_notif_done, copied)
            else applicationContext.getString(BackupR.string.sb_notif_done_failed, copied, failed)
        manager.notify(DoneId, simple(applicationContext.getString(BackupR.string.sb_notif_title), text))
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
                }
            )
        context
            .getSystemService(NotificationManager::class.java)
            .notify(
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
        private const val ForegroundId = 0x50000001
        private const val DoneId = 0x50000002
        private const val AttentionId = 0x50000003
        private const val PausedId = 0x50000004
        private val runLock = Mutex()
        @Volatile private var active: ScheduledBackupEngine? = null
        @Volatile private var userCancelled = false

        /** Stops the running backup, if any, without ending the periodic schedule. */
        fun cancelRunning() {
            userCancelled = true
            active?.cancel()
        }
    }
}

class ScheduledBackupCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GalleryScheduledBackupWorker.cancelRunning()
    }
}

/** Reads originals through MediaStore; no redaction and no EXIF stripping. */
internal class RoomBackupMediaSource(
    private val context: Context,
    private val dao: com.librestatic.lightforge.core.database.LibraryDao,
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
            )
        }

    override fun open(candidate: BackupCandidate): OpenedBackupMedia {
        val base =
            when (candidate.mediaType) {
                MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.getContentUri(candidate.volumeName)
                MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.getContentUri(candidate.volumeName)
                else -> MediaStore.Files.getContentUri(candidate.volumeName)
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
