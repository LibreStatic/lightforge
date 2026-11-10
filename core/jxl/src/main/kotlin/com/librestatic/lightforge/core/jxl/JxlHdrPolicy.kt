package com.librestatic.lightforge.core.jxl

/** SDK gates for the HDR path, kept free of framework calls so they can be unit tested. */
object JxlHdrPolicy {
    /** `ColorSpace.Named.BT2020_PQ` and `BT2020_HLG` exist from API 34 (UPSIDE_DOWN_CAKE). */
    const val MIN_SDK_FOR_HDR_BITMAPS = 34

    fun platformSupportsHdrBitmaps(sdk: Int): Boolean = sdk >= MIN_SDK_FOR_HDR_BITMAPS
}
