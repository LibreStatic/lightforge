package com.librestatic.lightforge.feature.cast

import java.io.IOException
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

enum class CastErrorReason {
    /** The renderer cannot play this format (UPnP faults 714/715/716 and similar). */
    UnsupportedFormat,

    /** The renderer could not be reached or stopped answering. */
    Unreachable,

    /** Converting the item into something the renderer can play failed. */
    TranscodeFailed,

    /** The renderer answered with another fault. */
    RendererFault,

    /** Unexpected renderer response. */
    ProtocolError,
    Unknown,
    ;

    companion object {
        /** UPnP AVTransport codes: 701 transition not available, 702 no contents, 703 read error, 714 illegal MIME, 715 content busy, 716 resource not found. */
        private val FORMAT_FAULTS = setOf(702, 703, 714, 715, 716, 717, 718)

        fun fromFault(code: Int?): CastErrorReason =
            if (code != null && code in FORMAT_FAULTS) UnsupportedFormat else RendererFault
    }
}

sealed interface CastState {
    data object Idle : CastState
    data object Connecting : CastState
    data class Casting(
        val title: String,
        val playing: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val volume: Int?,
    ) : CastState

    data class Error(val reason: CastErrorReason, val message: String) : CastState
    data object Ended : CastState
}

/**
 * Drives one renderer: loads the queue's current item through [registry] and [control], polls playback, and
 * moves to the next item when a video or audio finishes or the queue (e.g. its slideshow timer) advances.
 */
