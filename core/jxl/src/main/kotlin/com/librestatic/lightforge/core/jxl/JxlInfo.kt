package com.librestatic.lightforge.core.jxl

/** Transfer function of the original JPEG XL color profile (libjxl `JxlTransferFunction`). */
enum class JxlTransfer {
    /** ICC-only profile; the transfer curve is not described by an enumerated encoding. */
    Unknown,
    Bt709,
    Linear,
    Srgb,
    Pq,
    Dci,
    Hlg,
    Gamma,
    ;

    companion object {
        internal fun fromNative(code: Int): JxlTransfer = when (code) {
            1 -> Bt709
            8 -> Linear
            13 -> Srgb
            16 -> Pq
            17 -> Dci
            18 -> Hlg
            65535 -> Gamma // libjxl's "gamma given explicitly" marker.
            else -> Unknown
        }
    }
}

/**
 * Header facts of a JPEG XL file. [width] and [height] are the codestream size *before* applying
 * [orientation]; use [orientedWidth] / [orientedHeight] for the size users see.
 */
data class JxlInfo(
    val width: Int,
    val height: Int,
    /** EXIF-style orientation 1..8 stored in the codestream. */
    val orientation: Int,
    val hasAnimation: Boolean,
    val hasAlpha: Boolean,
    val isGray: Boolean,
    /** True when the original profile is an ICC blob rather than an enumerated encoding. */
    val hasIccProfile: Boolean,
    val bitsPerSample: Int,
    /** Samples are floating point. */
    val isFloat: Boolean,
    val transfer: JxlTransfer,
    /** Intensity target in nits (255 for SDR). */
    val intensityTargetNits: Int,
    /** The original profile uses the BT.2100 (Rec.2020) primaries. */
    val hasRec2100Primaries: Boolean = false,
) {
    val swapsAxes: Boolean get() = orientation in 5..8
    val orientedWidth: Int get() = if (swapsAxes) height else width
    val orientedHeight: Int get() = if (swapsAxes) width else height

    /** PQ and HLG content is HDR. [JxlDecoder.decodeHdrToBitmap] keeps it; other paths tone-map. */
    val isHdr: Boolean get() = transfer == JxlTransfer.Pq || transfer == JxlTransfer.Hlg

    companion object {
        private const val FLAG_ANIMATION = 1
        private const val FLAG_ALPHA = 2
        private const val FLAG_GRAY = 4
        private const val FLAG_ICC = 8

        /**
         * Layout: width, height, orientation, flags (bit0 animation, bit1 alpha, bit2 gray,
         * bit3 ICC-only, bit4 premultiplied), bitsPerSample, exponentBits, transferFunction,
         * primaries, intensityTarget.
         */
        internal fun fromNative(values: IntArray?): JxlInfo? {
            if (values == null || values.size < NATIVE_FIELDS) return null
            val width = values[0]
            val height = values[1]
            if (width <= 0 || height <= 0) return null
            val flags = values[3]
            return JxlInfo(
                width = width,
                height = height,
                orientation = values[2].takeIf { it in 1..8 } ?: 1,
                hasAnimation = flags and FLAG_ANIMATION != 0,
                hasAlpha = flags and FLAG_ALPHA != 0,
                isGray = flags and FLAG_GRAY != 0,
                hasIccProfile = flags and FLAG_ICC != 0,
                bitsPerSample = values[4],
                isFloat = values[5] > 0,
                transfer = JxlTransfer.fromNative(values[6]),
                intensityTargetNits = values[8],
                hasRec2100Primaries = values[7] == PRIMARIES_2100,
            )
        }

        private const val NATIVE_FIELDS = 9
        private const val PRIMARIES_2100 = 9 // JXL_PRIMARIES_2100
    }
}

/** Native decode status codes (mirror `lightforge_jxl::Status`). */
internal object JxlStatus {
    const val OK = 0
    const val INVALID_INPUT = 1
    const val UNSUPPORTED = 2
    const val OUT_OF_MEMORY = 3
    const val BAD_TARGET = 4
    const val END_OF_ANIMATION = 5

    fun describe(code: Int): String = when (code) {
        INVALID_INPUT -> "invalid or truncated JPEG XL data"
        UNSUPPORTED -> "image too large to decode"
        OUT_OF_MEMORY -> "out of memory"
        BAD_TARGET -> "unusable output bitmap"
        else -> "status $code"
    }
}
