package com.librestatic.lightforge.core.annotation

/** Time-independent annotation primitives shared by the video and photo editors. */
enum class AnnotationShape {
    Freehand, Line, Arrow, Rectangle, Oval, Triangle, Star, SpeechBubble,
}

enum class AnnotationAppearance { Pen, Highlighter, Blur, Mosaic }

/** A point in a frame normalized to 0..1 (slightly outside is tolerated), y pointing down. */
data class AnnotationPoint(val x: Float, val y: Float) {
    init {
        require(x.isFinite() && y.isFinite())
        require(x in -1f..2f && y in -1f..2f)
    }
}

data class AnnotationStyle(
    val appearance: AnnotationAppearance = AnnotationAppearance.Pen,
    val colorArgb: Int = 0xFFFF3B30.toInt(),
    val strokeWidth: Float = 0.012f,
    val opacity: Float = 1f,
    val filled: Boolean = false,
    val intensity: Float = 0.55f,
) {
    init {
        require(strokeWidth in 0.001f..0.25f)
        require(opacity in 0f..1f)
        require(intensity in 0f..1f)
    }
}

/** A transform relative to the layer's authored geometry. Translation uses normalized frame units. */
data class AnnotationTransform(
    val translationX: Float = 0f,
    val translationY: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDegrees: Float = 0f,
) {
    init {
        require(listOf(translationX, translationY, scaleX, scaleY, rotationDegrees).all(Float::isFinite))
        require(scaleX in 0.05f..20f && scaleY in 0.05f..20f)
    }
}
