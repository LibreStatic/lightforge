package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.ui.geometry.Offset
import com.librestatic.lightforge.core.model.DrawBrush
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.model.DrawPoint
import com.librestatic.lightforge.core.model.DrawShapeKind
import com.librestatic.lightforge.core.model.DrawTransform
import com.librestatic.lightforge.core.model.RedactMode
import com.librestatic.lightforge.core.model.RedactRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoDrawModelsTest {
    // A 1000 x 500 source: the shorter side is 500 px.
    private val w = 1000f
    private val h = 500f
    private val style = PhotoDrawStyle()

    private fun pen(vararg points: Pair<Float, Float>, width: Float = 0.02f) =
        DrawLayer.Stroke(brush = DrawBrush.Pen, points = points.map { DrawPoint(it.first, it.second) }, colorArgb = -1, strokeWidth = width)

    private fun hit(layer: DrawLayer, x: Float, y: Float, slop: Float = 0f) = hitsLayer(layer, Offset(x, y), w, h, slop)

    @Test
    fun everyToolHasOneGestureAndTheRightControls() {
        assertEquals(PhotoDrawGesture.Freehand, PhotoDrawTool.Pen.gesture)
        assertEquals(PhotoDrawGesture.Freehand, PhotoDrawTool.PixelateBrush.gesture)
        assertEquals(PhotoDrawGesture.Drag, PhotoDrawTool.BlurRegion.gesture)
        assertEquals(PhotoDrawGesture.Drag, PhotoDrawTool.Arrow.gesture)
        assertEquals(PhotoDrawGesture.Erase, PhotoDrawTool.Eraser.gesture)
        assertEquals(PhotoDrawGesture.Place, PhotoDrawTool.Emoji.gesture)
        assertTrue(PhotoDrawTool.BlurBrush.isRedact && PhotoDrawTool.PixelateRegion.isRedact)
        assertFalse(PhotoDrawTool.Pen.isRedact)
        assertTrue(PhotoDrawTool.BlurRegion.isRegion && !PhotoDrawTool.BlurBrush.isRegion)
        assertTrue(PhotoDrawTool.Rectangle.canFill && !PhotoDrawTool.Line.canFill)
        assertEquals(PhotoDrawTool.entries.size, PhotoDrawTool.entries.map { it.token }.toSet().size)
    }

    @Test
    fun switchingToolKeepsTheSelectionAndAdoptsTheToolsBrushSize() {
        val state = PhotoDrawState(selectedId = "a")
        val highlighter = state.withTool(PhotoDrawTool.Highlighter)
        assertEquals("a", highlighter.selectedId)
        assertEquals(PhotoDrawTool.Highlighter.defaultStrokeWidth(), highlighter.style.strokeWidth, 0f)
        // Pen and line share a width, so a width the user chose survives the switch.
        val custom = PhotoDrawState(style = style.copy(strokeWidth = 0.05f)).withTool(PhotoDrawTool.Line)
        assertEquals(0.05f, custom.style.strokeWidth, 0f)
        assertEquals(state, state.withTool(PhotoDrawTool.Pen))
    }

    @Test
    fun selectionDisappearsWithItsLayer() {
        val layer = pen(0.1f to 0.1f, 0.2f to 0.2f)
        assertEquals(layer, PhotoDrawState(selectedId = layer.id).selectedIn(listOf(layer)))
        assertNull(PhotoDrawState(selectedId = layer.id).selectedIn(emptyList()))
    }

    @Test
    fun freehandBuildsInkAndRedactBrushes() {
        val points = listOf(DrawPoint(0.1f, 0.1f), DrawPoint(0.2f, 0.2f))
        assertEquals(DrawBrush.Highlighter, (freehandLayer(PhotoDrawTool.Highlighter, points, style) as DrawLayer.Stroke).brush)
        val blur = freehandLayer(PhotoDrawTool.BlurBrush, points, style.copy(intensity = 0.8f)) as DrawLayer.Redact
        assertEquals(RedactMode.Blur, blur.mode)
        assertEquals(0.8f, blur.intensity, 0f)
        assertTrue(blur.region is RedactRegion.Brush)
        assertEquals(RedactMode.Mosaic, (freehandLayer(PhotoDrawTool.PixelateBrush, points, style) as DrawLayer.Redact).mode)
        assertNull(freehandLayer(PhotoDrawTool.Line, points, style))
        assertNull(freehandLayer(PhotoDrawTool.Pen, emptyList(), style))
    }

    @Test
    fun dragBuildsShapesAndRegionsAndIgnoresTaps() {
        val a = DrawPoint(0.1f, 0.1f)
        val b = DrawPoint(0.5f, 0.4f)
        assertEquals(DrawShapeKind.Arrow, (dragLayer(PhotoDrawTool.Arrow, a, b, style, w, h) as DrawLayer.Shape).kind)
        // Filled only applies to closed shapes.
        assertTrue((dragLayer(PhotoDrawTool.Oval, a, b, style.copy(filled = true), w, h) as DrawLayer.Shape).filled)
        assertFalse((dragLayer(PhotoDrawTool.Line, a, b, style.copy(filled = true), w, h) as DrawLayer.Shape).filled)
        assertTrue((dragLayer(PhotoDrawTool.BlurRegion, a, b, style, w, h) as DrawLayer.Redact).region is RedactRegion.Rect)
        val oval = dragLayer(PhotoDrawTool.PixelateRegion, a, b, style.copy(regionOval = true), w, h) as DrawLayer.Redact
        assertTrue(oval.region is RedactRegion.Oval)
        assertEquals(RedactMode.Mosaic, oval.mode)
        assertNull(dragLayer(PhotoDrawTool.Rectangle, a, DrawPoint(0.1f, 0.1005f), style, w, h))
        assertNull(dragLayer(PhotoDrawTool.Pen, a, b, style, w, h))
    }

    @Test
    fun appendedPointsAreThinnedAndBounded() {
        val first = listOf(DrawPoint(0.1f, 0.1f))
        assertEquals(first, appendDrawPoint(first, DrawPoint(0.1005f, 0.1f), w, h, minStep = 2f))
        assertEquals(2, appendDrawPoint(first, DrawPoint(0.2f, 0.1f), w, h, minStep = 2f).size)
        val full = List(DrawLayer.MaxPoints) { DrawPoint(0.5f, 0.5f) }
        assertEquals(full.size, appendDrawPoint(full, DrawPoint(0.9f, 0.9f), w, h, minStep = 0f).size)
    }

    @Test
    fun textStickerAndImageLayersAreCentredAndValidated() {
        val centre = DrawPoint(0.5f, 0.5f)
        assertNull(textLayer("  \n ", style, centre))
        val text = textLayer("Hello", style.copy(colorArgb = 0xFF00FF00.toInt()), centre)!!
        assertEquals(0xFF00FF00.toInt(), text.colorArgb)
        assertEquals(0.5f, text.centerX, 0f)
        assertEquals("x".repeat(DrawLayer.MaxTextLength), textLayer("x".repeat(DrawLayer.MaxTextLength + 40), style, centre)!!.text)
        assertEquals("🔥", stickerLayer("🔥", centre).emoji)
        // A wide picture fills half the width; a tall one is limited by half the height instead.
        val wide = imageLayer("content://x/1", 2000, 1000, centre, w, h)!!
        assertEquals(0.5f, wide.widthFraction, 1e-4f)
        val tall = imageLayer("content://x/2", 500, 2000, centre, w, h)!!
        assertEquals(0.5f * h / w * 0.25f, tall.widthFraction, 1e-4f)
        assertEquals(0.25f, tall.aspectRatio, 1e-4f)
        assertNull(imageLayer("content://x/3", 0, 10, centre, w, h))
        assertNull(imageLayer(" ", 10, 10, centre, w, h))
    }

    @Test
    fun restyleAndStyleOfRoundTrip() {
        val custom = style.copy(colorArgb = 0xFF112233.toInt(), strokeWidth = 0.04f, opacity = 0.5f, intensity = 0.9f, filled = true)
        val stroke = restyle(pen(0.1f to 0.1f), custom) as DrawLayer.Stroke
        assertEquals(0.04f, stroke.strokeWidth, 0f)
        assertEquals(0.5f, stroke.opacity, 0f)
        assertEquals(0xFF112233.toInt(), styleOf(stroke, style).colorArgb)
        val line = DrawLayer.Shape(kind = DrawShapeKind.Line, points = listOf(DrawPoint(0f, 0f), DrawPoint(1f, 1f)), colorArgb = 1)
        assertFalse((restyle(line, custom) as DrawLayer.Shape).filled)
        val brush = DrawLayer.Redact(mode = RedactMode.Blur, region = RedactRegion.Brush(listOf(DrawPoint(0.5f, 0.5f)), 0.05f))
        val restyled = restyle(brush, custom) as DrawLayer.Redact
        assertEquals(0.9f, restyled.intensity, 0f)
        assertEquals(0.04f, (restyled.region as RedactRegion.Brush).strokeWidth, 0f)
        assertEquals(0.04f, styleOf(restyled, style).strokeWidth, 0f)
        val sticker = stickerLayer("x", DrawPoint(0.5f, 0.5f))
        assertEquals(sticker, restyle(sticker, custom))
    }

    @Test
    fun strokeHitTestUsesDistanceToThePathNotItsBoundingBox() {
        // A diagonal stroke 10 px wide: its box covers the whole frame but only the line is hit.
        val diagonal = pen(0.0f to 0.0f, 1.0f to 1.0f, width = 0.02f)
        assertTrue(hit(diagonal, 500f, 250f))
        assertFalse(hit(diagonal, 900f, 100f))
        assertTrue(hit(diagonal, 505f, 250f, slop = 12f))
        assertFalse(hit(diagonal, 540f, 250f, slop = 5f))
    }

    @Test
    fun aDotIsHitAroundItsCentre() {
        val dot = pen(0.5f to 0.5f, width = 0.04f) // 20 px wide
        assertTrue(hit(dot, 505f, 250f))
        assertFalse(hit(dot, 530f, 250f))
    }

    @Test
    fun hitTestFollowsMoveScaleAndRotation() {
        val base = pen(0.4f to 0.5f, 0.6f to 0.5f, width = 0.02f) // horizontal line y=250, x 400..600
        assertTrue(hit(base, 500f, 250f))
        val moved = base.moved(0.1f, 0.2f) // +100 px, +100 px
        assertFalse(hit(moved, 500f, 250f))
        assertTrue(hit(moved, 600f, 350f))
        val scaled = base.scaledAndRotated(2f, 0f) // length 400, same centre
        assertTrue(hit(scaled, 690f, 250f))
        assertFalse(hit(base, 690f, 250f))
        val turned = base.scaledAndRotated(1f, 90f) // vertical through (500, 250)
        assertTrue(hit(turned, 500f, 320f))
        assertFalse(hit(turned, 570f, 250f))
    }

    @Test
    fun outlinedShapesAreHitOnTheirEdgeAndFilledOnesInside() {
        val rect = DrawLayer.Shape(kind = DrawShapeKind.Rectangle, points = listOf(DrawPoint(0.2f, 0.2f), DrawPoint(0.8f, 0.8f)), colorArgb = 1, strokeWidth = 0.01f)
        assertTrue(hit(rect, 200f, 250f))
        assertFalse(hit(rect, 500f, 250f))
        assertTrue(hit(rect.copy(filled = true), 500f, 250f))
        val oval = DrawLayer.Shape(kind = DrawShapeKind.Oval, points = listOf(DrawPoint(0.2f, 0.2f), DrawPoint(0.8f, 0.8f)), colorArgb = 1, strokeWidth = 0.01f)
        assertTrue(hit(oval, 800f, 250f))
        assertFalse(hit(oval, 500f, 250f))
        assertTrue(hit(oval.copy(filled = true), 500f, 250f))
        assertFalse(hit(oval.copy(filled = true), 210f, 110f)) // the box corner is outside the ellipse
    }

    @Test
    fun redactRegionsAreHitInside() {
        val rect = DrawLayer.Redact(mode = RedactMode.Blur, region = RedactRegion.Rect(DrawPoint(0.2f, 0.2f), DrawPoint(0.4f, 0.6f)))
        assertTrue(hit(rect, 300f, 200f))
        assertFalse(hit(rect, 500f, 200f))
        val oval = DrawLayer.Redact(mode = RedactMode.Mosaic, region = RedactRegion.Oval(DrawPoint(0.2f, 0.2f), DrawPoint(0.4f, 0.6f)))
        assertTrue(hit(oval, 300f, 200f))
        assertFalse(hit(oval, 205f, 105f))
    }

    @Test
    fun centredLayersAreHitInTheirRotatedBox() {
        val text = DrawLayer.Text(text = "WIDE TEXT", colorArgb = 1, sizeFraction = 0.1f, centerX = 0.5f, centerY = 0.5f)
        // 9 characters at 50 px: about 135 px each way from the centre horizontally, 30 px vertically.
        assertTrue(hit(text, 600f, 250f))
        assertFalse(hit(text, 700f, 250f))
        assertFalse(hit(text, 500f, 330f))
        val turned = text.copy(rotationDegrees = 90f)
        assertTrue(hit(turned, 500f, 340f))
        assertFalse(hit(turned, 600f, 250f))
        val image = DrawLayer.Image(uri = "content://x", centerX = 0.5f, centerY = 0.5f, widthFraction = 0.2f, aspectRatio = 2f)
        val box = layerBox(image, w, h)
        assertEquals(100f, box.halfWidth, 1e-3f)
        assertEquals(50f, box.halfHeight, 1e-3f)
        assertTrue(hit(image, 590f, 290f))
        assertFalse(hit(image, 590f, 320f))
    }

    @Test
    fun topmostLayerWinsTheTap() {
        val under = DrawLayer.Shape(kind = DrawShapeKind.Rectangle, points = listOf(DrawPoint(0.1f, 0.1f), DrawPoint(0.9f, 0.9f)), colorArgb = 1, filled = true)
        val over = DrawLayer.Shape(kind = DrawShapeKind.Rectangle, points = listOf(DrawPoint(0.4f, 0.4f), DrawPoint(0.6f, 0.6f)), colorArgb = 1, filled = true)
        assertEquals(over, topLayerAt(listOf(under, over), Offset(500f, 250f), w, h, 0f))
        assertEquals(under, topLayerAt(listOf(under, over), Offset(150f, 100f), w, h, 0f))
        assertNull(topLayerAt(listOf(under, over), Offset(990f, 495f), w, h, 0f))
    }

    @Test
    fun eraserSwipeTouchesEveryLayerItCrossesEvenWhenSamplesAreFarApart() {
        val thin = pen(0.5f to 0.0f, 0.5f to 1.0f, width = 0.004f) // vertical line at x=500
        val other = pen(0.1f to 0.1f, 0.2f to 0.1f)
        // Two samples 800 px apart: without densifying, neither would land near the line.
        val path = listOf(DrawPoint(0.1f, 0.5f), DrawPoint(0.9f, 0.5f))
        val touched = layersTouchedByPath(listOf(thin, other), path, w, h, radius = 8f)
        assertEquals(setOf(thin.id), touched)
        assertTrue(layersTouchedByPath(emptyList(), path, w, h, 8f).isEmpty())
        assertTrue(layersTouchedByPath(listOf(thin), emptyList(), w, h, 8f).isEmpty())
    }

    @Test
    fun movingShiftsInkByTranslationAndCentredLayersByTheirCentre() {
        val stroke = pen(0.1f to 0.1f).moved(0.05f, -0.02f) as DrawLayer.Stroke
        assertEquals(0.05f, stroke.transform.translationX, 1e-6f)
        assertEquals(-0.02f, stroke.transform.translationY, 1e-6f)
        val sticker = stickerLayer("x", DrawPoint(0.5f, 0.5f)).moved(0.1f, 0.1f) as DrawLayer.Sticker
        assertEquals(0.6f, sticker.centerX, 1e-6f)
        // Layers can be dragged a little off the frame but not unboundedly (the model rejects far-away centres).
        val far = stickerLayer("x", DrawPoint(0.5f, 0.5f)).moved(50f, -50f) as DrawLayer.Sticker
        assertEquals(2f, far.centerX, 0f)
        assertEquals(-1f, far.centerY, 0f)
    }

    @Test
    fun scalingAndRotatingClampToTheModelLimits() {
        val stroke = pen(0.1f to 0.1f).scaledAndRotated(1000f, 30f) as DrawLayer.Stroke
        assertEquals(20f, stroke.transform.scaleX, 0f)
        assertEquals(30f, stroke.transform.rotationDegrees, 0f)
        assertEquals(0.05f, (pen(0.1f to 0.1f).scaledAndRotated(0.0001f, 0f) as DrawLayer.Stroke).transform.scaleY, 0f)
        val text = DrawLayer.Text(text = "a", colorArgb = 1, sizeFraction = 0.5f, centerX = 0.5f, centerY = 0.5f)
        assertEquals(1f, (text.scaledAndRotated(10f, 0f) as DrawLayer.Text).sizeFraction, 0f)
        val image = DrawLayer.Image(uri = "content://x", centerX = 0.5f, centerY = 0.5f, widthFraction = 0.3f, aspectRatio = 1f)
        assertEquals(0.6f, (image.scaledAndRotated(2f, 15f) as DrawLayer.Image).widthFraction, 1e-6f)
        assertEquals(15f, (image.scaledAndRotated(2f, 15f) as DrawLayer.Image).rotationDegrees, 0f)
    }

    @Test
    fun handleDragScalesByDistanceRatioAndTurnsByAngle() {
        val image = DrawLayer.Image(uri = "content://x", centerX = 0.5f, centerY = 0.5f, widthFraction = 0.2f, aspectRatio = 1f)
        val center = Offset(500f, 250f)
        // From 100 px right of the centre to 200 px below it: twice as far, a quarter turn clockwise (y points down).
        val dragged = image.dragHandle(center, Offset(600f, 250f), Offset(500f, 450f)) as DrawLayer.Image
        assertEquals(0.4f, dragged.widthFraction, 1e-5f)
        assertEquals(90f, dragged.rotationDegrees, 1e-3f)
        // Crossing the +-180 seam takes the short way round.
        val seam = image.dragHandle(center, Offset(400f, 240f), Offset(400f, 260f)) as DrawLayer.Image
        assertTrue(kotlin.math.abs(seam.rotationDegrees) < 30f)
        // A handle that starts on the centre cannot define a scale.
        assertEquals(image, image.dragHandle(center, center, Offset(700f, 250f)))
    }

    @Test
    fun replacingKeepsOrderAndOtherLayers() {
        val a = pen(0.1f to 0.1f)
        val b = pen(0.2f to 0.2f)
        val moved = a.moved(0.1f, 0f)
        assertEquals(listOf(moved, b), listOf(a, b).replacing(moved))
        assertTrue(canAddLayer(listOf(a)))
        assertFalse(canAddLayer(List(DrawLayer.MaxLayers) { pen(0.1f to 0.1f) }))
    }

    @Test
    fun boxCornersTurnWithTheLayer() {
        val box = DrawBox(Offset(100f, 100f), 20f, 10f, 90f)
        val corners = box.corners()
        // Top-left (-20,-10) turned a quarter clockwise becomes (+10,-20).
        assertEquals(110f, corners[0].x, 1e-3f)
        assertEquals(80f, corners[0].y, 1e-3f)
        assertEquals(4, corners.size)
        assertNotNull(corners.firstOrNull { kotlin.math.abs(it.x - 90f) < 1e-3f })
    }

    @Test
    fun frameMapsThroughRotationAndBack() {
        // Source 400 x 200 turned a quarter clockwise: the output is 200 x 400 and x' = H - y, y' = x.
        val frame = PhotoDrawFrame(400f, 200f, 200f, 400f, floatArrayOf(0f, -1f, 200f, 1f, 0f, 0f, 0f, 0f, 1f))
        val source = Offset(100f, 50f)
        val fraction = frame.toFraction(source)
        assertEquals(150f / 200f, fraction.x, 1e-5f)
        assertEquals(100f / 400f, fraction.y, 1e-5f)
        val back = frame.toSource(fraction)!!
        assertEquals(100f, back.x, 1e-3f)
        assertEquals(50f, back.y, 1e-3f)
        // The top-left of what is shown is the bottom-left of the source.
        val corner = frame.toSource(Offset(0f, 0f))!!
        assertEquals(0f, corner.x, 1e-3f)
        assertEquals(200f, corner.y, 1e-3f)
    }

    @Test
    fun frameHandlesCropScaleAndRejectsASingularMatrix() {
        // Crop to the right half and draw at half size: output = (source - (200, 0)) / 2.
        val frame = PhotoDrawFrame(400f, 200f, 100f, 100f, floatArrayOf(0.5f, 0f, -100f, 0f, 0.5f, 0f, 0f, 0f, 1f))
        val inside = frame.toSource(Offset(0.5f, 0.5f))!!
        assertEquals(300f, inside.x, 1e-3f)
        assertEquals(100f, inside.y, 1e-3f)
        val flat = PhotoDrawFrame(400f, 200f, 100f, 100f, floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f))
        assertNull(flat.toSource(Offset(0.5f, 0.5f)))
    }

    @Test
    fun drawPointsAreClampedToTheFrame() {
        val point = drawPointOf(Offset(-50f, 900f), w, h)
        assertEquals(0f, point.x, 0f)
        assertEquals(1f, point.y, 0f)
    }

    @Test
    fun aPickedEmojiMovesToTheFrontOfTheRecentsWithoutRepeating() {
        assertEquals(listOf("🦊", "😀", "🔥"), recentEmojiAfterPick(listOf("😀", "🦊", "🔥"), "🦊"))
        val full = List(MaxRecentEmoji) { "e$it" }
        val after = recentEmojiAfterPick(full, "🦊")
        assertEquals(MaxRecentEmoji, after.size)
        assertEquals("🦊", after.first())
        assertEquals("e${MaxRecentEmoji - 2}", after.last())
    }

    @Test
    fun theShortlistPutsRecentsBeforeTheDefaultsAndShowsEachOnce() {
        assertEquals(PhotoDrawEmoji, emojiShortlist(emptyList()))
        val list = emojiShortlist(listOf("🦊", "🔥"))
        assertEquals(listOf("🦊", "🔥"), list.take(2))
        assertEquals(PhotoDrawEmoji.size + 1, list.size)
        assertEquals(1, list.count { it == "🔥" })
    }

    @Test
    fun newStickersCascadeInsteadOfStackingOnTheSameSpot() {
        val centre = DrawPoint(0.5f, 0.5f)
        val layers = mutableListOf<DrawLayer>()
        val placed = mutableListOf<DrawPoint>()
        repeat(6) {
            val at = cascadedCenter(centre, layers)
            assertTrue(at.x in 0.1f..0.9f && at.y in 0.1f..0.9f)
            assertTrue("sticker $it reuses a spot", placed.none { p -> p == at })
            placed += at
            layers += stickerLayer("x", at)
        }
        assertEquals(centre, placed.first())
        assertEquals(0.55f, placed[1].x, 1e-4f)
        assertEquals(0.55f, placed[1].y, 1e-4f)
        // Far past the first lap it still stays inside the image.
        repeat(40) { layers += stickerLayer("x", cascadedCenter(centre, layers)) }
        assertTrue(layers.mapNotNull { it.placedCenter() }.all { it.x in 0.1f..0.9f && it.y in 0.1f..0.9f })
    }

    @Test
    fun cascadeIgnoresLayersThatHaveNoCentre() {
        val centre = DrawPoint(0.5f, 0.5f)
        assertEquals(centre, cascadedCenter(centre, emptyList()))
        assertEquals(centre, cascadedCenter(centre, listOf(stickerLayer("x", DrawPoint(0.2f, 0.2f)))))
    }

    @Test
    fun svgFilesAreNotOfferedToThePhotoEditor() {
        assertFalse(canOpenInPhotoEditor("logo.SVG"))
        assertFalse(canOpenInPhotoEditor("logo.svgz"))
        assertTrue(canOpenInPhotoEditor("photo.jpg"))
        assertTrue(canOpenInPhotoEditor(null))
        assertTrue(canOpenInPhotoEditor("svg"))
        // Some apps share a vector file without a usable name; its type is enough to tell.
        assertFalse(canOpenInPhotoEditor(null, "image/svg+xml"))
        assertFalse(canOpenInPhotoEditor("logo", "IMAGE/SVG+XML"))
        assertFalse(canOpenInPhotoEditor("logo.svg", null))
        assertTrue(canOpenInPhotoEditor(null, "image/jpeg"))
    }
}
