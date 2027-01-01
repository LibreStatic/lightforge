package com.librestatic.lightforge.feature.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import com.librestatic.lightforge.feature.cast.jupnp.JupnpCastEngine
import com.librestatic.lightforge.feature.cast.jupnp.UnavailableRendererControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Owns the cast session and its media server while a TV plays, so casting survives leaving the viewer.
 * It stops with the session (ended or failed) or when the user taps Stop in the notification.
 */
class CastForegroundService : Service() {
    private var scope: CoroutineScope? = null
    private var server: CastMediaServer? = null
    private var runtime: CastRuntime? = null
    private var engine: JupnpCastEngine? = null
    private var mediaSession: CastMediaSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> begin()
            ACTION_TOGGLE -> CastController.togglePlayPause()
            ACTION_NEXT -> CastController.next()
            ACTION_STOP -> if (runtime == null) stopSelf() else CastController.stop()
            else -> if (runtime == null) stopSelf()
        }
        // A restart would have no session to resume.
        return START_NOT_STICKY
    }

    private fun begin() {
        val launch = CastController.takeLaunch()
        createChannel()
        val first = launch?.items?.getOrNull(launch.startIndex)
        startForeground(
            NOTIFICATION_ID,
            buildNotification(launch?.device?.friendlyName.orEmpty(), first?.title.orEmpty(), playing = false, hasNext = false),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        if (launch == null) {
            stopSelf()
            return
        }
        teardown()
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = newScope
        val mediaServer = CastMediaServer(launch.wifi.address)
        // Only the chosen renderer may fetch media.
        runCatching { java.net.InetAddress.getByName(java.net.URI(launch.device.location).host) }
            .getOrNull()?.let(mediaServer::restrictTo)
        server = mediaServer
        val queue = CastQueue(newScope)
        queue.setItems(launch.items, launch.startIndex)
        engine = launch.engine
        val control = try {
            launch.engine.control(launch.device)
        } catch (e: java.io.IOException) {
            UnavailableRendererControl(e)
        }
        val session = CastSession(control, mediaServer, queue, newScope, log = { android.util.Log.i("CastSession", it) })
        val newRuntime = CastRuntime(launch.device, session, launch.slideshowIntervalMs, newScope)
        runtime = newRuntime
        CastController.attach(newRuntime)
        mediaSession = CastMediaSession(this, CastController.state, newScope, Commands)
            .also { CastController.mediaSession.value = it.token }
        newScope.launch {
            session.state.filter { it is CastState.Ended || it is CastState.Error }.collect { finish() }
        }
        newScope.launch {
            var timerStarted = false
            CastController.state.collect { ui ->
                if (ui is CastUiState.Casting) {
                    if (newRuntime.slideshowMode && !ui.preparing && !timerStarted) {
                        timerStarted = true
                        newRuntime.setSlideshowRunning(true)
                    }
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, buildNotification(ui.deviceName, ui.title, ui.playing, ui.hasNext))
                }
            }
        }
        // Converted files of an earlier session are gone before the new one can write any; the wipe is off the main thread.
        val app = applicationContext
        newScope.launch {
            CastCache.clearAsync(app)
            session.start()
        }
    }

    private fun finish() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun teardown() {
        scope?.cancel()
        scope = null
        mediaSession?.let {
            CastController.mediaSession.value = null
            it.close()
        }
        mediaSession = null
        server?.close()
        server = null
        engine?.close()
        engine = null
        runtime?.let(CastController::detach)
        runtime = null
    }

    override fun onDestroy() {
        teardown()
        CastCache.clearInBackground(this)
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.cast_notification_channel_name), NotificationManager.IMPORTANCE_LOW)
                .apply { description = getString(R.string.cast_notification_channel_description) },
        )
    }

    private fun buildNotification(deviceName: String, title: String, playing: Boolean, hasNext: Boolean): Notification {
        fun action(icon: Int, label: String, action: String): Notification.Action =
            Notification.Action.Builder(Icon.createWithResource(this, icon), label, servicePendingIntent(action)).build()

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_cast_notification)
            .setContentTitle(title.ifEmpty { getString(R.string.cast_title) })
            .setContentText(getString(R.string.cast_notification_text, deviceName))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            // The lock screen shows no file name.
            .setPublicVersion(
                Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_cast_notification)
                    .setContentTitle(getString(R.string.cast_title))
                    .setContentText(getString(R.string.cast_notification_text, deviceName))
                    .build(),
            )
            .setContentIntent(packageManager.getLaunchIntentForPackage(packageName)?.let {
                PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
            })
        val compact = mutableListOf<Int>()
        builder.addAction(
            if (playing) action(android.R.drawable.ic_media_pause, getString(R.string.cast_pause), ACTION_TOGGLE)
            else action(android.R.drawable.ic_media_play, getString(R.string.cast_play), ACTION_TOGGLE),
        )
        compact += 0
        if (hasNext) {
            builder.addAction(action(android.R.drawable.ic_media_next, getString(R.string.cast_next), ACTION_NEXT))
            compact += 1
        }
        builder.addAction(action(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.cast_stop), ACTION_STOP))
        compact += compact.size
        builder.setStyle(Notification.MediaStyle().setShowActionsInCompactView(*compact.toIntArray()))
        return builder.build()
    }

    private fun servicePendingIntent(action: String): PendingIntent =
        PendingIntent.getService(
            this,
            action.hashCode(),
            Intent(this, CastForegroundService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private object Commands : CastCommands {
        override fun adjustVolume(deltaPercent: Int) = CastController.adjustVolume(deltaPercent)
        override fun setVolume(percent: Int) = CastController.setVolume(percent)
        override fun togglePlayPause() = CastController.togglePlayPause()
        override fun next() = CastController.next()
        override fun previous() = CastController.previous()
        override fun seekTo(positionMs: Long) = CastController.seekTo(positionMs)
        override fun stop() = CastController.stop()
    }

    companion object {
        const val ACTION_START = "com.librestatic.lightforge.feature.cast.START"
        const val ACTION_TOGGLE = "com.librestatic.lightforge.feature.cast.TOGGLE"
        const val ACTION_NEXT = "com.librestatic.lightforge.feature.cast.NEXT"
        const val ACTION_STOP = "com.librestatic.lightforge.feature.cast.STOP"
        private const val CHANNEL_ID = "cast"
        private const val NOTIFICATION_ID = 0x7ca57
    }
}
