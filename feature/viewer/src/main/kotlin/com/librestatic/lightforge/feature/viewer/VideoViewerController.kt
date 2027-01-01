@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.librestatic.lightforge.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.MainThread
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MediaItem
import androidx.media3.common.Effect
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.text.Cue
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.librestatic.lightforge.core.legacyvideo.LegacyMediaSourceFactory
import com.librestatic.lightforge.core.legacyvideo.LegacyRenderersFactory
import com.librestatic.lightforge.core.preferences.TrackLanguages
import com.librestatic.lightforge.feature.audioplayer.PlayingSound
import com.librestatic.lightforge.feature.viewer.shared.MirroredVideoRenderer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

sealed interface VideoViewerState {
    data object Idle : VideoViewerState
    data class Loading(val uri: Uri, val poster: Bitmap?) : VideoViewerState
    data class Ready(
        val uri: Uri,
        val poster: Bitmap?,
        val isPlaying: Boolean,
        val isMuted: Boolean,
        val isLooping: Boolean,
        val durationMillis: Long,
        val aspectRatio: Float? = null,
        val videoDecoderName: String? = null,
        val usedSoftwareDecoder: Boolean = false,
        /** True once a decoded frame reached the surface; until then a poster stands in. */
        val firstFrameRendered: Boolean = false,
        /**
         * True while frames go through the effects passed to [VideoViewerController.setVideoEffects].
         * False for viewer controllers, and for editor controllers that fell back to plain playback
         * after the effects graph failed; their UI must then preview edits some other way.
         */
        val videoEffectsActive: Boolean = false,
        /** Speed picked in the speed picker; hold gestures change the engine speed without touching it. */
        val playbackSpeed: Float = 1f,
        /** Audio and subtitle tracks the viewer can switch between; empty until the player lists them. */
        val tracks: VideoTracks = VideoTracks.Empty,
        /** The A-B repeat region of this viewing; while [AbLoop.isActive] it replaces [isLooping]. */
        val abLoop: AbLoop = AbLoop.None,
    ) : VideoViewerState
    data class Failure(
        val uri: Uri,
        val unsupported: Boolean,
        val errorCode: Int,
        /** The server stopped answering: the file may well be fine, and [VideoViewerController.retry] goes on. */
        val connectionLost: Boolean = false,
    ) : VideoViewerState
    data object Released : VideoViewerState
}

internal interface VideoEngine {
    interface Listener {
        fun onReady(durationMillis: Long, isPlaying: Boolean)
        fun onPlayingChanged(isPlaying: Boolean, durationMillis: Long)
        fun onVideoAspectRatioChanged(aspectRatio: Float)
        /**
         * [damaged] when the contents of the video caused it, so another part may still play. [durationMillis] is 0
         * when it is not known; it can be known before the video was ever ready.
         */
        fun onFailure(errorCode: Int, unsupported: Boolean, damaged: Boolean = false, durationMillis: Long = 0)
        /** The sound goes on but no picture came out since [goodUntilMillis], although there should be one. */
        fun onPictureFrozen(goodUntilMillis: Long, durationMillis: Long) = Unit
        /** Went back to the start by itself: of the video, or of the A-B region. */
        fun onRestarted() = Unit
        fun onDecoderChanged(codecName: String, softwareOnly: Boolean) = Unit
        /** Whether it should be playing but has to wait for more of the video. */
        fun onWaitingChanged(waiting: Boolean) = Unit
        /** Whether there is too little loaded to play, paused or not. */
        fun onBufferingChanged(buffering: Boolean) = Unit
        fun onFirstFrameRendered() = Unit
        /** Playback reached the end of the media (never fired while repeating). */
        fun onEnded() = Unit
        /** The audio and subtitle tracks of the loaded media changed, or their selection did. */
        fun onTracksChanged(tracks: VideoTracks) = Unit
        /** Subtitle cues to draw right now; empty when there is nothing to show. */
        fun onCues(cues: List<Cue>) = Unit
    }

    var listener: Listener?
    fun setMedia(uri: Uri)
    fun prepare()
    fun play()
    fun pause()
    fun setScrubbingModeEnabled(enabled: Boolean)
    fun seekTo(positionMillis: Long)

    /**
     * Goes on from the first key frame at or after [positionMillis], loading the video again if an error stopped it.
     * Stays paused if it was. Returns false when this video cannot jump.
     */
    fun skipTo(positionMillis: Long): Boolean = false

    /** Whether it plays as soon as it can, also while it waits or after an error; null when it is not known. */
    fun wantsToPlay(): Boolean? = null
    fun stopAndClear()
    fun release()
    fun attachSurface(surfaceView: SurfaceView?)
    /** Renders into [textureView], which (unlike a SurfaceView) honours view transforms. */
    fun attachTextureView(textureView: TextureView?) = Unit

    /**
     * Also draws the video onto [surface] (sized [width] x [height]) turned clockwise by
     * [rotationDegrees]. The first mirror output moves rendering to a shared GL fan-out; the same
     * [key] replaces its previous output.
     */
    fun attachMirrorOutput(key: Any, surface: Surface, width: Int, height: Int, rotationDegrees: Int) = Unit

    /** Removes a mirror output; with the last one gone the direct surface path comes back. */
    fun detachMirrorOutput(key: Any) = Unit
    fun setVolume(volume: Float)
    fun setPlaybackSpeed(speed: Float) = Unit
    /**
     * Detaches the picture and decodes audio only, tags the current item with [title] and
     * [artwork] for the media notification, and returns the single player so a media session can
     * wrap it. Null when the engine cannot hand its player over.
     */
    fun enterBackgroundAudio(title: String?, artwork: ByteArray?): Player? = null
    /** Undoes [enterBackgroundAudio]: video decoding and the on-screen surface come back. */
    fun exitBackgroundAudio() = Unit

    /** Plays [option], an audio track of the current [VideoViewerState.Ready.tracks]. */
    fun selectAudioTrack(option: TrackOption) = Unit

    /** Shows the subtitle track [option], or turns subtitles off for null. */
    fun selectTextTrack(option: TrackOption?) = Unit

    /** Adds [subtitle] to the loaded media, keeping the playback position; its track then shows up in the track list. */
    fun addSubtitle(subtitle: ExternalSubtitle) = Unit
    fun setRepeatEnabled(enabled: Boolean)

    /**
     * Repeats [loop] while it [AbLoop.isActive]: playback that reaches B jumps back to A, and one
     * that ends inside the region does too. A position before A is left alone, and so is one past
     * B, which plays on to the end. An inactive loop turns this off.
     */
    fun setAbLoop(loop: AbLoop) = Unit
    fun setVideoEffects(effects: List<Effect>)
    fun currentPositionMillis(): Long
    /** Up to where the video is loaded, for one that is read from a server; null for any other. */
    fun loadedMillis(): Long? = null
    /** Whether something else can read the same video now without taking the server from the player. */
    fun hasServerToSpare(): Boolean = true

