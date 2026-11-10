@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.librestatic.lightforge.feature.viewer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import java.io.ByteArrayOutputStream

/**
 * Whether leaving the app should hand a playing video to the background media session. Picture-in-
 * picture keeps the video playing by itself, and private-album videos never leave the app.
 */
fun shouldHandOverToBackgroundAudio(
    settingEnabled: Boolean,
    isVideo: Boolean,
    isPlaying: Boolean,
    inPip: Boolean,
    isPrivate: Boolean,
): Boolean = settingEnabled && isVideo && isPlaying && !inPip && !isPrivate

/**
 * Owner of the hand-over between the viewer's [VideoViewerController] and [BackgroundAudioService].
 * There is one ExoPlayer: while handed over, the service's MediaSession wraps it and the
 * controller keeps its listener, so state, speed and the A-B loop carry on untouched.
 */
internal object BackgroundAudio {
    private const val ARTWORK_MAX_EDGE = 512
    private const val ARTWORK_QUALITY = 85

    @Volatile var player: Player? = null
        private set
    private var owner: VideoViewerController? = null
    private var appContext: Context? = null

    /** Starts the foreground service for [controller]'s playing video; false (and still paused) if it cannot start. */
    fun handOver(context: Context, controller: VideoViewerController, title: String?): Boolean {
        val handedOver = controller.beginBackgroundAudio(title, controller.posterBitmap?.let(::encodeArtwork)) ?: return false
        val app = context.applicationContext
        player = handedOver
        owner = controller
        appContext = app
        val started = runCatching {
            ContextCompat.startForegroundService(app, Intent(app, BackgroundAudioService::class.java))
        }.isSuccess
        if (!started) {
            controller.pause()
            controller.endBackgroundAudio()
        }
        return started
    }

    /** Takes the player back from the session when [controller] owns it; also stops the service. */
    fun takeBack(controller: VideoViewerController) = controller.endBackgroundAudio()

    /** Called by the controller when it gives the player up (taken back or closed). */
    fun release(controller: VideoViewerController) {
        if (owner !== controller) return
        owner = null
        player = null
        appContext?.let { it.stopService(Intent(it, BackgroundAudioService::class.java)) }
        appContext = null
    }

    private fun encodeArtwork(poster: Bitmap): ByteArray? = runCatching {
        val scale = ARTWORK_MAX_EDGE.toFloat() / maxOf(poster.width, poster.height)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(poster, (poster.width * scale).toInt().coerceAtLeast(1), (poster.height * scale).toInt().coerceAtLeast(1), true)
        } else poster
        ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, ARTWORK_QUALITY, it) }.toByteArray()
    }.getOrNull()
}
