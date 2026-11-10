package com.librestatic.lightforge.core.editing.video

import com.librestatic.lightforge.core.annotation.AnnotationShape
import com.librestatic.lightforge.core.annotation.AnnotationStyle
import com.librestatic.lightforge.core.annotation.AnnotationTransform
import com.librestatic.lightforge.core.annotation.AnnotationPoint
import java.util.UUID
import kotlin.math.abs

enum class VideoAnnotationTrackingMode { Fixed, Keyframes, Automatic }

data class VideoAnnotationKeyframe(
    val timeMillis: Long,
    val transform: AnnotationTransform,
    /** Confidence is populated by automatic tracking and remains 1 for manual keyframes. */
    val confidence: Float = 1f,
) {
    init {
        require(timeMillis >= 0)
        require(confidence in 0f..1f)
    }
}

data class VideoAnnotationLayer(
    val id: String = UUID.randomUUID().toString(),
    val shape: AnnotationShape,
    val points: List<AnnotationPoint>,
    val style: AnnotationStyle = AnnotationStyle(),
    val startMillis: Long,
    val endMillis: Long,
    val trackingMode: VideoAnnotationTrackingMode = VideoAnnotationTrackingMode.Fixed,
    val keyframes: List<VideoAnnotationKeyframe> = emptyList(),
) {
    init {
        require(startMillis >= 0 && endMillis > startMillis)
        require(points.isNotEmpty())
        require(shape == AnnotationShape.Freehand || points.size >= 2)
        require(keyframes == keyframes.sortedBy(VideoAnnotationKeyframe::timeMillis))
        require(keyframes.all { it.timeMillis in startMillis..endMillis })
    }

    fun transformAt(timeMillis: Long): AnnotationTransform {
        if (trackingMode == VideoAnnotationTrackingMode.Fixed || keyframes.isEmpty()) {
            return keyframes.firstOrNull()?.transform ?: AnnotationTransform()
        }
        val rightIndex = keyframes.indexOfFirst { it.timeMillis >= timeMillis }
        if (rightIndex < 0) return keyframes.last().transform
        if (rightIndex == 0) return keyframes.first().transform
        val left = keyframes[rightIndex - 1]
        val right = keyframes[rightIndex]
        val span = (right.timeMillis - left.timeMillis).coerceAtLeast(1)
        val fraction = ((timeMillis - left.timeMillis).toFloat() / span).coerceIn(0f, 1f)
        return interpolate(left.transform, right.transform, fraction)
    }

    val isVisibleAt: (Long) -> Boolean get() = { it in startMillis until endMillis }
}

internal fun interpolate(
    start: AnnotationTransform,
    end: AnnotationTransform,
    fraction: Float,
): AnnotationTransform {
    fun lerp(a: Float, b: Float) = a + (b - a) * fraction
    var rotationDelta = (end.rotationDegrees - start.rotationDegrees) % 360f
    if (abs(rotationDelta) > 180f) rotationDelta -= 360f * kotlin.math.sign(rotationDelta)
    return AnnotationTransform(
        translationX = lerp(start.translationX, end.translationX),
        translationY = lerp(start.translationY, end.translationY),
        scaleX = lerp(start.scaleX, end.scaleX),
        scaleY = lerp(start.scaleY, end.scaleY),
        rotationDegrees = start.rotationDegrees + rotationDelta * fraction,
    )
}