    /** Presentation time of the frame most recently rendered, or null when it is not known. */
    fun lastRenderedFrameMillis(): Long? = null

    /**
     * Replaces the player with one running [pipeline], keeping the attached view, volume, speed and
     * repeat mode; media must be set and prepared again. Returns false when the engine cannot.
     */
    fun rebuild(pipeline: VideoPipeline): Boolean = false
}

/** Owns exactly one player/decoder chain for the entire viewer surface. */
internal const val ServerWaitNoticeMillis = 15_000L

class VideoViewerController internal constructor(
    private val engine: VideoEngine,
    initialLooping: Boolean = false,
    private val videoEffectsRequested: Boolean = false,
) : AutoCloseable {
    constructor(
        context: Context,
        enableVideoEffects: Boolean = false,
        initialLooping: Boolean = false,
    ) : this(
        Media3VideoEngine(context.applicationContext, VideoPipeline(videoEffects = enableVideoEffects)),
        initialLooping,
        enableVideoEffects,
    ) {
        val own = context.applicationContext as? OwnVideos ?: return
        isServerGone = own::isServerGone
        tryServerAgain = own::tryServerAgain
        isServerVideo = own::isServerVideo
    }

    private val mutableState = MutableStateFlow<VideoViewerState>(VideoViewerState.Idle)
    val state: StateFlow<VideoViewerState> = mutableState

    /** Called on the main thread when playback reaches the end; never while looping. */
    var onPlaybackEnded: (() -> Unit)? = null
    internal fun renderedPositionMillis(): Long? = if (released) null else engine.lastRenderedFrameMillis()

    internal fun leaveRepair() {
        val uri = activeUri ?: return
        if (released) return
        engine.stopAndClear()
        (engine as? Media3VideoEngine)?.repair = null
        playbackReady = false
        mutableWaiting.value = false
        stuckOnServer.value = false
        mutableState.value = VideoViewerState.Failure(uri, false, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
    }

    /** Retry the same item with a per-player overlay. Its library identity and controls stay intact. */
    internal fun playRepair(uri: Uri, source: RepairPlayback): Boolean {
        val media = engine as? Media3VideoEngine ?: return false
        if (released || activeUri != uri || state.value !is VideoViewerState.Failure) return false
        media.repair = uri to source
        select(uri, autoplay = true, startMuted = muted)
        return true
    }

    private var activeUri: Uri? = null
    internal var isServerGone: (Uri) -> Boolean = { false }
    internal var tryServerAgain: (Uri) -> Unit = {}
    private var lostAtMillis = 0L
    private var lostWhilePlaying = false

    /** After the server stopped answering: plays the same video again from where it was. */
    @MainThread
    fun retry() {
        val failure = state.value as? VideoViewerState.Failure ?: return
        if (released || !failure.connectionLost || activeUri != failure.uri) return
        tryServerAgain(failure.uri)
        val position = lostAtMillis
        select(failure.uri, activePoster, autoplay = lostWhilePlaying, startMuted = muted)
        if (position > 0) engine.seekTo(position)
    }
    private var activePoster: Bitmap? = null
    private var muted = false
    /** Speed the user picked; every loaded video and every hold release goes back to it. */
    var chosenSpeed = 1f
        private set
    private var looping = initialLooping
    private var abLoop = AbLoop.None
    private var tracks = VideoTracks.Empty
    private var audioPreferenceApplied = false
    private var textPreferenceApplied = false
    private var pendingTextId: String? = null

    /** Positions of the audio and subtitle tracks to choose again once a reloaded video lists its tracks. */
    private var pendingAudioIndex: Int? = null
    private var pendingTextIndex: Int? = null
    private var externalSubtitleCount = 0
    private val mutableCues = MutableStateFlow<List<Cue>>(emptyList())
    private val mutableWaiting = MutableStateFlow(false)
    /** Whether the video should be playing but waits for more of it: at the start, after moving, or in the middle. */
    val waiting: StateFlow<Boolean> = mutableWaiting

    internal var isServerVideo: (Uri) -> Boolean = { false }
    private val stuckOnServer = MutableStateFlow(false)

    /**
     * Whether a video of a server has been loading for [ServerWaitNoticeMillis] without a break. Only to say so: nothing
     * about loading, retrying or failing depends on it.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val longServerWait: Flow<Boolean> = stuckOnServer
        .transformLatest { stuck ->
            emit(false)
            if (stuck) {
                delay(ServerWaitNoticeMillis)
                emit(true)
            }
        }
        .distinctUntilChanged()

    /** Subtitle cues to draw over the video right now. */
    val cues: StateFlow<List<Cue>> = mutableCues

    /** Languages applied to every video that offers them; the owner keeps these in sync with the saved settings. */
    var preferredAudioLanguage = TrackLanguages.None
    var preferredSubtitleLanguage = TrackLanguages.None

    /** Called when the user picks a track with a known language (or turns subtitles off), so it can be remembered. */
    var onLanguageChosen: ((kind: TrackKind, language: String) -> Unit)? = null
    private var released = false
    private var playbackReady = false
    private var playbackIsPlaying = false
    private var playbackDurationMillis = 0L
    private var playbackAspectRatio: Float? = null
    private var videoDecoderName: String? = null
    private var usedSoftwareDecoder = false
    private var firstFrameRendered = false
    private var scrubbing = false
    /** It played to the end and nobody moved from there. */
    private var atEnd = false
    private var pipeline = VideoPipeline(videoEffects = videoEffectsRequested)
    private var recoveries = 0
    private val damagedStretches = DamagedStretches()
    private var videoEffects: List<Effect>? = null
    private var refreshAnchorMillis: Long? = null
    private var refreshPending = false

    init {
        engine.setRepeatEnabled(looping)
        engine.listener = object : VideoEngine.Listener {
            override fun onReady(durationMillis: Long, isPlaying: Boolean) {
                playbackReady = true
                playbackIsPlaying = isPlaying
                soundChanged()
                playbackDurationMillis = durationMillis.coerceAtLeast(0)
                damagedStretches.onReady(engine.currentPositionMillis())
                updateReady(durationMillis, isPlaying)
                if (refreshPending) {
                    refreshPending = false
                    refreshVideoFrame()
                }
            }
            override fun onPlayingChanged(isPlaying: Boolean, durationMillis: Long) {
                playbackIsPlaying = isPlaying
                soundChanged()
                playbackDurationMillis = durationMillis.coerceAtLeast(0)
                updateReady(durationMillis, isPlaying)
            }
            override fun onVideoAspectRatioChanged(aspectRatio: Float) {
                playbackAspectRatio = aspectRatio.takeIf { it.isFinite() && it > 0f }
                if (playbackReady) updateReady(playbackDurationMillis, playbackIsPlaying)
            }
            override fun onWaitingChanged(waiting: Boolean) {
                mutableWaiting.value = waiting
            }
            override fun onBufferingChanged(buffering: Boolean) {
                stuckOnServer.value = buffering && activeUri?.let(isServerVideo) == true
            }
            override fun onFailure(errorCode: Int, unsupported: Boolean, damaged: Boolean, durationMillis: Long) {
                val uri = activeUri ?: return
                if (backgroundAudio) {
                    // A recovery rebuilds the player, which the media session still wraps; end the
                    // hand-over (the service stops) and stay paused instead.
                    engine.pause()
                    playbackIsPlaying = false
                    endBackgroundAudio()
                }
                // Whatever comes next, a new try or the final message, is a new wait.
                stuckOnServer.value = false
                if (recover(uri, errorCode)) return
                if (damaged && skipDamaged(durationMillis)) {
                    playbackReady = false
                    return
                }
                // Media3 numbers 2000 to 2999 are reading errors.
                val lost = !damaged && errorCode in 2000..2999 && isServerGone(uri)
                if (lost) {
                    lostAtMillis = engine.currentPositionMillis()
                    lostWhilePlaying = engine.wantsToPlay() ?: playbackIsPlaying
                }
                mutableState.value = VideoViewerState.Failure(uri, unsupported, errorCode, lost)
            }
            override fun onPictureFrozen(goodUntilMillis: Long, durationMillis: Long) {
                // With nowhere left to jump the sound simply goes on.
                if (activeUri != null && !scrubbing && !backgroundAudio) skipDamaged(durationMillis, goodUntilMillis)
            }
            override fun onRestarted() = damagedStretches.reset()
            override fun onEnded() {
                atEnd = true
                // Otherwise it plays on by itself as soon as someone moves back, and a short video is over again at once.
                if (!scrubbing) engine.pause()
                onPlaybackEnded?.invoke()
            }
            override fun onFirstFrameRendered() {
                if (firstFrameRendered) return
                firstFrameRendered = true
                if (playbackReady) updateReady(playbackDurationMillis, playbackIsPlaying)
            }
            override fun onTracksChanged(tracks: VideoTracks) {
                this@VideoViewerController.tracks = tracks
                applyTrackPreferences()
                if (playbackReady) updateReady(playbackDurationMillis, playbackIsPlaying)
            }
            override fun onCues(cues: List<Cue>) {
                mutableCues.value = cues
            }
            override fun onDecoderChanged(codecName: String, softwareOnly: Boolean) {
                videoDecoderName = codecName
                usedSoftwareDecoder = softwareOnly
                if (playbackReady) updateReady(playbackDurationMillis, playbackIsPlaying)
            }
        }
    }

    @MainThread
    fun select(
        uri: Uri,
        poster: Bitmap? = null,
        autoplay: Boolean = false,
        startMuted: Boolean = false,
    ) {
        check(!released)
        endScrubbing()
        engine.stopAndClear()
        stuckOnServer.value = false
        activeUri = uri
        activePoster = poster
        muted = startMuted
        playbackReady = false
        refreshPending = false
        playbackIsPlaying = false
        playbackDurationMillis = 0
        playbackAspectRatio = null
        videoDecoderName = null
        usedSoftwareDecoder = false
        firstFrameRendered = false
        recoveries = 0
        damagedStretches.reset()
        externalSubtitleCount = 0
        resetTracks()
        // The region belongs to one viewing, so the next video starts without one.
        if (!abLoop.isEmpty) {
            abLoop = AbLoop.None
            engine.setAbLoop(AbLoop.None)
            engine.setRepeatEnabled(looping)
        }
        mutableState.value = VideoViewerState.Loading(uri, poster)
        engine.setVolume(if (muted) 0f else 1f)
        engine.setPlaybackSpeed(chosenSpeed)
        engine.setMedia(uri)
        engine.prepare()
        if (autoplay) engine.play()
    }

    /**
     * Retries [uri] on a more conservative pipeline after [errorCode], resuming where playback
     * stopped. Returns false when there is nothing left to try and the failure should be shown.
     */
    private fun recover(uri: Uri, errorCode: Int): Boolean {
        if (released || recoveries >= VideoPlaybackRecovery.MaxRecoveries) return false
        val next = VideoPlaybackRecovery.next(pipeline, errorCode) ?: return false
        val position = engine.currentPositionMillis()
        // An error already stopped it, so whether it is playing right now says nothing.
        val wasPlaying = engine.wantsToPlay() ?: playbackIsPlaying
        if (!engine.rebuild(next)) return false
        recoveries++
        pipeline = next
        playbackReady = false
        playbackIsPlaying = false
        videoDecoderName = null
        usedSoftwareDecoder = false
        firstFrameRendered = false
        resetTracks()
        mutableState.value = VideoViewerState.Loading(uri, activePoster)
        engine.setRepeatEnabled(looping && !abLoop.isActive)
        engine.setAbLoop(abLoop)
        engine.setPlaybackSpeed(chosenSpeed)
        if (next.videoEffects) videoEffects?.let(engine::setVideoEffects)
        engine.setMedia(uri)
        engine.prepare()
        engine.seekTo(position)
        if (wasPlaying) engine.play()
        return true
    }

    /** Jumps over a stretch that cannot be played. Returns false when there is nowhere left to go. */
    private fun skipDamaged(durationMillis: Long, goodUntilMillis: Long? = null): Boolean {
        if (released) return false
        val position = engine.currentPositionMillis()
        val duration = durationMillis.takeIf { it > 0 } ?: playbackDurationMillis
        val target = damagedStretches.next(position, duration, goodUntilMillis ?: position) ?: return false
        return engine.skipTo(target)
    }

    // UI callbacks from a previous composition can still fire after the viewer moved to another file,
    // so commands on a released controller are ignored.
    @MainThread fun play() { if (!released) engine.play() }
    @MainThread fun pause() { if (!released) engine.pause() }
    @MainThread
    fun beginScrubbing() {
        if (released) return
        if (scrubbing) return
        scrubbing = true
        engine.setScrubbingModeEnabled(true)
    }
    @MainThread
    fun endScrubbing() {
        if (released || !scrubbing) return
        scrubbing = false
        engine.setScrubbingModeEnabled(false)
        if (atEnd) engine.pause()
    }
    @MainThread
    fun setLooping(enabled: Boolean) {
        if (released) return
        if (looping == enabled) return
        looping = enabled
        engine.setRepeatEnabled(enabled && !abLoop.isActive)
        val ready = mutableState.value as? VideoViewerState.Ready ?: return
        mutableState.value = ready.copy(isLooping = enabled)
    }

    /** Marks A at the current position; see [AbLoop.withStartAt] for what happens to B. */
    @MainThread
    fun setLoopA() = updateAbLoop { it.withStartAt(engine.currentPositionMillis(), playbackDurationMillis) }

    /** Marks B at the current position; see [AbLoop.withEndAt] for what happens to A. */
    @MainThread
    fun setLoopB() = updateAbLoop { it.withEndAt(engine.currentPositionMillis(), playbackDurationMillis) }

    /** Moves A by [deltaMillis] (the fine-tune buttons use [AbLoop.NudgeMillis]). */
    @MainThread
    fun nudgeLoopA(deltaMillis: Long) = updateAbLoop { it.nudgeStart(deltaMillis) }

    /** Moves B by [deltaMillis], never past the end of the video. */
    @MainThread
    fun nudgeLoopB(deltaMillis: Long) = updateAbLoop { it.nudgeEnd(deltaMillis, playbackDurationMillis) }

    /** Forgets both points; the global loop setting applies again. */
    @MainThread
    fun clearAbLoop() = updateAbLoop { AbLoop.None }

    private fun updateAbLoop(change: (AbLoop) -> AbLoop) {
        if (released) return
        val next = change(abLoop)
        if (next == abLoop) return
        abLoop = next
        engine.setAbLoop(next)
        engine.setRepeatEnabled(looping && !next.isActive)
        val ready = mutableState.value as? VideoViewerState.Ready ?: return
        mutableState.value = ready.copy(abLoop = next)
    }
    @MainThread fun currentPositionMillis(): Long = if (released) 0 else engine.currentPositionMillis()

    /** Up to where a video of a server is loaded; null for one of the device, which is all here. */
    @MainThread fun loadedMillis(): Long? = if (released) null else engine.loadedMillis()

    /** Always for a video of the device. On a server, once all of it is loaded or when the server is much faster than it. */
    @MainThread fun hasServerToSpare(): Boolean = !released && engine.hasServerToSpare()

    /** The audio player and a video that is heard take turns. */
    private fun soundChanged() {
        if (playbackIsPlaying && !muted && !released) PlayingSound.videoStarted(this) { pause() }
        else PlayingSound.videoStopped(this)
    }

    @MainThread
    fun mute() {
        if (released || muted) return
        muted = true
        engine.setVolume(0f)
        soundChanged()
        val ready = mutableState.value as? VideoViewerState.Ready ?: return
        mutableState.value = ready.copy(isMuted = true)
    }
    @MainThread
    fun unmute() {
        if (released || !muted) return
        muted = false
        soundChanged()
        engine.setVolume(1f)
        val ready = mutableState.value as? VideoViewerState.Ready ?: return
        mutableState.value = ready.copy(isMuted = false)
    }
    @MainThread
    fun seekTo(positionMillis: Long) {
        if (released) return
        atEnd = false
        damagedStretches.reset()
        engine.seekTo(positionMillis.coerceAtLeast(0))
    }
    @MainThread fun setVolume(volume: Float) { if (!released) engine.setVolume(volume.coerceIn(0f, 1f)) }
    @MainThread fun setPlaybackSpeed(speed: Float) {
        if (released) return
        engine.setPlaybackSpeed(speed.coerceIn(0.125f, 4f))
    }
    /** Picks the speed for this and every later video; unlike [setPlaybackSpeed] it is remembered. */
    @MainThread
    fun setChosenSpeed(speed: Float) {
        if (released) return
        chosenSpeed = speed.coerceIn(0.125f, 4f)
        engine.setPlaybackSpeed(chosenSpeed)
        val ready = mutableState.value as? VideoViewerState.Ready ?: return
        mutableState.value = ready.copy(playbackSpeed = chosenSpeed)
    }
    @MainThread
    fun selectAudio(option: TrackOption) {
        if (released) return
        engine.selectAudioTrack(option)
        option.language?.let { onLanguageChosen?.invoke(TrackKind.Audio, TrackLanguages.sanitize(it)) }
    }

    /** Shows [option], or turns subtitles off for null. Both are remembered by language. */
    @MainThread
    fun selectSubtitle(option: TrackOption?) {
        if (released) return
        engine.selectTextTrack(option)
        if (option == null) {
            onLanguageChosen?.invoke(TrackKind.Text, TrackLanguages.None)
        } else {
            option.language?.let { onLanguageChosen?.invoke(TrackKind.Text, TrackLanguages.sanitize(it)) }
        }
    }

    /**
     * Adds a subtitle file to the loaded video. With [show] it is displayed as soon as the player lists it;
     * without, it only joins the picker (and is picked up by the language preference when it matches).
     */
    @MainThread
    fun addSubtitleFile(uri: Uri, displayName: String, mimeType: String, language: String?, show: Boolean) {
        if (released || activeUri == null) return
        val id = "external:${externalSubtitleCount++}"
        // The player reloads the video to add the file and forgets which tracks were chosen. The video's own
        // tracks keep their order, with added files after them, so the choices can be found again by position.
        pendingAudioIndex = tracks.audio.indexOfFirst { it.selected }.takeIf { it >= 0 } ?: pendingAudioIndex
        if (show) {
            pendingTextId = id
        } else {
            val shown = tracks.text.indexOfFirst { it.selected }
            if (shown >= 0) pendingTextIndex = shown else textPreferenceApplied = false
        }
        engine.addSubtitle(ExternalSubtitle(uri, id, displayName, language, mimeType))
    }

    private fun resetTracks() {
        tracks = VideoTracks.Empty
        audioPreferenceApplied = false
        textPreferenceApplied = false
        pendingTextId = null
        pendingTextIndex = null
        pendingAudioIndex = null
        mutableCues.value = emptyList()
    }

    /** Switches to the saved language once per video, without touching what the user picks afterwards. */
    private fun applyTrackPreferences() {
        pendingAudioIndex?.let { index ->
            val chosen = tracks.audio.getOrNull(index) ?: return@let
            pendingAudioIndex = null
            audioPreferenceApplied = true
            if (!chosen.selected) engine.selectAudioTrack(chosen)
        }
        pendingTextIndex?.let { index ->
            val shown = tracks.text.getOrNull(index) ?: return@let
            pendingTextIndex = null
            if (!shown.selected) engine.selectTextTrack(shown)
        }
        pendingTextId?.let { id ->
            // Joining files to a video puts the file's position in front of the id ("1:external:0").
            val added = tracks.text.firstOrNull { it.id == id || it.id.endsWith(":$id") } ?: return@let
            pendingTextIndex = null
            pendingTextId = null
            textPreferenceApplied = true
            engine.selectTextTrack(added)
            return
        }
        if (tracks.audio.isEmpty() && tracks.text.isEmpty()) return
        if (!audioPreferenceApplied) {
            audioPreferenceApplied = true
            TrackLanguages.bestMatch(preferredAudioLanguage, tracks.audio.map { it.language })
                ?.let(tracks.audio::get)
                ?.takeUnless { it.selected }
                ?.let(engine::selectAudioTrack)
        }
        if (!textPreferenceApplied) {
            textPreferenceApplied = true
            TrackLanguages.bestMatch(preferredSubtitleLanguage, tracks.text.map { it.language })
                ?.let(tracks.text::get)
                ?.takeUnless { it.selected }
                ?.let(engine::selectTextTrack)
        }
    }

    @MainThread
    fun seekBy(deltaMillis: Long) {
        if (released) return
        val maximum = playbackDurationMillis.takeIf { it > 0 } ?: Long.MAX_VALUE
        damagedStretches.reset()
        engine.seekTo((engine.currentPositionMillis() + deltaMillis).coerceIn(0L, maximum))
    }
    /** True while the player belongs to the background media session (see [BackgroundAudio]). */
    val isBackgroundAudio: Boolean get() = backgroundAudio
    private var backgroundAudio = false

    /** The video is playing, so a background session would have something to keep going. */
    internal val isPlayingNow: Boolean get() = !released && playbackReady && playbackIsPlaying

    /** The poster the viewer shows while loading; reused as the notification artwork. */
    internal val posterBitmap: Bitmap? get() = activePoster

    /** Hands the player to a media session; returns it, or null when it cannot be handed over. */
    @MainThread
    internal fun beginBackgroundAudio(title: String?, artwork: ByteArray?): Player? {
        if (released || backgroundAudio) return null
        endScrubbing()
        val player = engine.enterBackgroundAudio(title, artwork) ?: return null
        backgroundAudio = true
        return player
    }

    /** Takes the player back from the media session: the picture returns, playback state is kept. */
    @MainThread
    internal fun endBackgroundAudio() {
        if (!backgroundAudio) return
        backgroundAudio = false
        BackgroundAudio.release(this)
        if (!released) engine.exitBackgroundAudio()
    }

    @MainThread
    fun onBackground() {
        endScrubbing()
        pause()
    }
    @MainThread
    fun attachSurface(surfaceView: SurfaceView?) {
        if (released) return
        engine.attachSurface(surfaceView)
    }
    @MainThread
    fun attachTextureView(textureView: TextureView?) {
        if (released) return
        engine.attachTextureView(textureView)
    }
    /**
     * Shows the playing video on [surface] too, turned clockwise by [rotationDegrees], from the
     * same decode. The caller must call [detachMirrorOutput] before the surface is destroyed.
     */
    @MainThread
    fun attachMirrorOutput(key: Any, surface: Surface, width: Int, height: Int, rotationDegrees: Int) {
        if (released) return
        engine.attachMirrorOutput(key, surface, width, height, rotationDegrees)
    }
    @MainThread
    fun detachMirrorOutput(key: Any) {
        if (released) return
        engine.detachMirrorOutput(key)
    }
    @MainThread
    fun setVideoEffects(effects: List<Effect>) {
        if (released) return
        videoEffects = effects
        // A player that fell back to plain playback has no effects graph to update.
        if (videoEffectsRequested && !pipeline.videoEffects) return
        engine.setVideoEffects(effects)
        refreshVideoFrame()
    }
    @MainThread
    fun refreshVideoFrame() {
        if (released || playbackIsPlaying) return
        if (!playbackReady) {
            // The first frame can be drawn before the player reports ready, with whatever
            // effects were current then. Redraw it once ready so a late effect change shows.
            refreshPending = true
            return
        }
        // ExoPlayer ignores a seek to the current position, so a paused frame is re-rendered by
        // seeking to an adjacent millisecond. Stepping back from wherever playback stands made
        // the position drift a millisecond per edit and the picture jump a frame whenever it
        // crossed a frame boundary. Instead, alternate between the displayed frame's own time and
        // the millisecond before it: an exact seek shows the first frame at or after the target,
        // which is that same frame for both positions.
        val current = engine.currentPositionMillis()
        if (playbackDurationMillis <= 1) {
            engine.seekTo(current)
            return
        }
        val frame = engine.lastRenderedFrameMillis()
            ?.takeIf { kotlin.math.abs(it - current) <= FrameSnapToleranceMillis }
        val previousAnchor = refreshAnchorMillis
        val anchor = frame ?: previousAnchor?.takeIf { current == it || current == it - 1 } ?: current
        refreshAnchorMillis = anchor
        val refreshPosition = when {
            anchor <= 0 -> if (current == 0L) 1 else 0
            current == anchor -> anchor - 1
            else -> anchor
        }
        engine.seekTo(refreshPosition)
    }

    @MainThread
    override fun close() {
        if (released) return
        endScrubbing()
        if (backgroundAudio) {
            backgroundAudio = false
            BackgroundAudio.release(this)
        }
        released = true
        PlayingSound.videoStopped(this)
        activeUri = null
        activePoster = null
        playbackReady = false
        refreshPending = false
        playbackIsPlaying = false
        playbackDurationMillis = 0
        playbackAspectRatio = null
        videoDecoderName = null
        usedSoftwareDecoder = false
        engine.listener = null
        engine.stopAndClear()
        engine.release()
        mutableWaiting.value = false
        stuckOnServer.value = false
        mutableState.value = VideoViewerState.Released
    }

    private fun updateReady(durationMillis: Long, isPlaying: Boolean) {
        val uri = activeUri ?: return
        mutableState.value = VideoViewerState.Ready(
            uri,
            activePoster,
            isPlaying,
            muted,
            looping,
            durationMillis.coerceAtLeast(0),
            playbackAspectRatio,
            videoDecoderName,
            usedSoftwareDecoder,
            firstFrameRendered,
            videoEffectsActive = videoEffectsRequested && pipeline.videoEffects,
            playbackSpeed = chosenSpeed,
            tracks = tracks,
            abLoop = abLoop,
        )
    }
}

private val MovieAudioAttributes: AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
    .build()

/** A rendered-frame time further than this from the playback position is treated as stale. */
private const val FrameSnapToleranceMillis = 250L

private class Media3VideoEngine(
    private val context: Context,
    private var pipeline: VideoPipeline,
) : VideoEngine {
    private val decoderSelector = MediaCodecSelector { mimeType, secure, tunneling ->
        val hardwareFirst = compareByDescending<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> {
            it.hardwareAccelerated
        }.thenBy { it.softwareOnly }
        MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
            .sortedWith(
                (if (pipeline.preferSoftwareDecoder) hardwareFirst.reversed() else hardwareFirst)
                    .thenBy { it.name },
            )
    }
    override var listener: VideoEngine.Listener? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var surfaceView: SurfaceView? = null
    private var textureView: TextureView? = null
    // Mirroring: while any key is attached the player renders into [mirror] instead of a view.
    private var mirror: MirroredVideoRenderer? = null
    private val mirrorKeys = HashSet<Any>()
    private var primaryHolder: SurfaceHolder? = null
    private var videoDisplayWidth = 0f
    private var videoDisplayHeight = 0f
    private val primaryCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) = publishPrimary(holder)
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = publishPrimary(holder)
        override fun surfaceDestroyed(holder: SurfaceHolder) {
            mirror?.removeOutput(PrimaryOutputKey)
        }
    }
    private var tracks: Tracks = Tracks.EMPTY
    private val externalSubtitles = mutableListOf<ExternalSubtitle>()
    private var volume = 1f
    private var speed = 1f
    private var repeat = false
    private var abLoop = AbLoop.None
    private var abLoopMessage: androidx.media3.exoplayer.PlayerMessage? = null
    @Volatile private var lastRenderedFrameUs = C.TIME_UNSET
    @Volatile var repair: Pair<Uri, RepairPlayback>? = null
    private val serverMeter = ServerVideoMeter()
    private var loadControl: ServerVideoLoadControl? = null
    /** Where to jump once the video is loaded again: only then does the player know where its key frames are. */
    private var pendingSkipMillis: Long? = null
    private val pictureWatch = FrozenPictureWatch()
    private var checkingMissedFrames = false
    private var frozenReportedFor = -1
    private var missedFramesCheckedAt = C.TIME_UNSET
    private val pictureCheck = object : Runnable {
        override fun run() {
            if (!player.isPlaying) return
            checkPicture()
            mainHandler.postDelayed(this, PictureCheckMillis)
        }
    }
    private var player = createPlayer()

    private fun createPlayer(): ExoPlayer = ExoPlayer.Builder(
        context,
        LegacyRenderersFactory(context)
            .setMediaCodecSelector(decoderSelector)
            .setEnableDecoderFallback(true),
    ).setMediaSourceFactory(LegacyMediaSourceFactory.create(
        OwnVideoDataSource.Factory(context, serverMeter) { uri ->
            repair?.takeIf { it.first == uri }?.second?.open() ?: context.ownVideo(uri)
        },
    ))
        .setLoadControl(ServerVideoLoadControl(serverMeter).also { loadControl = it })
        // Audio focus is only taken while the background session owns the player, so a muted or
        // autoplaying clip in the viewer never interrupts the user's music.
        .setAudioAttributes(MovieAudioAttributes, false)
        .setHandleAudioBecomingNoisy(true)
        .build().also(::configure)

    override fun rebuild(pipeline: VideoPipeline): Boolean {
        val previous = player
        forgetPlayback()
        previous.stop()
        previous.clearVideoSurface()
        previous.release()
        this.pipeline = pipeline
        player = createPlayer()
        player.volume = volume
        player.setPlaybackSpeed(speed)
        player.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        abLoopMessage = null
        installAbLoop()
        showOnPlayer()
        return true
    }

    private fun configure(player: ExoPlayer) {
        // Subtitles stay off until the user (or a saved language) turns them on, whatever the file flags.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        // Media3 only creates its GL video graph when effects are registered before the
        // renderer is enabled. Register an empty chain up front so later editor changes
        // can be applied live without recreating playback.
        if (pipeline.videoEffects) player.setVideoEffects(emptyList())
        lastRenderedFrameUs = C.TIME_UNSET
        // Called on the playback thread as each frame is released for display.
        player.setVideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
            if (this.player === player) lastRenderedFrameUs = presentationTimeUs
        }
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    listener?.onReady(player.duration.coerceAtLeast(0), player.isPlaying)
                } else if (playbackState == Player.STATE_ENDED) {
                    val start = abLoop.startMillis
                    if (abLoop.isActive && start != null) {
                        // B sat at the very end of the media, where no position message fires.
                        player.seekTo(start)
                        player.play()
                        listener?.onRestarted()
                    } else {
                        listener?.onEnded()
                    }
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (this@Media3VideoEngine.player === player && events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                    listener?.onWaitingChanged(player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
                    listener?.onBufferingChanged(player.playbackState == Player.STATE_BUFFERING)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (this@Media3VideoEngine.player !== player) return
                pictureWatch.reset()
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) listener?.onRestarted()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (this@Media3VideoEngine.player === player) {
                    mainHandler.removeCallbacks(pictureCheck)
                    pictureWatch.reset()
                    if (isPlaying) mainHandler.postDelayed(pictureCheck, PictureCheckMillis)
                }
                listener?.onPlayingChanged(isPlaying, player.duration.coerceAtLeast(0))
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val width = videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio
                val height = videoSize.height.toFloat()
                if (width > 0f && height > 0f) {
                    videoDisplayWidth = width
                    videoDisplayHeight = height
                    mirror?.setVideoSize(width, height)
                }
                val aspectRatio = width / height
                if (aspectRatio.isFinite() && aspectRatio > 0f) {
                    listener?.onVideoAspectRatioChanged(aspectRatio)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (this@Media3VideoEngine.player !== player) return
                this@Media3VideoEngine.tracks = tracks
                pendingSkipMillis?.takeIf { !tracks.isEmpty && player.playbackState != Player.STATE_IDLE }?.let { target ->
                    pendingSkipMillis = null
                    seekToKeyFrame(target)
                }
                listener?.onTracksChanged(mapTracks(tracks, player))
            }

            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                if (this@Media3VideoEngine.player === player) listener?.onCues(cueGroup.cues)
            }

            override fun onRenderedFirstFrame() {
                listener?.onFirstFrameRendered()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Posted: recovery may release this very player, which must not happen while it
                // is still dispatching its own listener callbacks.
                val unsupported = error.errorCode in UnsupportedErrorCodes
                val damaged = DamagedStretches.causedBy(error.errorCode, error.cause, serverMeter.videoBytes > 0)
                mainHandler.post {
                    // The error is gone when another video was loaded in the meantime.
                    if (this@Media3VideoEngine.player === player && player.playerError === error) {
                        listener?.onFailure(error.errorCode, unsupported, damaged, player.duration.coerceAtLeast(0))
                    }
                }
            }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                val softwareOnly = runCatching {
                    decoderSelector.getDecoderInfos(
                        player.videoFormat?.sampleMimeType ?: return,
                        false,
                        false,
                    ).firstOrNull { it.name == decoderName }?.softwareOnly
                }.getOrNull() ?: decoderName.lowercase().let {
                    it.startsWith("omx.google.") || it.startsWith("c2.android.") || it.contains("software")
                }
                listener?.onDecoderChanged(decoderName, softwareOnly)
            }

            // Whether a video is shown in HDR depends on these, and they tell a file of a server from the same one here.
            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) {
                android.util.Log.i(
                    "VideoPlayback",
                    "format ${format.sampleMimeType} ${format.codecs} ${format.width}x${format.height} color ${format.colorInfo} " +
                        "effects ${pipeline.videoEffects} mirror ${mirror != null} server ${serverMeter.videoBytes > 0}",
                )
            }
        })
    }

    override fun setMedia(uri: Uri) {
        lastRenderedFrameUs = C.TIME_UNSET
        forgetPlayback()
        mediaUri = uri
        serverMeter.reset()
        loadControl?.reset()
        player.setMediaItem(mediaItem(uri))
    }

    override fun hasServerToSpare(): Boolean {
        val loaded = loadedMillis() ?: return true
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return false
        return loaded >= duration - 500 || serverMeter.isFasterThan(duration)
    }

    private var mediaUri: Uri? = null

    private fun mediaItem(uri: Uri): MediaItem = MediaItem.Builder()
        .setUri(uri)
        .setSubtitleConfigurations(externalSubtitles.map { subtitle ->
            MediaItem.SubtitleConfiguration.Builder(subtitle.uri)
                .setId(subtitle.id)
                .setMimeType(subtitle.mimeType)
                .setLanguage(subtitle.language)
                .setLabel(subtitle.label)
                .build()
        })
        .build()

    private fun mapTracks(tracks: Tracks, player: ExoPlayer): VideoTracks {
        val raw = ArrayList<RawTrack>()
        tracks.groups.forEachIndexed { groupIndex, group ->
            val kind = when (group.type) {
                C.TRACK_TYPE_AUDIO -> TrackKind.Audio
                C.TRACK_TYPE_TEXT -> TrackKind.Text
                else -> return@forEachIndexed
            }
            for (trackIndex in 0 until group.length) {
                val format = group.getTrackFormat(trackIndex)
                raw += RawTrack(
                    kind = kind,
                    groupIndex = groupIndex,
                    trackIndex = trackIndex,
                    formatId = format.id,
                    language = format.language,
                    label = format.label,
                    channelCount = format.channelCount.takeIf { it != androidx.media3.common.Format.NO_VALUE } ?: 0,
                    forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                    supported = group.isTrackSupported(trackIndex),
                    selected = group.isTrackSelected(trackIndex),
                )
            }
        }
        return VideoTrackMapper.map(raw, textEnabled = !player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
    }

    override fun selectAudioTrack(option: TrackOption) {
        val group = tracks.groups.getOrNull(option.groupIndex)?.takeIf { it.type == C.TRACK_TYPE_AUDIO } ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    override fun selectTextTrack(option: TrackOption?) {
        val builder = player.trackSelectionParameters.buildUpon()
        val group = option?.let { tracks.groups.getOrNull(it.groupIndex) }?.takeIf { it.type == C.TRACK_TYPE_TEXT }
        if (option == null || group == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
    }

    override fun addSubtitle(subtitle: ExternalSubtitle) {
        val uri = mediaUri ?: return
        externalSubtitles += subtitle
        val position = if (isAtEnd()) 0L else player.currentPosition.coerceAtLeast(0)
        player.setMediaItem(mediaItem(uri), position)
        player.prepare()
    }
    override fun prepare() = player.prepare()
    override fun play() {
        if (isAtEnd()) player.seekToDefaultPosition()
        player.play()
    }

    /**
     * The video finished. Coming back to the app seeks again to the last frame, and the player then reports
     * itself as ready instead of ended, so the position counts too.
     */
    private fun isAtEnd(): Boolean = player.playbackState == Player.STATE_ENDED ||
        (player.duration != C.TIME_UNSET && player.duration > 0 && player.currentPosition >= player.duration)
    override fun pause() = player.pause()
    override fun setScrubbingModeEnabled(enabled: Boolean) = player.setScrubbingModeEnabled(enabled)
    override fun seekTo(positionMillis: Long) {
        pendingSkipMillis = null
        player.seekTo(positionMillis)
    }
    override fun wantsToPlay(): Boolean = player.playWhenReady

    override fun skipTo(positionMillis: Long): Boolean {
        // A video without an index goes back to its start on every seek.
        if (!player.isCurrentMediaItemSeekable) return false
        android.util.Log.w("VideoPlayback", "skipping a damaged stretch at ${player.currentPosition} to ${positionMillis} ms")
        if (player.playbackState == Player.STATE_IDLE) {
            pendingSkipMillis = positionMillis
            player.seekTo(positionMillis)
            player.prepare()
        } else {
            seekToKeyFrame(positionMillis)
        }
        return true
    }

    /** Decoding starts at the key frame itself, so nothing before it is read. Later seeks are exact again. */
    private fun seekToKeyFrame(positionMillis: Long) {
        player.setSeekParameters(SeekParameters.NEXT_SYNC)
        player.seekTo(positionMillis)
        player.setSeekParameters(SeekParameters.EXACT)
    }

    /** Stops everything that belongs to the video that was playing. */
    private fun forgetPlayback() {
        pendingSkipMillis = null
        missedFramesCheckedAt = C.TIME_UNSET
        mainHandler.removeCallbacks(pictureCheck)
        pictureWatch.reset()
    }

    private fun hasVisibleOutput(): Boolean = mirror != null || textureView?.isAvailable == true ||
        surfaceView?.holder?.surface?.isValid == true

    private fun checkPicture() {
        val counters = player.videoDecoderCounters
        if (counters == null || counters.decoderInitCount <= counters.decoderReleaseCount || !hasVisibleOutput()) {
            pictureWatch.reset()
            return
        }
        counters.ensureUpdated()
        val position = player.currentPosition
        val outputs = counters.renderedOutputBufferCount + counters.skippedOutputBufferCount + counters.droppedBufferCount
        when (pictureWatch.check(android.os.SystemClock.elapsedRealtime(), position, counters.queuedInputBufferCount, outputs)) {
            FrozenPictureWatch.Verdict.Fine -> Unit
            FrozenPictureWatch.Verdict.Frozen -> reportFrozen()
            FrozenPictureWatch.Verdict.Suspect -> lookForMissedFrames(position)
        }
    }

    private fun reportFrozen() {
        if (frozenReportedFor == pictureWatch.generation) return
        frozenReportedFor = pictureWatch.generation
        listener?.onPictureFrozen(pictureWatch.goodUntilMillis, player.duration.coerceAtLeast(0))
    }

    /** Reads the file apart from the player, never one of a server: that would take the connection from it. */
    private fun lookForMissedFrames(position: Long) {
        val uri = mediaUri ?: return
        val generation = pictureWatch.generation
        if (checkingMissedFrames || frozenReportedFor == generation || serverMeter.videoBytes > 0) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (missedFramesCheckedAt != C.TIME_UNSET && now - missedFramesCheckedAt < MissedFramesEveryMillis) return
        missedFramesCheckedAt = now
        checkingMissedFrames = true
        val from = pictureWatch.goodUntilMillis
        kotlin.concurrent.thread(name = "missed-frames", isDaemon = true) {
            val missed = MissedFrames.exist(context, uri, from, position)
            mainHandler.post {
                checkingMissedFrames = false
                if (missed && pictureWatch.generation == generation) reportFrozen()
            }
        }
    }
    override fun stopAndClear() {
        forgetPlayback()
        player.stop()
        player.clearMediaItems()
        externalSubtitles.clear()
        mediaUri = null
        tracks = Tracks.EMPTY
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }
    override fun release() {
        forgetPlayback()
        player.release()
        val renderer = mirror ?: return
        unhookPrimary()
        mirror = null
        mirrorKeys.clear()
        renderer.release()
    }
    override fun attachSurface(surfaceView: SurfaceView?) {
        if (mirror != null) {
            // The renderer owns the player's surface; the view becomes one of its outputs.
            unhookPrimary()
            this.surfaceView = surfaceView
            if (surfaceView != null) textureView = null
            hookPrimary()
            return
        }
        player.clearVideoSurface()
        this.surfaceView = surfaceView
        if (surfaceView != null) {
            textureView = null
            player.setVideoSurfaceView(surfaceView)
        } else {
            textureView?.let(player::setVideoTextureView)
        }
    }
    override fun attachTextureView(textureView: TextureView?) {
        if (mirror != null) {
            // Mirroring only fans out to SurfaceViews; remember the view for when it ends.
            this.textureView = textureView
            if (textureView != null) {
                unhookPrimary()
                surfaceView = null
            }
            return
        }
        player.clearVideoSurface()
        this.textureView = textureView
        if (textureView != null) {
            surfaceView = null
            player.setVideoTextureView(textureView)
        } else {
            surfaceView?.let(player::setVideoSurfaceView)
        }
    }

    override fun attachMirrorOutput(key: Any, surface: Surface, width: Int, height: Int, rotationDegrees: Int) {
        val renderer = mirror ?: MirroredVideoRenderer().also { created ->
            mirror = created
            if (videoDisplayWidth > 0f) created.setVideoSize(videoDisplayWidth, videoDisplayHeight)
            player.clearVideoSurface()
            player.setVideoSurface(created.inputSurface)
            hookPrimary()
        }
        mirrorKeys += key
        renderer.setOutput(key, surface, width, height, rotationDegrees)
    }

    override fun detachMirrorOutput(key: Any) {
        val renderer = mirror ?: return
        renderer.removeOutput(key)
        mirrorKeys -= key
        if (mirrorKeys.isEmpty()) stopMirroring()
    }

    /** Points the player at the active view (or the renderer while mirroring). */
    private fun showOnPlayer() {
        val renderer = mirror
        if (renderer != null) {
            player.setVideoSurface(renderer.inputSurface)
        } else {
            textureView?.let(player::setVideoTextureView) ?: surfaceView?.let(player::setVideoSurfaceView)
        }
    }

    private fun hookPrimary() {
        val holder = surfaceView?.holder ?: return
        primaryHolder = holder
        holder.addCallback(primaryCallback)
        if (holder.surface.isValid) publishPrimary(holder)
    }

    private fun unhookPrimary() {
        primaryHolder?.removeCallback(primaryCallback)
        primaryHolder = null
        mirror?.removeOutput(PrimaryOutputKey)
    }

    private fun publishPrimary(holder: SurfaceHolder) {
        val frame = holder.surfaceFrame
        mirror?.setOutput(PrimaryOutputKey, holder.surface, frame.width(), frame.height(), 0)
    }

    /** Back to the direct path: the player gets its view again before the renderer goes away. */
    private fun stopMirroring() {
        val renderer = mirror ?: return
        unhookPrimary()
        mirror = null
        mirrorKeys.clear()
        player.clearVideoSurface()
        showOnPlayer()
        renderer.release()
    }
    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        player.volume = this.volume
    }
    override fun setPlaybackSpeed(speed: Float) {
        this.speed = speed
        player.setPlaybackSpeed(speed)
    }
    override fun enterBackgroundAudio(title: String?, artwork: ByteArray?): Player? {
        val current = player
        // The picture is gone while backgrounded: free the surface and stop decoding video.
        current.setAudioAttributes(MovieAudioAttributes, true)
        current.clearVideoSurface()
        current.trackSelectionParameters = current.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .build()
        val item = current.currentMediaItem
        if (item != null) {
            val metadata = item.mediaMetadata.buildUpon().setTitle(title).apply {
                if (artwork != null) setArtworkData(artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            }.build()
            // Metadata-only change: ExoPlayer keeps playing without re-preparing.
            current.replaceMediaItem(current.currentMediaItemIndex, item.buildUpon().setMediaMetadata(metadata).build())
        }
        return current
    }
    override fun exitBackgroundAudio() {
        player.setAudioAttributes(MovieAudioAttributes, false)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .build()
        showOnPlayer()
    }
    override fun setRepeatEnabled(enabled: Boolean) {
        repeat = enabled
        player.repeatMode = if (enabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }
    override fun setAbLoop(loop: AbLoop) {
        abLoop = loop
        installAbLoop()
    }

    /** (Re)creates the message that fires each time playback reaches B, on the current player. */
    private fun installAbLoop() {
        abLoopMessage?.cancel()
        abLoopMessage = null
        val start = abLoop.startMillis ?: return
        val end = abLoop.endMillis ?: return
        val current = player
        abLoopMessage = current.createMessage { _, _ ->
            current.seekTo(start)
            listener?.onRestarted()
        }
            .setLooper(android.os.Looper.getMainLooper())
            .setPosition(end)
            .setDeleteAfterDelivery(false)
            .send()
    }
    override fun setVideoEffects(effects: List<Effect>) {
        if (pipeline.videoEffects) player.setVideoEffects(effects)
    }
    override fun currentPositionMillis(): Long = player.currentPosition.coerceAtLeast(0)
    override fun loadedMillis(): Long? = player.bufferedPosition.coerceAtLeast(0).takeIf { serverMeter.videoBytes > 0 }
    override fun lastRenderedFrameMillis(): Long? =
        lastRenderedFrameUs.takeIf { it != C.TIME_UNSET && it >= 0 }?.let { it / 1_000 }

    private companion object {
        /** Output key of the on-screen SurfaceView while mirroring. */
        val PrimaryOutputKey = Any()

        const val PictureCheckMillis = 1_000L
        const val MissedFramesEveryMillis = 5_000L

        val UnsupportedErrorCodes = setOf(
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        )
    }
}
