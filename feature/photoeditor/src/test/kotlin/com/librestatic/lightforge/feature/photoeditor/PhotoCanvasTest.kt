package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoCanvasTest {
    // A landscape photo near the top of a portrait screen.
    private val layout = CanvasLayout(Size(400f, 800f), Rect(0f, 100f, 400f, 500f), Size(400f, 300f))
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Unconfined + clock)

    @After
    fun tearDown() = scope.cancel()

    private fun canvas(fill: Boolean = false) = PhotoCanvasState(scope).also { it.update(layout, fill, lock = false) }

    private fun finishAnimation() {
        for (frame in 0..40) clock.sendFrame(frame * 16_000_000L)
    }

    @Test
    fun fillCoversTheWholeStageFromItsMiddle() {
        val fill = layout.rest(fill = true)
        assertEquals(800f / 300f, fill.scale, 0.001f)
        // Viewport centre (200, 300) moves to the stage centre (200, 400).
        assertEquals(Offset(0f, 100f), fill.offset)
        assertEquals(CanvasTransform.Identity, layout.rest(fill = false))
    }

    @Test
    fun everyCornerCanReachTheMiddleOfTheScreen() {
        listOf(1f, 3f).forEach { scale ->
            val range = layout.panRange(scale, free = true)
            val center = layout.viewport.center
            // Offset that puts the photo's bottom right, then top left, corner in the middle of the stage.
            val bottomRight = Offset(200f - center.x - 200f * scale, 400f - center.y - 150f * scale)
            val topLeft = Offset(200f - center.x + 200f * scale, 400f - center.y + 150f * scale)
            listOf(bottomRight, topLeft).forEach { offset ->
                assertEquals(CanvasTransform(scale, offset), layout.clamp(CanvasTransform(scale, offset), free = true))
                assertTrue(offset.x in range.left..range.right && offset.y in range.top..range.bottom)
            }
        }
    }

    @Test
    fun withoutFreeMovementThePhotoStopsAtItsEdges() {
        assertEquals(CanvasTransform.Identity, layout.clamp(CanvasTransform(1f, Offset(50f, 50f)), free = false))
        // 2x: 800 x 600 in a 400 x 400 viewport.
        assertEquals(Offset(200f, -100f), layout.clamp(CanvasTransform(2f, Offset(900f, -900f)), free = false).offset)
        assertEquals(1f, layout.clamp(CanvasTransform(0.6f), free = false).scale, 0f)
    }

    @Test
    fun turningFreeMovementOffBringsThePhotoBackToItsEdges() {
        val canvas = PhotoCanvasState(scope, CanvasTransform(2f, Offset(500f, 0f))).also { it.update(layout, fill = false, lock = false) }
        canvas.bringInside()
        finishAnimation()
        assertEquals(CanvasTransform(2f, Offset(200f, 0f)), canvas.transform)
    }

    @Test
    fun onlyAPhotoUnderTheStatusBarIsDarkenedThere() {
        val rest = layout.photoBounds(CanvasTransform.Identity)
        assertEquals(Rect(0f, 150f, 400f, 450f), rest)
        assertEquals(0f, statusBarScrimStrength(rest, bar = 40f, width = 400f), 0f)
        assertEquals(1f, statusBarScrimStrength(layout.photoBounds(layout.rest(fill = true)), bar = 40f, width = 400f), 0f)
        assertEquals(0.5f, statusBarScrimStrength(Rect(0f, 30f, 400f, 300f), bar = 40f, width = 400f), 0f)
        assertEquals(0f, statusBarScrimStrength(Rect(400f, 0f, 800f, 300f), bar = 40f, width = 400f), 0f)
    }

    @Test
    fun zoomKeepsThePointUnderTheFingersInPlace() {
        val finger = Offset(300f, 350f)
        val zoomed = layout.gesture(CanvasTransform.Identity, finger, Offset.Zero, 2f, free = true)
        fun onScreen(transform: CanvasTransform, point: Offset) = layout.viewport.center + transform.offset + point * transform.scale
        val point = finger - layout.viewport.center
        assertEquals(finger, onScreen(zoomed, point))
    }

    @Test
    fun fillDoesNotLimitTheZoom() {
        val fit = canvas()
        val fill = canvas(fill = true)
        listOf(fit, fill).forEach { it.gesture(Offset(200f, 400f), Offset.Zero, 0.01f, free = true) }
        assertEquals(PhotoCanvasMinZoom, fit.transform.scale, 0f)
        assertEquals(PhotoCanvasMinZoom, fill.transform.scale, 0f)
        listOf(fit, fill).forEach { it.gesture(Offset(200f, 400f), Offset.Zero, 1000f, free = true) }
        assertEquals(fit.transform.scale, fill.transform.scale, 0f)
    }

    @Test
    fun choosingAModeWhileZoomedGoesToItsPosition() {
        val canvas = canvas()
        canvas.gesture(Offset(300f, 300f), Offset(40f, -30f), 3f, free = true)
        canvas.show(fill = true)
        finishAnimation()
        assertTrue(canvas.isAtRest)
        assertEquals(layout.rest(fill = true), canvas.transform)

        canvas.gesture(Offset(300f, 300f), Offset(40f, -30f), 1.5f, free = true)
        canvas.show(fill = false)
        finishAnimation()
        assertEquals(CanvasTransform.Identity, canvas.transform)
    }

    @Test
    fun resetKeepsTheMode() {
        listOf(false, true).forEach { fill ->
            val canvas = canvas(fill)
            canvas.gesture(Offset(100f, 100f), Offset(60f, 60f), 2f, free = true)
            assertFalse(canvas.isAtRest)
            canvas.reset()
            finishAnimation()
            assertEquals(fill, canvas.fill)
            assertEquals(layout.rest(fill), canvas.transform)
            assertEquals(1f, canvas.relativeScale, 0f)
        }
    }

    @Test
    fun aMovedPhotoStaysPutWhenTheLayoutChangesAndARestingOneFollows() {
        val next = CanvasLayout(layout.stage, Rect(0f, 100f, 400f, 800f), layout.content)
        val resting = canvas(fill = true).also { it.update(next, fill = true, lock = false) }
        assertEquals(next.rest(fill = true), resting.transform)

        val moved = canvas()
        moved.gesture(Offset(200f, 300f), Offset(30f, 20f), 2f, free = true)
        val before = layout.viewport.center + moved.transform.offset
        moved.update(next, fill = false, lock = false)
        assertEquals(before, next.viewport.center + moved.transform.offset)
    }

    @Test
    fun theCropToolPinsThePhotoToItsFittedPlace() {
        val canvas = canvas(fill = true)
        canvas.gesture(Offset(200f, 300f), Offset(30f, 20f), 2f, free = true)
        canvas.update(layout, fill = true, lock = true)
        assertEquals(CanvasTransform.Identity, canvas.transform)
        canvas.update(layout, fill = true, lock = false)
        assertEquals(layout.rest(fill = true), canvas.transform)
    }
}
