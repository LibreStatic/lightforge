package com.librestatic.lightforge.core.ml

import android.content.Context
import android.graphics.Bitmap
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import java.io.Closeable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/** One animal found in a photo, and how much it looks like a cat and like a dog to the detector. */
data class AnimalBox(val region: PetRegion, val catScore: Float, val dogScore: Float) {
    val score get() = maxOf(catScore, dogScore)
}

/** Finds every cat and dog of a photo, one box each. */
fun interface AnimalDetection {
    fun find(bitmap: Bitmap): List<AnimalBox>
}

/** EfficientDet-Lite0 metadata: 19206 fixed SSD anchors, YXHW, exponential size, scales 1. */
object AnimalBoxDecoder {
    const val InputPixels = 320
    const val Anchors = 19206
    const val Classes = 90
    private const val CatClass = 16
    private const val DogClass = 17

    // Generated from the model's fixed-anchor grids, checked against all embedded anchor values.
    val anchors: FloatArray by lazy {
        val result = ArrayList<Float>(Anchors * 4)
        for (grid in listOf(40, 20, 10, 5, 3)) for (y in 0 until grid) for (x in 0 until grid)
            for (scale in 0..2) for (aspect in listOf(1.0, 2.0, 0.5)) {
                val size = 3.0 / grid * 2.0.pow(scale / 3.0)
                result += ((x + 0.5) / grid).toFloat()
                result += ((y + 0.5) / grid).toFloat()
                result += (size * sqrt(aspect)).toFloat()
                result += (size / sqrt(aspect)).toFloat()
            }
        result.toFloatArray().also { check(it.size == Anchors * 4) }
    }

    /** The photo stretched to the detector's square, as RGB in -1..1. */
    fun input(bitmap: Bitmap): FloatArray {
        val scaled = Bitmap.createScaledBitmap(bitmap, InputPixels, InputPixels, true)
        try {
            val pixels = IntArray(InputPixels * InputPixels)
            scaled.getPixels(pixels, 0, InputPixels, 0, 0, InputPixels, InputPixels)
            val input = FloatArray(pixels.size * 3)
            pixels.forEachIndexed { i, p ->
                input[i * 3] = (((p ushr 16) and 255) - 127.5f) / 127.5f
                input[i * 3 + 1] = (((p ushr 8) and 255) - 127.5f) / 127.5f
                input[i * 3 + 2] = ((p and 255) - 127.5f) / 127.5f
            }
            return input
        } finally { if (scaled !== bitmap) scaled.recycle() }
    }

    fun decode(boxes: FloatArray, scores: FloatArray, threshold: Float = 0.35f): List<AnimalBox> {
        require(boxes.size == Anchors * 4 && scores.size == Anchors * Classes)
        val candidates = ArrayList<AnimalBox>()
        for (index in 0 until Anchors) {
            val cat = scores[index * Classes + CatClass]
            val dog = scores[index * Classes + DogClass]
            if (!cat.isFinite() || !dog.isFinite() || maxOf(cat, dog) < threshold) continue
            val offset = index * 4
            val y = boxes[offset]; val x = boxes[offset + 1]
            val h = boxes[offset + 2]; val w = boxes[offset + 3]
            if (!listOf(x, y, w, h).all(Float::isFinite) || w !in -10f..10f || h !in -10f..10f) continue
            val cx = x * anchors[offset + 2] + anchors[offset]
            val cy = y * anchors[offset + 3] + anchors[offset + 1]
            val width = exp(w) * anchors[offset + 2]
            val height = exp(h) * anchors[offset + 3]
            val l = (cx - width / 2).coerceIn(0f, 1f); val r = (cx + width / 2).coerceIn(0f, 1f)
            val t = (cy - height / 2).coerceIn(0f, 1f); val b = (cy + height / 2).coerceIn(0f, 1f)
            if (r - l < 0.005f || b - t < 0.005f) continue
            candidates += AnimalBox(PetRegion(l, t, r, b), cat.coerceIn(0f, 1f), dog.coerceIn(0f, 1f))
        }
        val kept = ArrayList<AnimalBox>()
        for (candidate in candidates.sortedByDescending { it.score }) {
            if (kept.none { it.region.overlap(candidate.region) > 0.5f }) kept += candidate
        }
        return kept
    }
}

/**
 * Names the animal of one box. The recogniser, shown that animal alone, is right more often than the detector, which
 * takes some tabbies for dogs; the detector decides when the recogniser gives both species about the same score.
 */
object AnimalSpecies {
    /** Weaker boxes are often a second look at an animal that already has one. */
    const val MinimumBox = 0.40f
    private const val MinimumLabel = 0.70f
    private const val LabelLead = 0.10f
    private const val BoxLead = 0.20f

    /** True for a cat, false for a dog, null when nothing says which. */
    fun isCat(box: AnimalBox, catLabel: Float, dogLabel: Float): Boolean? = when {
        box.score < MinimumBox -> null
        maxOf(catLabel, dogLabel) >= MinimumLabel && abs(catLabel - dogLabel) >= LabelLead -> catLabel > dogLabel
        abs(box.catScore - box.dogScore) >= BoxLead -> box.catScore > box.dogScore
        else -> null
    }
}

/** The detector that ships with the app, so albums count every animal without downloading the individual-pet files. */
class BundledAnimalDetector(context: Context) : AnimalDetection, Closeable {
    private val model = CompiledModel.create(
        context.assets, ModelAsset, CompiledModel.Options(Accelerator.CPU), LiteRtEnvironments.shared(context),
    )
    private val input: TensorBuffer = model.createInputBuffer("images", Signature)
    private val boxes: TensorBuffer = model.createOutputBuffer("output_0", Signature)
    private val scores: TensorBuffer = model.createOutputBuffer("output_1", Signature)

    @Synchronized
    override fun find(bitmap: Bitmap): List<AnimalBox> {
        input.writeFloat(AnimalBoxDecoder.input(bitmap))
        model.run(mapOf("images" to input), mapOf("output_0" to boxes, "output_1" to scores), Signature)
        return AnimalBoxDecoder.decode(boxes.readFloat(), scores.readFloat())
    }

    override fun close() { scores.close(); boxes.close(); input.close(); model.close() }

    private companion object {
        /** MediaPipe EfficientDet-Lite0 float32 v1, sha256 40338edf…96dbf58; the individual-pet files use the same one. */
        const val ModelAsset = "models/efficientdet_lite0.tflite"
        const val Signature = "serving_default"
    }
}
