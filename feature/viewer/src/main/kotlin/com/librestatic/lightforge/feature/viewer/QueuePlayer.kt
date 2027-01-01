@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.librestatic.lightforge.feature.viewer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.librestatic.lightforge.feature.audioplayer.AudioPlayer
import com.librestatic.lightforge.feature.audioplayer.AudioPlayerState
import com.librestatic.lightforge.feature.audioplayer.AudioPlayerStatus
import com.librestatic.lightforge.feature.audioplayer.AudioQueue
import com.librestatic.lightforge.feature.audioplayer.AudioQueueRemoval
import com.librestatic.lightforge.feature.audioplayer.AudioTrack
import com.librestatic.lightforge.feature.audioplayer.PlayingSound
import com.librestatic.lightforge.feature.audioplayer.R as AudioR
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The audio player of the app. It belongs to the process, not to a screen: [BackgroundAudioService] keeps it going. */
object AppAudioPlayer {
    private var instance: QueuePlayer? = null

    @MainThread
    fun get(context: Context): AudioPlayer {
        instance?.let { return it }
        val app = context.applicationContext
        var notice: Toast? = null
        return QueuePlayer(
            onSkipped = { track ->
                // One at a time: several bad files in a row must not queue up as many notices.
                notice?.cancel()
                notice = Toast.makeText(app, app.getString(AudioR.string.audio_player_skipped, track.title), Toast.LENGTH_SHORT)
                    .also { it.show() }
            },
            newPlayer = { queuePlayer(app) },
            startService = {
                // Always asked for from the screen, so Android allows it; the media session then brings the service to the
                // foreground by itself. Starting it as one from here would crash the app if the file cannot be opened.
                try {
                    app.startService(Intent(app, BackgroundAudioService::class.java))
                } catch (error: IllegalStateException) {
                    Log.w("AudioPlayer", "The audio only plays while the app is open", error)
                }
            },
            stopService = { BackgroundAudioService.audioClosed(app) },
        ).also { instance = it }
    }

    /** What the media session shows while no video plays in the background. */
    internal val player: Player?
        get() = instance?.player

    internal fun close() {
        instance?.close()
    }

