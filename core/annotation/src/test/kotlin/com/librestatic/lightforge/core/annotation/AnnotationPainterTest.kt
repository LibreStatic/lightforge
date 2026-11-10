package com.librestatic.lightforge.core.annotation

import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnnotationPainterTest {
    @Test
    fun highlighterIsTranslucentAndStrokeScalesWithMinimumDimension() {
        val paint = AnnotationPainter.paint(
            AnnotationShape.Freehand,
            AnnotationStyle(AnnotationAppearance.Highlighter, strokeWidth = 0.02f, opacity = 1f),
            minimumDimension = 1000f,
        )
        assertEquals(20f, paint.strokeWidth, 1e-3f)
        assertEquals((0.38f * 255).toInt(), paint.alpha)
        assertEquals(Paint.Style.STROKE, paint.style)
    }

    @Test
    fun redactMasksEncodeKindAndIntensityInColour() {
        val blur = AnnotationPainter.paint(AnnotationShape.Rectangle, AnnotationStyle(AnnotationAppearance.Blur, intensity = 1f), 100f)
        val mosaic = AnnotationPainter.paint(AnnotationShape.Oval, AnnotationStyle(AnnotationAppearance.Mosaic, intensity = 0f), 100f)
        assertEquals(Paint.Style.FILL, blur.style)
        assertEquals(Color.rgb(255, 255, 0), blur.color)
        assertEquals(Color.rgb(0, 0, 255), mosaic.color)
    }

    @Test
    fun linesAreNeverFilled() {
        val paint = AnnotationPainter.paint(AnnotationShape.Arrow, AnnotationStyle(filled = true), 100f)
        assertEquals(Paint.Style.STROKE, paint.style)
    }

    @Test
    fun densifyKeepsEndpointsAndBoundsStep() {
        val path = densifyEraserPath(listOf(AnnotationPoint(0f, 0f), AnnotationPoint(0.5f, 0f)))
        assertEquals(AnnotationPoint(0f, 0f), path.first())
        assertEquals(0.5f, path.last().x, 1e-4f)
        assertTrue(path.zipWithNext().all { (a, b) -> b.x - a.x <= 0.0121f })
    }
}
