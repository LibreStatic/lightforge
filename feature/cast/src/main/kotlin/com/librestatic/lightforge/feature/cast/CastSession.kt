package com.librestatic.lightforge.feature.cast

import java.net.URL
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
) {
    private val _state = MutableStateFlow<CastState>(CastState.Idle)
    val state: StateFlow<CastState> = _state.asStateFlow()

    private val lock = Mutex()
    private var observeJob: Job? = null
    private var pollJob: Job? = null
    private var loadedId: String? = null
    private var loadedUrl: URL? = null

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

    fun play() = command { control.play(); updatePlaying(true) }
    fun pause() = command { control.pause(); updatePlaying(false) }
    fun seekTo(positionMs: Long) = command {
        control.seek(positionMs)
        update { it.copy(positionMs = positionMs) }
    }

    fun setVolume(percent: Int) = command {
        val v = percent.coerceIn(0, 100)
        control.setVolume(v)
        update { it.copy(volume = v) }
    }

    fun next() { queue.next() }
    fun previous() { queue.previous() }

    /** Stops the renderer (best effort) and ends the session. */
    fun end() {
        scope.launch { finish(stopRenderer = true) }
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
            loadedUrl?.let(registry::unregister)
            loadedUrl = null
            loadedId = item.id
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
                control.setAvTransportUri(url.toString(), metadata)
                control.play()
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

    private fun startPolling(item: CastItem) {
        pollJob = scope.launch {
            var failures = 0
            var sawPlaying = false
            while (isActive) {
                delay(pollIntervalMs)
                try {
                    val pos = control.getPositionInfo()
                    val transport = control.getTransportInfo()
                    failures = 0
                    update {
                        it.copy(
                            playing = transport.state == "PLAYING" || transport.state == "TRANSITIONING",
                            positionMs = pos.positionMs ?: it.positionMs,
                            durationMs = pos.durationMs?.takeIf { d -> d > 0 } ?: it.durationMs,
                        )
                    }
                    if (transport.state == "PLAYING") sawPlaying = true
                    val finished = (transport.state == "STOPPED" || transport.state == "NO_MEDIA_PRESENT") && sawPlaying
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
        pollJob?.cancel()
        queue.stopSlideshow()
        if (stopRenderer) runCatching { control.stop() }
        loadedUrl?.let(registry::unregister)
        loadedUrl = null
        _state.value = CastState.Ended
    }

    private fun fail(e: Exception) {
        pollJob?.cancel()
        val (reason, message) = when (e) {
            is DlnaException.Fault -> CastErrorReason.fromFault(e.errorCode) to (e.description ?: e.message.orEmpty())
            is DlnaException.Network -> CastErrorReason.Unreachable to e.message.orEmpty()
            is DlnaException.Protocol -> CastErrorReason.ProtocolError to e.message.orEmpty()
            is TranscodeFailedException -> CastErrorReason.TranscodeFailed to e.message.orEmpty()
            is java.io.IOException -> CastErrorReason.Unreachable to e.message.orEmpty()
            else -> CastErrorReason.Unknown to (e.message ?: e.javaClass.simpleName)
        }
        _state.value = CastState.Error(reason, message)
    }
}
