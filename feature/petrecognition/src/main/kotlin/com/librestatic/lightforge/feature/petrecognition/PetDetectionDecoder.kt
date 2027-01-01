package com.librestatic.lightforge.feature.petrecognition

import com.librestatic.lightforge.core.ml.AnimalBoxDecoder
import com.librestatic.lightforge.core.ml.PetRegion

internal data class PetDetection(val box: PetBox, val catScore: Float, val dogScore: Float) {
    val score get() = maxOf(catScore, dogScore)
    val species get() = if (catScore >= dogScore) PetSpecies.Cat else PetSpecies.Dog
}

/** The same detector as the one bundled for albums, read through the same decoder. */
internal object PetDetectionDecoder {
    const val Anchors = AnimalBoxDecoder.Anchors
    const val Classes = AnimalBoxDecoder.Classes
    val anchors get() = AnimalBoxDecoder.anchors

    fun decode(boxes: FloatArray, scores: FloatArray): List<PetDetection> =
        AnimalBoxDecoder.decode(boxes, scores).map { found ->
            PetDetection(found.region.run { PetBox(left, top, right, bottom) }, found.catScore, found.dogScore)
        }

    fun overlap(a: PetBox, b: PetBox): Float = a.region().overlap(b.region())
}

internal fun PetBox.region() = PetRegion(left, top, right, bottom)
