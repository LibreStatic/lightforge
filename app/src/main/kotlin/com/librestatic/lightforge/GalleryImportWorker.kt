package com.librestatic.lightforge

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.librestatic.lightforge.core.mediastore.DestinationSpaceProbe
import com.librestatic.lightforge.core.mediastore.PendingMediaWriter
import com.librestatic.lightforge.feature.importer.FileImportLedgerStore
import com.librestatic.lightforge.feature.importer.ImportEngine
import com.librestatic.lightforge.feature.importer.ImportEvent
import com.librestatic.lightforge.feature.importer.ImportProgressUiState
import com.librestatic.lightforge.feature.importer.ImportResult
import com.librestatic.lightforge.feature.importer.ImportRun
import com.librestatic.lightforge.feature.importer.MediaStoreImportSink
import com.librestatic.lightforge.feature.importer.sanitizeDestination
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.librestatic.lightforge.feature.importer.R as ImportR

/**
 * Copies the photos and videos of the pending [ImportRequest] into the library. It re-lists the source
 * (a camera may have been re-plugged since the picker), imports the selected items and publishes progress
 * to [ImportRunStore]. Interruptions (unplugged camera, no space, the system stopping the service) end
 * with a notification; enqueueing the same request again resumes, because the ledger skips finished items.
 */
class GalleryImportWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private var lastForegroundUpdate = 0L

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val request = ImportFiles.readRequest(context) ?: return@withContext Result.failure()
        val label = request.source.label
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(ResultId)
        // This is unique work, so nothing else is staging files now.
        ImportFiles.clearStaging(context)
        val destination = request.folder()
        val before = request.keys.size - request.lost(FileImportLedgerStore(ImportFiles.ledgerFile(context)).load()).remaining
        val status = ImportRunStatus(
            ImportRun(label, destination, request.keys.size, before, ImportedPhotos.recent(context, destination, before.coerceAtMost(RecentCount))),
        )
        status.publish()
        runCatching { setForeground(foreground(label, before, request.keys.size)) }
        recoverOrphans(context, destination)
        val result = try {
            run(context, request, destination, status)
        } catch (cancelled: CancellationException) {
            // Cancelled from the notification: nothing else would tell the screen. A stop by the system runs again.
            if (Build.VERSION.SDK_INT < 31 || stopReason == WorkInfo.STOP_REASON_CANCELLED_BY_APP) ImportRunStore.publish(null)
            throw cancelled
        }
        var finished = ImportProgressUiState.Finished(status.state.run, result)
        finished = finished.copy(
            run = finished.run.copy(recent = ImportedPhotos.recent(context, destination, finished.copied.coerceAtMost(RecentCount))),
        )
        ImportRunStore.publish(finished)
        // A request with failed items stays so "Retry failed" can run it again; finished items are skipped.
        if (result is ImportResult.Completed && result.failed.isEmpty()) ImportFiles.clearRequest(context)
        notifyResult(finished)
        Result.success()
    }

    private suspend fun run(
        context: Context,
        request: ImportRequest,
        destination: String,
        status: ImportRunStatus,
    ): ImportResult {
        val ledgers = FileImportLedgerStore(ImportFiles.ledgerFile(context))
        fun lost() = request.lost(ledgers.load())
        val opened = try {
            ImportSources.open(context, request.source)
        } catch (_: IOException) {
            return lost()
        } catch (_: SecurityException) {
            return lost()
        }
        opened.use {
            val listed = try {
                opened.source.list()
            } catch (_: IOException) {
                return lost()
            } catch (_: SecurityException) {
                return lost()
            }
            val missing = request.missing(listed, ledgers.load())
            val sink = MediaStoreImportSink(context.contentResolver, ImportFiles.stageDir(context), spaceProbe)
            val engine = ImportEngine(
                opened.source, sink, ledgers, spaceProbe, status::bytes,
            )
            var result: ImportResult? = null
            engine.run(request.select(listed), request.deleteAfter, destination, listed).collect { event ->
                when (event) {
                    is ImportEvent.Progress -> {
                        status.file(event.progress, opened.source) {
                            ImportedPhotos.recent(context, destination, status.state.copied.coerceAtMost(RecentCount))
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastForegroundUpdate >= 1_000) {
                            lastForegroundUpdate = now
                            runCatching {
                                setForegroundAsync(foreground(request.source.label, status.state.copied, status.state.run.total))
                            }
                        }
                    }
                    is ImportEvent.Finished -> result = event.result
                }
            }
            return request.settle(result ?: ImportResult.Completed(0, emptyList(), 0), missing, ledgers.load())
        }
    }

    /** Pending rows an earlier run of this app left in the destination (process killed mid-write). */
    private fun recoverOrphans(context: Context, destination: String) {
        val startedSeconds = System.currentTimeMillis() / 1_000
        runCatching {
            val writer = PendingMediaWriter(context.contentResolver)
            for (root in listOf("Pictures", "Movies")) {
                writer.recoverOwnedPending(
                    ownerPackageName = context.packageName,
                    relativePathPrefix = "$root/$destination",
                    volumes = setOf("external_primary"),
                    olderThanEpochSeconds = startedSeconds,
                )
            }
        }
    }

    private fun channel(): String {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                ChannelId, context.getString(ImportR.string.importer_notif_channel), NotificationManager.IMPORTANCE_LOW,
            ),
        )
        return ChannelId
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        applicationContext,
        0,
        systemDestinationIntent(applicationContext, DestinationImport).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun foreground(label: String, done: Int, total: Int): ForegroundInfo {
        val context = applicationContext
        val builder = NotificationCompat.Builder(context, channel())
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(ImportR.string.importer_notif_title, label))
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(
                0,
                context.getString(ImportR.string.importer_notif_cancel),
                WorkManager.getInstance(context).createCancelPendingIntent(id),
            )
        if (total > 0) {
            builder
                .setContentText(context.getString(ImportR.string.importer_notif_progress, done, total))
                .setProgress(total, done, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return ForegroundInfo(ForegroundId, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    @SuppressLint("MissingPermission") // Checked for every version by areNotificationsEnabled.
    private fun notifyResult(finished: ImportProgressUiState.Finished) {
        val context = applicationContext
        val label = finished.run.deviceLabel
        val result = finished.result
        // Without the notification permission the in-app progress screen is the only report.
        if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) return
        val resources = context.resources
        val (title, text) = when (result) {
            is ImportResult.Completed -> {
                val imported =
                    resources.getQuantityString(ImportR.plurals.importer_result_imported, finished.copied, finished.copied)
                val failed = finished.run.total - finished.copied
                if (failed == 0) {
                    context.getString(ImportR.string.importer_finished_title) to imported
                } else {
                    context.getString(ImportR.string.importer_incomplete_title) to imported + " · " +
                        resources.getQuantityString(ImportR.plurals.importer_result_failed, failed, failed)
                }
            }
            is ImportResult.SourceLost -> context.getString(ImportR.string.importer_lost_title) to
                resources.getQuantityString(
                    ImportR.plurals.importer_lost_body, result.remaining, result.imported, result.remaining,
                )
            is ImportResult.NotEnoughSpace -> context.getString(ImportR.string.importer_space_title) to
                context.getString(
                    ImportR.string.importer_space_body,
                    result.itemName,
                    android.text.format.Formatter.formatFileSize(context, result.required),
                    android.text.format.Formatter.formatFileSize(context, result.available),
                )
        }
        val notification: Notification = NotificationCompat.Builder(context, channel())
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("$title · $label")
            .setContentText(text)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ResultId, notification)
    }

    companion object {
        const val WorkName = "gallery-import"
        private const val ChannelId = "gallery-import"
        private const val ForegroundId = 0x50000011
        private const val ResultId = 0x50000012

        /** As many as the end of an import shows. */
        private const val RecentCount = 6

        private fun ImportRequest.folder(): String = sanitizeDestination(destination.orEmpty(), source.label)

        /** Free space of the primary volume, which is where every import lands. */
        private val spaceProbe = DestinationSpaceProbe {
            runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrNull()
        }

        /** Saves [request] and starts (or restarts) the import; resuming is the same call. */
        internal fun enqueue(context: Context, request: ImportRequest) {
            ImportFiles.writeRequest(context, request)
            // A resumed import goes on from its count instead of showing zero for a moment.
            val last = (ImportRunStore.state.value as? ImportProgressUiState.Finished)?.takeIf { it.run.total == request.keys.size }
            val run = last?.run?.copy(before = last.copied) ?: ImportRun(request.source.label, request.folder(), request.keys.size)
            ImportRunStatus(run).publish()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WorkName, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<GalleryImportWorker>().build(),
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WorkName)
        }
    }
}
