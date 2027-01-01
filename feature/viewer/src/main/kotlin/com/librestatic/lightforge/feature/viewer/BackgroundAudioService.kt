@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.librestatic.lightforge.feature.viewer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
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
 * Foreground media-playback service of the app. Its one MediaSession wraps a player that belongs to somebody else and
 * never creates or releases one: the viewer's own ExoPlayer while a video goes on in the background ([BackgroundAudio]),
 * otherwise the audio player ([AppAudioPlayer]). It stops when the viewer takes the player back and there is no audio,
 * when what plays ends, when the user closes it or when the task is removed.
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
        running = this
        val player = wanted()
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
        createSession(player)
    }

    private fun createSession(player: Player) {
        val close = CommandButton.Builder(CommandButton.ICON_STOP)
            .setDisplayName(getString(R.string.background_audio_close))
            .setSessionCommand(SessionCommand(COMMAND_CLOSE, Bundle.EMPTY))
            .build()
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val created = MediaSession.Builder(this, player)
            .setId(SESSION_ID)
            .setCallback(SessionCallback())
            .apply { if (open != null) setSessionActivity(open) }
            .setMediaButtonPreferences(listOf(close))
            .build()
        session = created
        addSession(created)
        watched = player.also { it.addListener(endListener) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        showWanted()
        // The player is already playing when this starts; make sure the notification promotes the service.
        session?.let { onUpdateNotification(it, true) }
        // Never restart without a player: a restart would have nothing to show.
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        session?.player?.pause()
        AppAudioPlayer.close()
        stopSelf()
    }

    override fun onDestroy() {
        if (running === this) running = null
        releaseSession()
        super.onDestroy()
    }

    private fun wanted(): Player? = BackgroundAudio.player ?: AppAudioPlayer.player

    /** The video that goes to the background takes the place of the audio, and leaves it when it comes back. */
    private fun showWanted() {
        val player = wanted() ?: return
        // The system can keep this service alive after its session was closed.
        val session = session ?: return createSession(player)
        if (session.player === player) return
        watched?.removeListener(endListener)
        session.player = player
        watched = player.also { it.addListener(endListener) }
    }

    private fun releaseSession() {
        watched?.removeListener(endListener)
        watched = null
        // The session only wraps the player; releasing it leaves the player alone.
        session?.let { removeSession(it); it.release() }
        session = null
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // The service is exported for the Media3 intent filter, but only the system (media
            // notification, media buttons) and this app may control what plays.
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
                if (session.player === AppAudioPlayer.player) AppAudioPlayer.close()
                stopSelf()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    internal companion object {
        /** The one that is alive, if any. Main thread only. */
        private var running: BackgroundAudioService? = null

        /** The background video ended or went back to its screen: the audio that waited, if any, has the session again. */
        fun videoReleased(context: Context) {
            if (AppAudioPlayer.player == null) context.stopService(Intent(context, BackgroundAudioService::class.java))
            else running?.showWanted()
        }

        /** The audio player is about to be released, so the session lets go of it at once and not when Android says. */
        fun audioClosed(context: Context) {
            if (BackgroundAudio.player != null) return
            running?.releaseSession()
            context.stopService(Intent(context, BackgroundAudioService::class.java))
        }

        private const val CHANNEL_ID = "background_audio"
        private const val SESSION_ID = "lightforge_background_audio"
        private const val COMMAND_CLOSE = "com.librestatic.lightforge.feature.viewer.CLOSE_BACKGROUND_AUDIO"
    }
}
