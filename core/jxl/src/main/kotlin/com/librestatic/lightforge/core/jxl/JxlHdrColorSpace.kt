package com.librestatic.lightforge.core.jxl

import android.graphics.ColorSpace

/**
 * Platform color space for an HDR JPEG XL, or null when it cannot be represented without a
 * conversion. Only Rec.2100 (Rec.2020 primaries) PQ and HLG map onto Android's named spaces.
 */
internal fun hdrColorSpaceNameFor(info: JxlInfo): ColorSpace.Named? {
    if (!info.hasRec2100Primaries || info.hasIccProfile || info.isGray) return null
    return when (info.transfer) {
        JxlTransfer.Pq -> ColorSpace.Named.BT2020_PQ
        JxlTransfer.Hlg -> ColorSpace.Named.BT2020_HLG
        else -> null
    }
}
