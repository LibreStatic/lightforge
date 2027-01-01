package com.librestatic.lightforge

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotealbums.RemoteTransferKind
import com.librestatic.lightforge.feature.remotealbums.RemoteTransferState
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.delay

/**
 * Keeps the app running, with a notification, while files are sent to or saved from a server. The work is
 * done by the app itself; if Android ends the app, what was left is not resumed.
 */
class RemoteTransferWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val transfers = (applicationContext as RemoteAlbumsHost).remoteAlbums.transfers
        val title = applicationContext.getString(R.string.remote_albums_channel)
        applicationContext
            .getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ChannelId, title, NotificationManager.IMPORTANCE_LOW))
        transfers.state
            .takeWhile { it != null && !it.finished }
            .conflate()
            .collect {
                setForeground(info(it!!))
                delay(1_000)
            }
        return Result.success()
    }

    private fun info(state: RemoteTransferState): ForegroundInfo {
        val upload = state.kind == RemoteTransferKind.Upload
        val open =
            PendingIntent.getActivity(
                applicationContext,
                NotificationId,
                Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat.Builder(applicationContext, ChannelId)
                .setSmallIcon(if (upload) android.R.drawable.stat_sys_upload else android.R.drawable.stat_sys_download)
                .setContentTitle(
                    applicationContext.getString(
                        if (upload) R.string.remote_albums_sending else R.string.remote_albums_saving,
                        state.index + 1,
                        state.count,
                    )
                )
                .setContentText(state.name)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, if (state.totalBytes > 0) (state.doneBytes * 100 / state.totalBytes).toInt() else 0, state.totalBytes <= 0)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .build()
        return ForegroundInfo(NotificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        private const val ChannelId = "remote-albums"
        private const val NotificationId = 0x52414c42

        fun keepAwake(context: Context) {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(
                    "remote-albums-transfer",
                    ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<RemoteTransferWorker>().build(),
                )
        }
    }
}