class CastSession(
    private val control: RendererControl,
    private val registry: CastRegistry,
    val queue: CastQueue,
    private val scope: CoroutineScope,
    private val pollIntervalMs: Long = 1_000,
    private val maxPollFailures: Int = 3,
    /** Technical trace of what the TV was asked and answered; never carries names or addresses. */
    private val log: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow<CastState>(CastState.Idle)
    val state: StateFlow<CastState> = _state.asStateFlow()

    private val lock = Mutex()
    private var observeJob: Job? = null
    private var pollJob: Job? = null
    private var loadedId: String? = null
    private var loadedUrl: URL? = null
    private val wantedVolume = AtomicReference<Int?>(null)
    private val wantedDelta = AtomicInteger(0)

    /** Where the person wants to jump to, until the TV accepts it. */
    @Volatile private var wantedSeek: Long? = null
    private var seekJob: Job? = null
    @Volatile private var pollsSinceSeek = Int.MAX_VALUE

    /** What the TV was last given, to hand it over again when it did not start or let go of it. */
    private class Loaded(val kind: CastKind, val url: String, val metadata: String)
    private var loaded: Loaded? = null
    private var sawPlaying = false
    private var paused = false

    /** The TV dropped the video while it was paused; play has to hand it over again. */
    private var droppedWhilePaused = false

    fun start() {
        if (_state.value !is CastState.Idle && _state.value !is CastState.Ended && _state.value !is CastState.Error) return
        _state.value = CastState.Connecting
        loadedId = null
        observeJob?.cancel()
        observeJob = scope.launch {
            queue.state.map { it.current }.distinctUntilChanged { a, b -> a?.id == b?.id }.collect { item ->
                if (item == null) {
                    finish()
                } else if (item.id != loadedId) {
                    load(item)
                }
            }
        }
    }

    fun play() = optionalCommand {
        log("play dropped=$droppedWhilePaused")
        if (droppedWhilePaused) {
            val position = (_state.value as? CastState.Casting)?.positionMs ?: 0
            handOver()
            droppedWhilePaused = false
            if (position > 0) seekTo(position)
        } else {
            whenReady { control.play() }
        }
        paused = false
        updatePlaying(true)
    }
    fun pause() = optionalCommand {
        log("pause")
        whenReady { control.pause() }
        paused = true
        updatePlaying(false)
    }

    /**
     * Jumps to [positionMs]. A TV still settling from the last jump refuses the next one, so this waits for
     * it, and jumps asked for meanwhile replace each other: only the last one reaches the TV.
     */
    fun seekTo(positionMs: Long) {
        if (_state.value !is CastState.Casting) return
        wantedSeek = positionMs
        update { it.copy(positionMs = positionMs) }
        if (seekJob?.isActive != true) seekJob = scope.launch { applySeeks() }
    }

    private suspend fun applySeeks() {
        var attempts = 0
        while (true) {
            // The lock is only taken for each question, so volume and pause still work while the TV settles.
            var waits = 0
            while (waits++ < MAX_SETTLE_CHECKS && isChangingState()) delay(SETTLE_CHECK_MS)
            val target = wantedSeek ?: return
            val accepted = lock.withLock {
                if (_state.value !is CastState.Casting) {
                    wantedSeek = null
                    return
                }
                pollsSinceSeek = 0
                try {
                    control.seek(target)
                    log("seek ok")
                    true
                } catch (e: DlnaException) {
                    log("seek refused: ${e.message}")
                    false
                } catch (_: IOException) {
                    false
                }
            }
            when {
                wantedSeek != target -> attempts = 0
                // A jump the TV keeps refusing is dropped and polling shows where it really is; the cast goes on.
                accepted || ++attempts >= MAX_ATTEMPTS -> {
                    wantedSeek = null
                    return
                }
                else -> delay(RETRY_MS)
            }
        }
    }

    private suspend fun isChangingState(): Boolean = lock.withLock {
        try {
            control.getTransportInfo().state == "TRANSITIONING"
        } catch (_: DlnaException) {
            false
        } catch (_: IOException) {
            false
        }
    }

    /** Runs [block] again a few times while the TV answers that it is busy changing state. */
    private suspend fun whenReady(block: suspend () -> Unit) {
        repeat(MAX_ATTEMPTS - 1) {
            try {
                return block()
            } catch (e: DlnaException.Fault) {
                if (e.errorCode != TRANSITION_NOT_AVAILABLE) throw e
            }
            delay(RETRY_MS)
        }
        block()
    }

    fun setVolume(percent: Int) {
        wantedVolume.set(percent.coerceIn(0, 100))
        wantedDelta.set(0)
        applyVolume()
    }

    /** Moves the volume from where the TV has it now: its own remote may have changed it. */
    fun adjustVolume(deltaPercent: Int) {
        wantedDelta.addAndGet(deltaPercent)
        applyVolume()
    }

    /**
     * Presses that arrive while the TV is still answering are sent together.
     */
    private fun applyVolume() = optionalCommand {
        val absolute = wantedVolume.getAndSet(null)
        val delta = wantedDelta.getAndSet(0)
        if (absolute == null && delta == 0) return@optionalCommand
        val from = absolute ?: control.getVolume()
        val v = (from + delta).coerceIn(0, 100)
        if (absolute != null || v != from) control.setVolume(v)
        update { it.copy(volume = v) }
    }

    fun next() { queue.next() }
    fun previous() { queue.previous() }

    /** Stops the renderer (best effort) and ends the session. */
    fun end() {
        scope.launch { finish(stopRenderer = true) }
    }

    /** A command the TV may refuse without ending the cast; if the TV is gone, polling finds out. */
    private fun optionalCommand(block: suspend () -> Unit) = command {
        try {
            block()
        } catch (e: DlnaException) {
            log("command refused: ${e.message}")
        } catch (e: IOException) {
            log("command failed: ${e.message}")
        }
    }

    private fun command(block: suspend () -> Unit) {
        scope.launch {
            lock.withLock {
                if (_state.value !is CastState.Casting) return@withLock
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(e)
                }
            }
        }
    }

    private suspend fun load(item: CastItem) {
        lock.withLock {
            pollJob?.cancel()
            pollJob = null
            wantedSeek = null
            pollsSinceSeek = Int.MAX_VALUE
            // Its file is still being read until the TV lets go of the last video: free it only afterwards.
            if (loaded?.kind != null && loaded?.kind != CastKind.Image) letGo()
            loaded = null
            loadedUrl?.let(registry::unregister)
            loadedUrl = null
            loadedId = item.id
            paused = false
            droppedWhilePaused = false
            try {
                try {
                    item.source.prepare()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TranscodeFailedException) {
                    throw e
                } catch (e: Exception) {
                    throw TranscodeFailedException(e.message ?: "Transcode failed", e)
                }
                val url = registry.register(item.source, genericName(item))
                loadedUrl = url
                val metadata = DidlLite.build(tvTitleOf(item), url.toString(), item.source.mimeType, item.kind, item.source.length != null)
                log("load ${item.kind}")
                loaded = Loaded(item.kind, url.toString(), metadata)
                handOver()
                val volume = (_state.value as? CastState.Casting)?.volume
                    ?: runCatching { control.getVolume() }.getOrNull()
                _state.value = CastState.Casting(item.title, true, 0, item.durationMs ?: 0, volume)
                startPolling(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    /** Gives the TV the current item and starts it. */
    private suspend fun handOver() {
        val item = loaded ?: return
        sawPlaying = false
        whenReady { control.setAvTransportUri(item.url, item.metadata) }
        whenReady { control.play() }
        log("handed over")
    }

    /** Stops the TV and waits until it is done with what it was playing; a TV asked sooner fails on the next item. */
    private suspend fun letGo() {
        if (!isStopped()) {
            try {
                control.stop()
            } catch (_: DlnaException) {
            } catch (_: IOException) {
            }
            var checks = 0
            while (checks++ < MAX_STOP_CHECKS && !isStopped()) delay(STOP_CHECK_MS)
        }
        delay(LET_GO_MS)
    }

    private suspend fun isStopped(): Boolean = try {
        isStopped(control.getTransportInfo().state)
    } catch (_: DlnaException) {
        true
    } catch (_: IOException) {
        true
    }

    private fun isStopped(state: String) = state == "STOPPED" || state == "NO_MEDIA_PRESENT"

    private fun startPolling(item: CastItem) {
        pollJob = scope.launch {
            var failures = 0
            var stoppedPolls = 0
            var restarts = 0
            var lastState = ""
            while (isActive) {
                delay(pollIntervalMs)
                try {
                    val pos = control.getPositionInfo()
                    val transport = control.getTransportInfo()
                    failures = 0
                    val stopped = isStopped(transport.state)
                    if (transport.state != lastState) log("tv ${transport.state} ${transport.status}")
                    lastState = transport.state
                    update {
                        it.copy(
                            playing = transport.state == "PLAYING" || transport.state == "TRANSITIONING",
                            // While it jumps, the TV still reports the old place or zero: keep showing the one asked for.
                            positionMs = pos.positionMs?.takeIf { wantedSeek == null && !stopped && transport.state != "TRANSITIONING" }
                                ?: it.positionMs,
                            durationMs = pos.durationMs?.takeIf { d -> d > 0 } ?: it.durationMs,
                        )
                    }
                    if (transport.state == "PLAYING") {
                        sawPlaying = true
                        paused = false
                        droppedWhilePaused = false
                    }
                    if (transport.state == "PAUSED_PLAYBACK") paused = true
                    stoppedPolls = if (stopped) stoppedPolls + 1 else 0
                    // Some TVs stop for a moment while they jump; that is not the end of the video.
                    val jumping = wantedSeek != null || pollsSinceSeek < POLLS_AFTER_SEEK
                    if (pollsSinceSeek < POLLS_AFTER_SEEK) pollsSinceSeek++
                    val finished = sawPlaying && stoppedPolls >= if (jumping) STOPPED_POLLS_AFTER_SEEK else 1
                    if (item.kind != CastKind.Image && stopped && paused) {
                        // TVs give up on a long pause. It is not the end: play hands the video over again.
                        droppedWhilePaused = true
                        continue
                    }
                    if (item.kind != CastKind.Image && !sawPlaying && stoppedPolls >= NOT_STARTED_POLLS) {
                        stoppedPolls = 0
                        val tooShortToSee = (item.durationMs ?: Long.MAX_VALUE) < pollIntervalMs * 2
                        if (tooShortToSee) {
                            if (!queue.next()) finish()
                            return@launch
                        }
                        if (restarts++ >= MAX_RESTARTS) {
                            fail(DlnaException.Fault(COULD_NOT_PLAY, "The renderer never started playing", 500))
                            return@launch
                        }
                        log("not started, handing over again")
                        lock.withLock { handOver() }
                        continue
                    }
                    if (finished && item.kind != CastKind.Image) {
                        if (!queue.next()) finish()
                        return@launch
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (++failures >= maxPollFailures) {
                        fail(e)
                        return@launch
                    }
                }
            }
        }
    }

    /** The URL carries no real file name, so nothing identifying reaches the renderer's logs or screen. */
    private fun genericName(item: CastItem): String = when {
        item.source.mimeType.startsWith("image/") -> "image.jpg"
        item.source.mimeType.startsWith("audio/") -> "audio.mp3"
        else -> "video.mp4"
    }

    /** The renderer's screen and logs never get the file name, same as the URL. */
    private fun tvTitleOf(item: CastItem): String =
        item.tvTitle?.takeIf { it.isNotBlank() } ?: if (item.kind == CastKind.Image) "Photo" else "Video"

    private fun updatePlaying(playing: Boolean) = update { it.copy(playing = playing) }

    private fun update(block: (CastState.Casting) -> CastState.Casting) {
        val s = _state.value
        if (s is CastState.Casting) _state.value = block(s)
    }

    private suspend fun finish(stopRenderer: Boolean = false) {
        observeJob?.cancel()
        seekJob?.cancel()
        pollJob?.cancel()
        queue.stopSlideshow()
        if (stopRenderer) runCatching { control.stop() }
        loadedUrl?.let(registry::unregister)
        loadedUrl = null
        _state.value = CastState.Ended
    }

    private suspend fun fail(e: Exception) {
        // Reporting the error closes the file server, so tell the TV to stop first: losing the video
        // halfway makes it show an error of its own.
        if (_state.value is CastState.Casting && (e is DlnaException.Fault || e is DlnaException.Protocol)) {
            runCatching { withTimeoutOrNull(STOP_ON_ERROR_MS) { control.stop() } }
        }
        log("failed: ${e.message}")
        val (reason, message) = when (e) {
            is DlnaException.Fault -> CastErrorReason.fromFault(e.errorCode) to (e.description ?: e.message.orEmpty())
            is DlnaException.Network -> CastErrorReason.Unreachable to e.message.orEmpty()
            is DlnaException.Protocol -> CastErrorReason.ProtocolError to e.message.orEmpty()
            is TranscodeFailedException -> CastErrorReason.TranscodeFailed to e.message.orEmpty()
            is java.io.IOException -> CastErrorReason.Unreachable to e.message.orEmpty()
            else -> CastErrorReason.Unknown to (e.message ?: e.javaClass.simpleName)
        }
        _state.value = CastState.Error(reason, message)
        seekJob?.cancel()
        pollJob?.cancel()
    }

    private companion object {
        /** UPnP AVTransport: the renderer is busy changing state and cannot take this now. */
        const val TRANSITION_NOT_AVAILABLE = 701
        const val MAX_ATTEMPTS = 5
        const val RETRY_MS = 600L
        const val SETTLE_CHECK_MS = 400L
        const val MAX_SETTLE_CHECKS = 20
        const val POLLS_AFTER_SEEK = 10
        const val STOPPED_POLLS_AFTER_SEEK = 4
        const val STOP_ON_ERROR_MS = 2_000L
        const val STOP_CHECK_MS = 300L
        const val MAX_STOP_CHECKS = 10
        const val LET_GO_MS = 700L
        const val NOT_STARTED_POLLS = 4
        const val MAX_RESTARTS = 2

        /** UPnP AVTransport "resource not found": reported when the TV accepts a video but never plays it. */
        const val COULD_NOT_PLAY = 716
    }
}
