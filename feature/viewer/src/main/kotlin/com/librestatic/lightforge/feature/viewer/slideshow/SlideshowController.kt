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
    /** Effective pause: manual pause, background or suspension. */
    val paused: Boolean = false,
    val controlsVisible: Boolean = false,
    /** The last item was shown and the slideshow does not repeat. */
    val finished: Boolean = false,
)

/**
 * Drives a [SlideshowPlan]: which item is current and when the next one comes. A photo stays for
 * [intervalMillis] after the screen reports it shown ([onItemReady]); a video stays until its
 * playback ends ([onVideoEnded]). The effective pause is the manual pause, background or
 * suspension combined; it stops the clock, and clearing every pause restarts the interval.
 * An item that cannot be shown ([onItemFailed]) is skipped, and the slideshow finishes when every
 * item in a row failed.
 */
class SlideshowController(
    val plan: SlideshowPlan,
    private val scope: CoroutineScope,
    intervalMillis: Long,
    initiallyPaused: Boolean = false,
) {
    private var manualPaused = initiallyPaused
    private var backgrounded = false
    private var suspended = false
    private val mutableState = MutableStateFlow(
        SlideshowState(index = plan.startIndex, paused = initiallyPaused),
    )
    val state: StateFlow<SlideshowState> = mutableState.asStateFlow()

    var intervalMillis: Long = intervalMillis.coerceAtLeast(MIN_INTERVAL_MILLIS)
        private set

    private var timer: Job? = null
    private var itemReady = false
    private var consecutiveFailures = 0
    private var lastReadyId: String? = null
    private var pendingVideoEndGeneration: Int? = null

    val currentEntry: SlideshowEntry? get() = plan.entries.getOrNull(mutableState.value.index)

    /** Id of the last item confirmed on screen, to select it when the slideshow ends. */
    val lastShownId: String? get() = lastReadyId

    /** The manual pause intent, independent of background and suspension. */
    val manuallyPaused: Boolean get() = manualPaused

    fun setIntervalMillis(value: Long) {
        intervalMillis = value.coerceAtLeast(MIN_INTERVAL_MILLIS)
        if (itemReady && currentEntry?.isVideo == false) restartTimer()
    }

    /** The current item is on screen: a photo starts its interval, a video waits for its end. */
    fun onItemReady() {
        if (plan.isEmpty || mutableState.value.finished) return
        lastReadyId = plan.idAt(mutableState.value.index)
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
        if (state.finished || currentEntry?.isVideo != true) return
        if (state.paused) {
            pendingVideoEndGeneration = state.generation
            return
        }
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

    /** Sets the manual pause without changing background or suspension. */
    fun pause() {
        if (manualPaused) return
        manualPaused = true
        applyEffectivePause()
    }

    /** Clears only the manual pause; the slideshow stays paused if still backgrounded or suspended. */
    fun resume() {
        if (!manualPaused) return
        manualPaused = false
        applyEffectivePause()
    }

    fun togglePause() = if (manualPaused) resume() else pause()

    /** Pauses while the app is in the background without changing the manual intent. */
    fun setBackgrounded(value: Boolean) {
        if (backgrounded == value) return
        backgrounded = value
        applyEffectivePause()
    }

    /** Pauses while another surface is open (for example the options sheet) without touching manual intent. */
    fun setSuspended(value: Boolean) {
        if (suspended == value) return
        suspended = value
        applyEffectivePause()
    }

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
        pendingVideoEndGeneration = null
        if (target == null) {
            finish()
            return
        }
        mutableState.value = mutableState.value.let { it.copy(index = target, generation = it.generation + 1) }
    }

    private fun finish() {
        timer?.cancel()
        pendingVideoEndGeneration = null
        mutableState.value = mutableState.value.copy(finished = true)
    }

    private fun applyEffectivePause() {
        val paused = manualPaused || backgrounded || suspended
        val current = mutableState.value
        if (current.paused == paused) return
        if (paused) {
            mutableState.value = current.copy(paused = true)
            timer?.cancel()
            return
        }
        if (pendingVideoEndGeneration == current.generation) {
            pendingVideoEndGeneration = null
            timer?.cancel()
            itemReady = false
            val target = plan.next(current.index)
            mutableState.value = if (target == null) {
                current.copy(paused = false, finished = true)
            } else {
                current.copy(
                    index = target,
                    generation = current.generation + 1,
                    paused = false,
                )
            }
            return
        }
        mutableState.value = current.copy(paused = false)
        if (itemReady) restartTimer()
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
