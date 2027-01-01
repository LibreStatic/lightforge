package com.librestatic.lightforge.feature.photos

import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.ceil

/**
 * The filter chips' hide offset in [-heightPx, 0] after a scroll of [deltaY] (negative while the
 * content moves up, i.e. scrolling down the timeline): hides on the way down, returns on the way up.
 */
internal fun stickyChipsOffset(current: Float, deltaY: Float, heightPx: Float): Float =
    (current + deltaY).coerceIn(-heightPx.coerceAtLeast(0f), 0f)

/**
 * Top of the chips row. It rides just under the scrolling header ([headerPx] minus [scrollPx]) and,
 * once the header is gone, sticks at the top shifted by the hide [offset]. Taking the larger of the two
 * keeps it continuous, so the row never jumps and is fully shown at the top of the timeline.
 */
internal fun stickyChipsY(headerPx: Float, scrollPx: Float, offset: Float): Float =
    maxOf(headerPx - scrollPx, offset)

/** Pixels at the top of the timeline taken by the header and the chips row, wherever the row is now. */
internal fun stickyChipsCover(headerPx: Float, chipsPx: Float, scrollPx: Float, offset: Float): Int =
    if (chipsPx <= 0f) 0 else ceil(stickyChipsY(headerPx, scrollPx, offset) + chipsPx).toInt().coerceAtLeast(0)

/**
 * How much of the timeline's top is covered right now ([stickyChipsCover]), for what floats over it. Read it
 * while placing or drawing: it changes on every scroll frame.
 */
internal val LocalTimelineTopCover = staticCompositionLocalOf<() -> Int> { { 0 } }
