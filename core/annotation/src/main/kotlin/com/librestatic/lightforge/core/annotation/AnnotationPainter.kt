package com.librestatic.lightforge.core.annotation

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF

/** Draws annotation shapes with their style; shared by the video and photo rasterizers. */
object AnnotationPainter {
    /**
     * Draws [shape] through [points] (normalized to the canvas size) onto [target], applying [transform]
     * around the shape's centre. Blur and Mosaic appearances are drawn as intensity-coded mask colours.
     */
    fun draw(
        target: Canvas,
        shape: AnnotationShape,
        points: List<AnnotationPoint>,
        style: AnnotationStyle,
        transform: AnnotationTransform = AnnotationTransform(),
    ) {
        val width = target.width.toFloat()
        val height = target.height.toFloat()
        drawSized(target, width, height, shape, points, style, transform)
    }

    /** As [draw], but with an explicit logical size instead of the canvas size (for tiles and scaled canvases). */
    fun drawSized(
        target: Canvas,
        width: Float,
        height: Float,
        shape: AnnotationShape,
        points: List<AnnotationPoint>,
        style: AnnotationStyle,
        transform: AnnotationTransform = AnnotationTransform(),
    ) {
        val path = AnnotationGeometry.path(shape, points, width, height)
        @Suppress("DEPRECATION")
        val bounds = RectF().also { path.computeBounds(it, true) }
        val matrix = transformMatrix(bounds, transform, width, height)
        path.transform(matrix)
        val paint = paint(shape, style, minOf(width, height))
        target.drawPath(path, paint)
        if (shape == AnnotationShape.Arrow) {
            target.drawPath(
                AnnotationGeometry.arrowHead(points, style.strokeWidth * minOf(width, height) * 5f, width, height)
                    .also { it.transform(matrix) },
                paint,
            )
        }
    }

    /** Scale then rotate about the centre of [bounds], then translate by the normalized offset. */
    fun transformMatrix(bounds: RectF, transform: AnnotationTransform, width: Float, height: Float): Matrix =
        Matrix().apply {
            postScale(transform.scaleX, transform.scaleY, bounds.centerX(), bounds.centerY())
            postRotate(transform.rotationDegrees, bounds.centerX(), bounds.centerY())
            postTranslate(transform.translationX * width, transform.translationY * height)
        }

    fun paint(shape: AnnotationShape, style: AnnotationStyle, minimumDimension: Float) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val redact = style.appearance == AnnotationAppearance.Blur || style.appearance == AnnotationAppearance.Mosaic
            strokeWidth = style.strokeWidth * minimumDimension
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.style = if (shape != AnnotationShape.Line && shape != AnnotationShape.Arrow &&
                (style.filled || (redact && shape != AnnotationShape.Freehand))
            ) Paint.Style.FILL else Paint.Style.STROKE
            color = when (style.appearance) {
                AnnotationAppearance.Pen, AnnotationAppearance.Highlighter -> style.colorArgb
                AnnotationAppearance.Blur -> Color.rgb(255, (style.intensity * 255).toInt(), 0)
                AnnotationAppearance.Mosaic -> Color.rgb(0, (style.intensity * 255).toInt(), 255)
            }
            alpha = when (style.appearance) {
                AnnotationAppearance.Highlighter -> (style.opacity * 0.38f * 255).toInt()
                AnnotationAppearance.Pen -> (style.opacity * 255).toInt()
                else -> 255
            }.coerceIn(0, 255)
        }
}
