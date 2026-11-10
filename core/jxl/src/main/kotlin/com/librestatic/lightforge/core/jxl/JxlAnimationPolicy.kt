package com.librestatic.lightforge.core.jxl

/** Pure playback rules for JPEG XL animations; unit-tested, no Android dependencies. */
object JxlAnimationPolicy {
    /** Browsers treat very short delays as "unspecified" and use 100 ms; do the same. */
    const val MIN_FRAME_MS = 20
    const val DEFAULT_FRAME_MS = 100

    /** Total decoded-frame bytes kept so loops replay without decoding. */
    const val CACHE_BUDGET_BYTES = 48L * 1024 * 1024

    /** Pixel budget of one displayed frame (frames are box-filtered down to it). */
    const val MAX_FRAME_PIXELS = 4L * 1000 * 1000

    fun frameDelayMs(durationMs: Int): Int = if (durationMs < MIN_FRAME_MS) DEFAULT_FRAME_MS else durationMs

    /** [numLoops] is the file's loop count, 0 meaning forever; [completedLoops] counts finished passes. */
    fun shouldLoop(numLoops: Int, completedLoops: Int): Boolean = numLoops == 0 || completedLoops < numLoops

    /** Whether a frame of [frameBytes] still fits when [cachedBytes] are already held. */
    fun fitsCache(cachedBytes: Long, frameBytes: Long): Boolean = cachedBytes + frameBytes <= CACHE_BUDGET_BYTES
}
