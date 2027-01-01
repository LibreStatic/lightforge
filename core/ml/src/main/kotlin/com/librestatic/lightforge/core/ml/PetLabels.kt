package com.librestatic.lightforge.core.ml

import android.graphics.Bitmap

/** One label of the whole-image recogniser, before it is stored. */
internal data class DetectedLabel(val canonical: String, val raw: String, val confidence: Float)

/** Part of a photo, in fractions of its width and height. */
data class PetRegion(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** Shared area over joined area: 0 for two separate places, 1 for the same one. */
    fun overlap(other: PetRegion): Float {
        val shared = (minOf(right, other.right) - maxOf(left, other.left)).coerceAtLeast(0f) *
            (minOf(bottom, other.bottom) - maxOf(top, other.top)).coerceAtLeast(0f)
        val joined = (right - left) * (bottom - top) +
            (other.right - other.left) * (other.bottom - other.top) - shared
        return if (joined > 0f) shared / joined else 0f
    }
}

/**
 * Decides whether a photo shows a dog, a cat or both. The recogniser scores the whole image and cannot count: a single
 * animal often gets 0.9 for both species. So its answer only says that there may be a pet, and the detector finds each
 * animal and what it is. Every other animal keeps its own label and never competes here.
 */
internal object PetLabels {
    const val Dog = "dog"
    const val Cat = "cat"

    /** Lowest score asked of the recogniser, so the second species of one animal can be compared with the first. */
    const val HintConfidence = 0.30f

    /**
     * [labels] with dog and cat settled. [animals] names the animals found in the photo; it runs only for a photo that
     * seems to show one. When it finds none, the surer species of the whole image stays alone.
     */
    suspend fun resolve(
        labels: List<DetectedLabel>,
        animals: suspend () -> List<DetectedLabel>,
    ): List<DetectedLabel> {
        val first = listOfNotNull(labels.strongest(Dog), labels.strongest(Cat)).maxByOrNull { it.confidence }
            ?: return labels
        val others = labels.filterNot { it.canonical == Dog || it.canonical == Cat }
        if (first.confidence < ImageLabelMlEngine.MinConfidence) return others
        val found = animals()
        return others + listOfNotNull(found.strongest(Dog), found.strongest(Cat)).ifEmpty { listOf(first) }
    }

    /** The species of [box] once the recogniser has seen that animal alone; null when it cannot be told. */
    fun animal(box: AnimalBox, seen: List<DetectedLabel>): DetectedLabel? {
        val cat = seen.strongest(Cat)?.confidence ?: 0f
        val dog = seen.strongest(Dog)?.confidence ?: 0f
        val isCat = AnimalSpecies.isCat(box, cat, dog) ?: return null
        val species = if (isCat) Cat else Dog
        val confidence = maxOf(box.score, if (isCat) cat else dog, ImageLabelMlEngine.MinConfidence)
        return DetectedLabel(species, species.replaceFirstChar(Char::uppercase), confidence)
    }

    fun crop(bitmap: Bitmap, region: PetRegion, minimumPixels: Int): Bitmap? =
        pixels(region, bitmap.width, bitmap.height, minimumPixels)?.let { (left, top, width, height) ->
            Bitmap.createBitmap(bitmap, left, top, width, height)
        }

    /** Left, top, width and height of [region]; null when a side is under [minimum], which the recogniser refuses. */
    fun pixels(region: PetRegion, width: Int, height: Int, minimum: Int): List<Int>? {
        val left = (region.left * width).toInt().coerceIn(0, width - 1)
        val top = (region.top * height).toInt().coerceIn(0, height - 1)
        val right = (region.right * width).toInt().coerceIn(left + 1, width)
        val bottom = (region.bottom * height).toInt().coerceIn(top + 1, height)
        return listOf(left, top, right - left, bottom - top).takeIf { right - left >= minimum && bottom - top >= minimum }
    }

    private fun List<DetectedLabel>.strongest(canonical: String) =
        filter { it.canonical == canonical }.maxByOrNull { it.confidence }
}
