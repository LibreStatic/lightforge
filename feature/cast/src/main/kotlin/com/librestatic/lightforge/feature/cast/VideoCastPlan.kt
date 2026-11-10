package com.librestatic.lightforge.feature.cast

import kotlin.math.max

/** What the container of a video holds, as read by MediaExtractor. */
data class VideoProbe(
    val containerMime: String?,
    val videoMime: String?,
    val audioMimes: List<String>,
    val width: Int,
    val height: Int,
    /** PQ or HLG transfer: H.264 cannot carry it, so it has to be tone mapped. */
    val isHdr: Boolean = false,
)

/** H.264/AAC in MP4 plays on practically every DLNA renderer; anything else is converted first. */
object VideoCastPlan {
    sealed interface Plan {
        data object Passthrough : Plan
        data class Transcode(val toneMapToSdr: Boolean, val downscaleHeight: Int? = null) : Plan
        data class Unplayable(val reason: String) : Plan
    }

    private const val MAX_PASSTHROUGH_SIDE = 4096

    /** Longest side a too-large video is scaled down to, i.e. UHD (an 8K 7680x4320 clip becomes 3840x2160). */
    const val DOWNSCALE_LONG_SIDE = 3840

    fun decide(probe: VideoProbe): Plan {
        if (probe.videoMime == null) return Plan.Unplayable("The file has no video track")
        val container = probe.containerMime?.lowercase()
        val mp4 = container == "video/mp4" || container == "video/quicktime"
        val avc = probe.videoMime.equals("video/avc", ignoreCase = true)
        val aac = probe.audioMimes.all { it.equals("audio/mp4a-latm", ignoreCase = true) }
        val fits = max(probe.width, probe.height) <= MAX_PASSTHROUGH_SIDE
        if (mp4 && avc && aac && fits && !probe.isHdr) return Plan.Passthrough
        return Plan.Transcode(toneMapToSdr = probe.isHdr, downscaleHeight = if (fits) null else downscaledHeight(probe.width, probe.height))
    }

    /** The output height that brings the longest side down to [DOWNSCALE_LONG_SIDE], keeping the aspect ratio. */
    fun downscaledHeight(width: Int, height: Int): Int {
        val longest = max(width, height)
        if (longest <= DOWNSCALE_LONG_SIDE || height <= 0) return height.coerceAtLeast(2)
        val scaled = (height.toLong() * DOWNSCALE_LONG_SIDE / longest).toInt()
        return (scaled and 1.inv()).coerceAtLeast(2)
    }
}
