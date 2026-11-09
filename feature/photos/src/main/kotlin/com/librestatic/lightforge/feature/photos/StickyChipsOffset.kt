package com.librestatic.lightforge.feature.photos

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
