package com.librestatic.lightforge.feature.cast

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

    // TV decoders take H.264 up to 4096x2160 and no taller: a 1080x2520 phone recording is refused.
    private const val MAX_WIDTH = 4096
    private const val MAX_HEIGHT = 2160

    /** Widest a too-large video is scaled down to, i.e. UHD (an 8K 7680x4320 clip becomes 3840x2160). */
    const val DOWNSCALE_WIDTH = 3840

    fun decide(probe: VideoProbe): Plan {
        if (probe.videoMime == null) return Plan.Unplayable("The file has no video track")
        val container = probe.containerMime?.lowercase()
        val mp4 = container == "video/mp4" || container == "video/quicktime"
        val avc = probe.videoMime.equals("video/avc", ignoreCase = true)
        val aac = probe.audioMimes.all { it.equals("audio/mp4a-latm", ignoreCase = true) }
        val fits = probe.width <= MAX_WIDTH && probe.height <= MAX_HEIGHT
        if (mp4 && avc && aac && fits && !probe.isHdr) return Plan.Passthrough
        return Plan.Transcode(toneMapToSdr = probe.isHdr, downscaleHeight = if (fits) null else downscaledHeight(probe.width, probe.height))
    }

    /** The output height that fits the picture in [DOWNSCALE_WIDTH] x [MAX_HEIGHT], keeping the aspect ratio. */
    fun downscaledHeight(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return height.coerceAtLeast(2)
        val scaled = minOf(height.toLong(), MAX_HEIGHT.toLong(), height.toLong() * DOWNSCALE_WIDTH / width).toInt()
        return (scaled and 1.inv()).coerceAtLeast(2)
    }
}
