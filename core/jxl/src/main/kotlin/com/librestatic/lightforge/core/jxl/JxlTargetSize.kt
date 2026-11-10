package com.librestatic.lightforge.core.jxl

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Output-size policy: fit inside a box and a pixel budget, never upscale. */
object JxlTargetSize {
    /** libjxl can render a DC-only pass at 1/8 size; use it when the target is at least this much smaller. */
    const val PREVIEW_DIVISOR = 8

    data class Size(val width: Int, val height: Int)

    fun fit(orientedWidth: Int, orientedHeight: Int, maxWidth: Int, maxHeight: Int, maxPixels: Long): Size {
        require(orientedWidth > 0 && orientedHeight > 0) { "Image size must be positive" }
        require(maxWidth > 0 && maxHeight > 0 && maxPixels > 0) { "Bounds must be positive" }
        var scale = min(1.0, min(maxWidth.toDouble() / orientedWidth, maxHeight.toDouble() / orientedHeight))
        val pixels = orientedWidth.toDouble() * orientedHeight
        if (pixels * scale * scale > maxPixels) scale = sqrt(maxPixels / pixels)
        if (scale >= 1.0) return Size(orientedWidth, orientedHeight)
        return Size(
            max(1, (orientedWidth * scale).toInt()).coerceAtMost(orientedWidth),
            max(1, (orientedHeight * scale).toInt()).coerceAtMost(orientedHeight),
        )
    }

    /** True when the target is small enough that the 1/8 DC pass carries all the detail needed. */
    fun canUseDcPreview(orientedWidth: Int, orientedHeight: Int, target: Size): Boolean =
        orientedWidth / PREVIEW_DIVISOR >= target.width && orientedHeight / PREVIEW_DIVISOR >= target.height
}
