package com.librestatic.lightforge.feature.viewer

import kotlin.math.min

/** Window colour mode the viewer wants; [None] leaves the window as the host configured it. */
enum class ViewerColorMode { None, WideColorGamut, Hdr }

/** [targetHeadroom] is the `desiredHdrHeadroom` to ramp to (API 35+), or 0 when there is none to set. */
data class ViewerColorModePlan(val mode: ViewerColorMode, val targetHeadroom: Float = 0f)

object ViewerColorModePolicy {
    const val RampMillis = 300

    /**
     * HDR only while the settled page is an HDR photo ([photoHdr] non-null), the screen can show
     * it, the setting is on and the window is not in picture-in-picture. Otherwise wide gamut
     * (when [wideGamutFallback] and the screen supports it), exactly like before HDR existed.
     * [displayMaxHeadroom] caps the ramp at what the panel can show; null when unknown.
     */
    fun decide(
        sdk: Int,
        displayHdr: Boolean,
        wideGamutScreen: Boolean,
        hdrEnabled: Boolean,
        photoHdr: HdrInfo?,
        inPip: Boolean,
        displayMaxHeadroom: Float? = null,
        wideGamutFallback: Boolean = true,
    ): ViewerColorModePlan {
        if (sdk >= 34 && displayHdr && hdrEnabled && !inPip && photoHdr != null) {
            val target = if (sdk >= 35) {
                val cap = displayMaxHeadroom?.takeIf { it >= 1f } ?: photoHdr.peakHeadroom
                min(photoHdr.peakHeadroom, cap).coerceAtLeast(1f)
            } else {
                0f
            }
            return ViewerColorModePlan(ViewerColorMode.Hdr, target)
        }
        return if (wideGamutFallback && wideGamutScreen) {
            ViewerColorModePlan(ViewerColorMode.WideColorGamut)
        } else {
            ViewerColorModePlan(ViewerColorMode.None)
        }
    }

    /** Headroom [progress] (0..1) of the way from [from] to [to]. */
    fun rampHeadroom(from: Float, to: Float, progress: Float): Float =
        from + (to - from) * progress.coerceIn(0f, 1f)
}
