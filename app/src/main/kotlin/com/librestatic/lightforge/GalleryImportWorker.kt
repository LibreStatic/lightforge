package com.librestatic.lightforge

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Environment
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.librestatic.lightforge.core.mediastore.DestinationSpaceProbe
import com.librestatic.lightforge.core.mediastore.PendingMediaWriter
import com.librestatic.lightforge.feature.importer.FileImportLedgerStore
import com.librestatic.lightforge.feature.importer.ImportEngine
import com.librestatic.lightforge.feature.importer.ImportEvent
import com.librestatic.lightforge.feature.importer.ImportProgress
import com.librestatic.lightforge.feature.importer.ImportProgressUiState
import com.librestatic.lightforge.feature.importer.ImportResult
import com.librestatic.lightforge.feature.importer.ImportOptions
import com.librestatic.lightforge.feature.importer.MediaStoreImportSink
import com.librestatic.lightforge.feature.importer.sanitizeDeviceLabel
import com.librestatic.lightforge.feature.importer.sanitizeDestination
import java.io.File
import java.io.IOException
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
        ImportRunStore.publish(ImportProgressUiState.Running(label, ImportProgress(0, request.keys.size, "", 0, 0)))
        runCatching { setForeground(foreground(label, 0, request.keys.size)) }
        val destination = request.destination?.let { sanitizeDestination(it, label) }
        recoverOrphans(context, destination ?: "${ImportOptions.ROOT}/${sanitizeDeviceLabel(label)}")
        // Cancelling (the notification action or the screen) throws out of here; the screen resets the store.
        val result = run(context, request, label, destination)
        ImportRunStore.publish(ImportProgressUiState.Finished(label, result))
        // A request with failed items stays so "Retry failed" can run it again; finished items are skipped.
        if (result is ImportResult.Completed && result.failed.isEmpty()) ImportFiles.clearRequest(context)
        notifyResult(label, result)
        Result.success()
    }

    private suspend fun run(
        context: Context,
        request: ImportRequest,
        label: String,
        destination: String?,
    ): ImportResult {
        val opened = try {
            ImportSources.open(context, request.source)
        } catch (_: IOException) {
            return ImportResult.SourceLost(0, request.keys.size)
        } catch (_: SecurityException) {
            return ImportResult.SourceLost(0, request.keys.size)
        }
        opened.use {
            val items = try {
                request.select(opened.source.list())
            } catch (_: IOException) {
                return ImportResult.SourceLost(0, request.keys.size)
            } catch (_: SecurityException) {
                return ImportResult.SourceLost(0, request.keys.size)
            }
            val sink = MediaStoreImportSink(context.contentResolver, ImportFiles.stageDir(context), spaceProbe)
            val engine = ImportEngine(
                opened.source, sink, FileImportLedgerStore(ImportFiles.ledgerFile(context)), spaceProbe,
            )
            var result: ImportResult? = null
            engine.run(items, request.deleteAfter, destination).collect { event ->
                when (event) {
                    is ImportEvent.Progress -> {
                        ImportRunStore.publish(ImportProgressUiState.Running(label, event.progress))
                        val now = System.currentTimeMillis()
                        if (now - lastForegroundUpdate >= 1_000) {
                            lastForegroundUpdate = now
                            runCatching {
                                setForegroundAsync(foreground(label, event.progress.done, event.progress.total))
                            }
                        }
                    }
                    is ImportEvent.Finished -> result = event.result
                }
            }
            return result ?: ImportResult.Completed(0, emptyList(), 0)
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

    private fun notifyResult(label: String, result: ImportResult) {
        val context = applicationContext
        // Without the notification permission the in-app progress screen is the only report.
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val resources = context.resources
        val (title, text) = when (result) {
            is ImportResult.Completed -> context.getString(ImportR.string.importer_complete_title) to
                resources.getQuantityString(ImportR.plurals.importer_result_imported, result.imported, result.imported)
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

        /** Free space of the primary volume, which is where every import lands. */
        private val spaceProbe = DestinationSpaceProbe {
            runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrNull()
        }

        /** Saves [request] and starts (or restarts) the import; resuming is the same call. */
        internal fun enqueue(context: Context, request: ImportRequest) {
            ImportFiles.writeRequest(context, request)
            ImportRunStore.publish(
                ImportProgressUiState.Running(request.source.label, ImportProgress(0, request.keys.size, "", 0, 0)),
            )
            WorkManager.getInstance(context).enqueueUniqueWork(
                WorkName, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<GalleryImportWorker>().build(),
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WorkName)
        }
    }
}
