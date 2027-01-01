package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** What the system can ask of the TV: from the volume keys, its volume panel or a headset. */
internal interface CastCommands {
    fun adjustVolume(deltaPercent: Int)
    fun setVolume(percent: Int)
    fun togglePlayPause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun stop()
}

/**
 * Tells the system that playback happens on the TV, so the phone's volume keys can change the TV's volume.
 *
 * While Lightforge is on screen its windows send the keys here ([followCastVolumeKeys]). In other apps and
 * with the screen locked the system picks this session by itself while the TV plays, but older versions
 * (seen in Android 13) only do that for apps that register a MediaRouter route, so there the keys keep
 * changing the phone's volume.
 */
internal class CastMediaSession(
    context: Context,
    states: Flow<CastUiState>,
    scope: CoroutineScope,
    private val commands: CastCommands,
) : AutoCloseable {
    private val session = MediaSession(context, "LightforgeCast")
    private var volume: VolumeProvider? = null
    private var last: CastUiState.Casting? = null

    val token: MediaSession.Token get() = session.sessionToken

    init {
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { if (last?.playing == false) commands.togglePlayPause() }
            override fun onPause() { if (last?.playing == true) commands.togglePlayPause() }
            override fun onSkipToNext() = commands.next()
            override fun onSkipToPrevious() = commands.previous()
            override fun onSeekTo(pos: Long) = commands.seekTo(pos)
            override fun onStop() = commands.stop()
        })
        session.setPlaybackState(playbackState(null))
        session.isActive = true
        scope.launch { states.collect { if (it is CastUiState.Casting) show(it) } }
    }

    private fun show(ui: CastUiState.Casting) {
        last = ui
        ui.volume?.let { percent ->
            val steps = CastVolumeSteps.fromPercent(percent)
            // A TV that never says how loud it is leaves the keys to the phone.
            val provider = volume ?: remoteVolume(steps).also { volume = it; session.setPlaybackToRemote(it) }
            if (provider.currentVolume != steps) provider.currentVolume = steps
        }
        session.setPlaybackState(playbackState(ui))
    }

    private fun remoteVolume(steps: Int) =
        object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, CastVolumeSteps.MAX, steps) {
            // Also called with 0 when a key is let go.
            override fun onAdjustVolume(direction: Int) {
                if (direction != 0) commands.adjustVolume(direction * CastVolumeSteps.PERCENT)
            }
            override fun onSetVolumeTo(volume: Int) = commands.setVolume(volume * CastVolumeSteps.PERCENT)
        }

    private fun playbackState(ui: CastUiState.Casting?): PlaybackState {
        val state = when {
            ui == null || ui.preparing -> PlaybackState.STATE_BUFFERING
            ui.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP
        if (ui?.hasNext == true) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (ui?.hasPrevious == true) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (ui?.kind == CastKind.Video) actions = actions or PlaybackState.ACTION_SEEK_TO
        return PlaybackState.Builder()
            .setActions(actions)
            .setState(state, ui?.positionMs ?: 0, if (ui?.playing == true) 1f else 0f, SystemClock.elapsedRealtime())
            .build()
    }

    override fun close() {
        session.isActive = false
        session.release()
    }
}

/** One press of a volume key moves the TV by [PERCENT], so its whole range takes [MAX] presses. */
internal object CastVolumeSteps {
    const val PERCENT = 2
    const val MAX = 100 / PERCENT

    fun fromPercent(percent: Int): Int = (percent.coerceIn(0, 100) + PERCENT / 2) / PERCENT
}
