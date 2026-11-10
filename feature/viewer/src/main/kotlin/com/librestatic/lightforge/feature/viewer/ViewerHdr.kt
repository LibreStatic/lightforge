package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build

/**
 * An Ultra HDR photo's gain map, as seen by the viewer. [peakHeadroom] is the HDR/SDR ratio at
 * which the map is fully applied (`Gainmap.displayRatioForFullHdr`), clamped to a sane range.
 */
data class HdrInfo(val peakHeadroom: Float) {
    companion object {
        const val MinHeadroom = 1f
        const val MaxHeadroom = 16f

        /** Ratios at or below this carry no visible HDR, so the photo is treated as SDR. */
        const val NegligibleHeadroom = 1.05f

        fun fromDisplayRatio(ratio: Float): HdrInfo? {
            val sane = if (ratio.isNaN()) return null else ratio.coerceIn(MinHeadroom, MaxHeadroom)
            return if (sane <= NegligibleHeadroom) null else HdrInfo(sane)
        }
    }
}

/** HDR info taken from the decoded bitmap itself (API 34+), never from file metadata. */
internal fun Drawable.hdrInfoOrNull(): HdrInfo? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
    val bitmap = (this as? BitmapDrawable)?.bitmap ?: return null
    if (bitmap.isRecycled) return null
    if (bitmap.config == Bitmap.Config.RGBA_F16 && bitmap.colorSpace.isRec2100HdrTransfer()) {
        // A PQ/HLG bitmap (JPEG XL) has no gain map; assume typical mastering (~1000 nits over a
        // 203-nit white). The ramp is capped to what the panel offers anyway.
        return HdrInfo(Rec2100TypicalHeadroom)
    }
    if (!bitmap.hasGainmap()) return null
    val gainmap = bitmap.gainmap ?: return null
    return HdrInfo.fromDisplayRatio(gainmap.displayRatioForFullHdr)
}

private const val Rec2100TypicalHeadroom = 4f

private fun ColorSpace?.isRec2100HdrTransfer(): Boolean =
    this == ColorSpace.get(ColorSpace.Named.BT2020_PQ) || this == ColorSpace.get(ColorSpace.Named.BT2020_HLG)
