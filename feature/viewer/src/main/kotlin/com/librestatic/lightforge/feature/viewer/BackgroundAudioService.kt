@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.librestatic.lightforge.feature.viewer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Foreground media-playback service for [BackgroundAudio]: its MediaSession wraps the viewer's
 * own ExoPlayer (it never creates or releases a player). It stops when the viewer takes the
 * player back, the video ends, the user closes it or the task is removed.
 */
class BackgroundAudioService : MediaSessionService() {
    private var session: MediaSession? = null
    private var watched: Player? = null
    private val endListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) stopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = BackgroundAudio.player
        if (player == null) {
            stopSelf()
            return
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.background_audio_channel_name), NotificationManager.IMPORTANCE_LOW)
                .apply { description = getString(R.string.background_audio_channel_description) },
        )
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).setChannelId(CHANNEL_ID).build(),
        )
        val close = CommandButton.Builder(CommandButton.ICON_STOP)
            .setDisplayName(getString(R.string.background_audio_close))
            .setSessionCommand(SessionCommand(COMMAND_CLOSE, Bundle.EMPTY))
            .build()
        val created = MediaSession.Builder(this, player)
            .setId(SESSION_ID)
            .setCallback(SessionCallback())
            .setMediaButtonPreferences(listOf(close))
            .build()
        session = created
        addSession(created)
        watched = player.also { it.addListener(endListener) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // The player is already playing when this starts; make sure the notification promotes the service.
        session?.let { onUpdateNotification(it, true) }
        // Never restart without the viewer's player: a restart would have nothing to show.
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        session?.player?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        watched?.removeListener(endListener)
        watched = null
        // The session only wraps the viewer's player; releasing it leaves the player alone.
        session?.let { removeSession(it); it.release() }
        session = null
        super.onDestroy()
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // The service is exported for the Media3 intent filter, but only the system (media
            // notification, media buttons) and this app may control the viewer's player.
            if (!controller.isTrusted && controller.packageName != packageName) {
                return MediaSession.ConnectionResult.reject()
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(COMMAND_CLOSE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == COMMAND_CLOSE) {
                session.player.pause()
                stopSelf()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private companion object {
        const val CHANNEL_ID = "background_audio"
        const val SESSION_ID = "lightforge_background_audio"
        const val COMMAND_CLOSE = "com.librestatic.lightforge.feature.viewer.CLOSE_BACKGROUND_AUDIO"
    }
}
