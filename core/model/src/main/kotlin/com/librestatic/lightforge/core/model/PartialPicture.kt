package com.librestatic.lightforge.core.model

import kotlin.math.abs

/** Longest edge of the copy of a picture that is looked at to tell whether anything shows. */
const val PartialPictureProbeDimension = 512

private const val FillTolerance = 8
private const val UsefulShare = 0.05

/**
 * What a decoder never reached is one flat colour up to the last pixel. Nothing shows when under
 * [UsefulShare] of the picture differs from that last pixel. [pixels] are ARGB.
 *
 * On its own this also holds for a complete flat photo: refuse a file only when the decoder also
 * says part of it is missing.
 */
fun pictureShowsNothing(pixels: IntArray): Boolean {
    val fill = pixels.lastOrNull() ?: return true
    val different = pixels.count { pixel ->
        (0..24 step 8).any { abs(((pixel ushr it) and 0xff) - ((fill ushr it) and 0xff)) > FillTolerance }
    }
    return different < pixels.size * UsefulShare
}
