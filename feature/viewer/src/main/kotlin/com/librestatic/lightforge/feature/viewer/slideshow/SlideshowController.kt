package com.librestatic.lightforge.feature.viewer.slideshow

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SlideshowState(
    /** Index into [SlideshowPlan.entries]. */
    val index: Int,
    /** Grows on every change of item, also when the index stays (a one-item slideshow that repeats). */
    val generation: Int = 0,
    val paused: Boolean = false,
    val controlsVisible: Boolean = false,
    /** The last item was shown and the slideshow does not repeat. */
    val finished: Boolean = false,
)

/**
 * Drives a [SlideshowPlan]: which item is current and when the next one comes. A photo stays for
 * [intervalMillis] after the screen reports it shown ([onItemReady]); a video stays until its
 * playback ends ([onVideoEnded]). Pausing stops the clock, and resuming restarts the interval.
 * An item that cannot be shown ([onItemFailed]) is skipped, and the slideshow finishes when every
 * item in a row failed.
 */
class SlideshowController(
    val plan: SlideshowPlan,
    private val scope: CoroutineScope,
    intervalMillis: Long,
) {
    private val mutableState = MutableStateFlow(SlideshowState(index = plan.startIndex))
    val state: StateFlow<SlideshowState> = mutableState.asStateFlow()

    var intervalMillis: Long = intervalMillis.coerceAtLeast(MIN_INTERVAL_MILLIS)
        private set

    private var timer: Job? = null
    private var itemReady = false
    private var consecutiveFailures = 0

    val currentEntry: SlideshowEntry? get() = plan.entries.getOrNull(mutableState.value.index)

    /** Id of the item on screen, to select it when the slideshow ends. */
    val lastShownId: String? get() = plan.idAt(mutableState.value.index)

    fun setIntervalMillis(value: Long) {
        intervalMillis = value.coerceAtLeast(MIN_INTERVAL_MILLIS)
        if (itemReady && currentEntry?.isVideo == false) restartTimer()
    }

    /** The current item is on screen: a photo starts its interval, a video waits for its end. */
    fun onItemReady() {
        if (plan.isEmpty || mutableState.value.finished) return
        itemReady = true
        consecutiveFailures = 0
        restartTimer()
    }

    fun onItemFailed() {
        if (plan.isEmpty || mutableState.value.finished) return
        consecutiveFailures++
        if (consecutiveFailures >= plan.size) {
            finish()
            return
        }
        advance(plan.next(mutableState.value.index))
    }

    /** The current video played to its end. */
    fun onVideoEnded() {
        val state = mutableState.value
        if (state.paused || state.finished || currentEntry?.isVideo != true) return
        advance(plan.next(state.index))
    }

    fun next() {
        if (mutableState.value.finished) return
        advance(plan.next(mutableState.value.index))
    }

    fun previous() {
        if (mutableState.value.finished) return
        plan.previous(mutableState.value.index)?.let { advance(it) }
    }

    fun pause() {
        if (mutableState.value.paused) return
        mutableState.value = mutableState.value.copy(paused = true)
        timer?.cancel()
    }

    fun resume() {
        if (!mutableState.value.paused) return
        mutableState.value = mutableState.value.copy(paused = false)
        if (itemReady) restartTimer()
    }

    fun togglePause() = if (mutableState.value.paused) resume() else pause()

    fun toggleControls() {
        mutableState.value = mutableState.value.copy(controlsVisible = !mutableState.value.controlsVisible)
    }

    fun setControlsVisible(visible: Boolean) {
        if (mutableState.value.controlsVisible != visible) {
            mutableState.value = mutableState.value.copy(controlsVisible = visible)
        }
    }

    fun close() {
        timer?.cancel()
    }

    private fun advance(target: Int?) {
        timer?.cancel()
        itemReady = false
        if (target == null) {
            finish()
            return
        }
        mutableState.value = mutableState.value.let { it.copy(index = target, generation = it.generation + 1) }
    }

    private fun finish() {
        timer?.cancel()
        mutableState.value = mutableState.value.copy(finished = true)
    }

    private fun restartTimer() {
        timer?.cancel()
        if (mutableState.value.paused || currentEntry?.isVideo != false) return
        val generation = mutableState.value.generation
        timer = scope.launch {
            delay(intervalMillis)
            if (mutableState.value.generation == generation) next()
        }
    }

    companion object {
        const val MIN_INTERVAL_MILLIS = 1_000L
    }
}
