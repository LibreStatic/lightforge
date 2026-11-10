package com.librestatic.lightforge.feature.cast

import kotlin.math.max
import kotlin.math.roundToInt

/** Decides whether a photo can be served as it is or has to become a downscaled, upright JPEG. */
object PhotoCastPlan {
    /** Longest side of a cast photo; TVs decode nothing larger than UHD reliably. */
    const val MAX_SIDE_PX = 3840

    /** Larger JPEGs are re-encoded so a slow renderer does not stall while loading them. */
    const val MAX_PASSTHROUGH_BYTES = 24L * 1024 * 1024

    sealed interface Plan {
        /** Serve the original bytes. */
        data object Passthrough : Plan

        /** Decode with the app's decoders, fit inside [width] x [height] (EXIF applied) and encode as JPEG. */
        data class Convert(val width: Int, val height: Int) : Plan
    }

    /**
     * [width] and [height] are the stored (unrotated) dimensions, 0 when unknown (e.g. HEIC the platform
     * cannot parse); [exifOrientation] is the EXIF orientation tag (1 = upright). With [stripLocation] a
     * JPEG is always re-encoded: that drops every metadata block (EXIF GPS, XMP) in one step.
     */
    fun decide(
        mimeType: String?,
        width: Int,
        height: Int,
        exifOrientation: Int,
        lengthBytes: Long?,
        stripLocation: Boolean = false,
    ): Plan {
        if (width <= 0 || height <= 0) return Plan.Convert(MAX_SIDE_PX, MAX_SIDE_PX)
        val (w, h) = if (isQuarterTurn(exifOrientation)) height to width else width to height
        val upright = exifOrientation <= 1
        val small = max(w, h) <= MAX_SIDE_PX
        val sizeOk = lengthBytes == null || lengthBytes <= MAX_PASSTHROUGH_BYTES
        val jpeg = mimeType.equals("image/jpeg", ignoreCase = true)
        if (jpeg && upright && small && sizeOk && !stripLocation) return Plan.Passthrough
        return fitWithin(w, h, MAX_SIDE_PX).let { Plan.Convert(it.first, it.second) }
    }

    /** EXIF orientations 5 to 8 swap width and height. */
    fun isQuarterTurn(exifOrientation: Int): Boolean = exifOrientation in 5..8

    /** Scales to fit a [maxSide] square, keeping the aspect ratio and never enlarging. */
    fun fitWithin(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val longest = max(width, height)
        if (longest <= maxSide) return width to height
        val scale = maxSide.toDouble() / longest
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }
}