    private fun queuePlayer(context: Context): Player =
        ExoPlayer.Builder(context)
            // The files of servers are read in this process, never through the address other apps use.
            .setMediaSourceFactory(DefaultMediaSourceFactory(OwnVideoDataSource.Factory(context)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Also the Wi-Fi: a file can come from a server with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
}

/** [AudioPlayer] over one Media3 player that holds the whole queue as its playlist. */
internal class QueuePlayer(
    private val newPlayer: () -> Player,
    private val startService: () -> Unit,
    private val stopService: () -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    /** A file was left out because it cannot be played. */
    private val onSkipped: (AudioTrack) -> Unit = {},
) : AudioPlayer {
    private val mutableState = MutableStateFlow<AudioPlayerState?>(null)
    override val state: StateFlow<AudioPlayerState?> = mutableState.asStateFlow()

    var player: Player? = null
        private set
    private var queue: AudioQueue? = null
    private var ticker: Job? = null
    private var badInARow = 0
    private var backwards = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) turn(player)
            publish()
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w("AudioPlayer", "This audio file could not be played", error)
            skip()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) badInARow = 0
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (newPosition.mediaItemIndex != oldPosition.mediaItemIndex) {
                backwards = newPosition.mediaItemIndex < oldPosition.mediaItemIndex
            }
        }
    }

    /**
     * Goes past a file that cannot be played, the way the person was going, so that it does not stop the queue. At the
     * end of the queue, or after [MostBadInARow] (a server that went away fails every file), it stays where it is.
     */
    private fun skip() {
        val active = player ?: return
        val bad = queue?.tracks?.getOrNull(active.currentMediaItemIndex) ?: return
        if (++badInARow >= MostBadInARow) return
        when {
            backwards && active.hasPreviousMediaItem() -> active.seekToPreviousMediaItem()
            active.hasNextMediaItem() -> active.seekToNextMediaItem()
            else -> return
        }
        active.prepare()
        onSkipped(bad)
    }

    override fun play(queue: AudioQueue) {
        val active = player ?: newPlayer().also {
            it.addListener(listener)
            player = it
            watchPosition()
        }
        this.queue = queue
        badInARow = 0
        backwards = false
        active.setMediaItems(queue.tracks.map(AudioTrack::toMediaItem), queue.index, C.TIME_UNSET)
        begin(active)
    }

    override fun togglePlayback() {
        val active = player ?: return
        when {
            active.playbackState == Player.STATE_ENDED -> {
                active.seekToDefaultPosition(active.currentMediaItemIndex)
                begin(active)
            }
            active.playWhenReady && active.playbackState != Player.STATE_IDLE -> active.pause()
            else -> begin(active)
        }
    }

    override fun next() = move { it.seekToNextMediaItem() }


    override fun previous() = move { it.seekToPrevious() }

    override fun seekTo(positionMillis: Long) {
        player?.seekTo(positionMillis.coerceAtLeast(0))
    }

    override fun remove(ids: Set<String>) {
        val active = player ?: return
        val now = queue?.copy(index = active.currentMediaItemIndex) ?: return
        val left = when (val removal = now.without(ids)) {
            is AudioQueueRemoval.Unaffected -> removal.queue
            is AudioQueueRemoval.Moved -> removal.queue
            AudioQueueRemoval.Ended -> return close()
        }
        if (left == now) return
        queue = left
        // From the end, so that the places of the others do not move. The player goes on with the next one by itself.
        now.tracks.indices.reversed().filter { now.tracks[it].id in ids }.forEach(active::removeMediaItem)
        publish()
    }

    override fun close() {
        val active = player ?: return
        ticker?.cancel()
        player = null
        queue = null
        active.removeListener(listener)
        PlayingSound.audioStopped()
        // The session still holds the player: it goes before the player does.
        stopService()
        active.pause()
        active.release()
        mutableState.value = null
    }

    private fun begin(active: Player) {
        // After a file that could not be played, or at the start.
        if (active.playbackState == Player.STATE_IDLE) active.prepare()
        active.play()
        startService()
    }

    private fun move(seek: (Player) -> Unit) {
        val active = player ?: return
        val failed = active.playbackState == Player.STATE_IDLE
        badInARow = 0
        seek(active)
        if (failed) begin(active)
    }

    /** From the moment it means to play, before anything is heard, wherever it was asked from. */
    private fun turn(active: Player) {
        val plays = active.playWhenReady && active.playbackState != Player.STATE_ENDED && active.playbackState != Player.STATE_IDLE
        if (plays) PlayingSound.audioStarted { player?.pause() } else PlayingSound.audioStopped()
    }

    private fun publish() {
        val active = player ?: return
        val tracks = queue ?: return
        val index = active.currentMediaItemIndex.takeIf { it in tracks.tracks.indices } ?: return
        val now = tracks.copy(index = index)
        val known = active.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        mutableState.value = AudioPlayerState(
            queue = now,
            status = when {
                active.playerError != null -> AudioPlayerStatus.Failed
                active.playbackState == Player.STATE_ENDED -> AudioPlayerStatus.Ended
                !active.playWhenReady -> AudioPlayerStatus.Paused
                active.playbackState == Player.STATE_BUFFERING -> AudioPlayerStatus.Loading
                active.isPlaying -> AudioPlayerStatus.Playing
                // Something else sounds for a moment, such as a call or the directions of a map.
                else -> AudioPlayerStatus.Paused
            },
            positionMillis = active.currentPosition.coerceAtLeast(0),
            durationMillis = known ?: now.current.durationMillis,
            artwork = active.mediaMetadata.artworkData,
        )
    }

    /** The position only moves while a screen shows it; with the screen off nothing wakes the device for it. */
    private fun watchPosition() {
        ticker = scope.launch {
            mutableState.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { seen ->
                while (seen) {
                    if (player?.isPlaying == true) publish()
                    delay(PositionMillis)
                }
            }
        }
    }

    private companion object {
        const val PositionMillis = 500L
        const val MostBadInARow = 10
    }
}

private fun AudioTrack.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id)
        .setUri(Uri.parse(uri))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(subtitle).build())
        .build()
