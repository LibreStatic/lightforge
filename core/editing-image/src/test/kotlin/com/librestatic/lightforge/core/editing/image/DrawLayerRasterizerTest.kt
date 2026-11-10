package com.librestatic.lightforge.core.editing.image

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.librestatic.lightforge.core.model.DrawBrush
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.model.DrawPoint
import com.librestatic.lightforge.core.model.DrawShapeKind
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.RedactMode
import com.librestatic.lightforge.core.model.RedactRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DrawLayerRasterizerTest {
    private fun mapped(geometry: DrawGeometry, x: Float, y: Float): Pair<Float, Float> {
        val p = floatArrayOf(x * geometry.sourceWidth, y * geometry.sourceHeight)
        geometry.sourceToOutput.mapPoints(p)
        return p[0] to p[1]
    }

    @Test
    fun geometryFollowsCropAndRotation() {
        val crop = DrawGeometry.forOperations(1000, 500, listOf(EditOperation.Crop(500, 0, 1000, 1000)))
        assertEquals(500, crop.outputWidth)
        assertEquals(500, crop.outputHeight)
        // The source centre (500, 250) sits at the crop's left edge.
        val centre = mapped(crop, 0.5f, 0.5f)
        assertEquals(0f, centre.first, 0.01f)
        assertEquals(250f, centre.second, 0.01f)

        val rotated = DrawGeometry.forOperations(1000, 500, listOf(EditOperation.Rotate(90)))
        assertEquals(500, rotated.outputWidth)
        assertEquals(1000, rotated.outputHeight)
        // Top-left of the source moves to the top-right after a clockwise quarter turn.
        val corner = mapped(rotated, 0f, 0f)
        assertEquals(500f, corner.first, 0.01f)
        assertEquals(0f, corner.second, 0.01f)
    }

    @Test
    fun geometryMatchesFlipAndScalesWithResolution() {
        val ops = listOf(EditOperation.Flip(true))
        val full = DrawGeometry.forOperations(2000, 1000, ops)
        val small = DrawGeometry.forOperations(200, 100, ops)
        val a = mapped(full, 0.25f, 0.75f)
        val b = mapped(small, 0.25f, 0.75f)
        assertEquals(a.first / 10f, b.first, 0.01f)
        assertEquals(a.second / 10f, b.second, 0.01f)
        assertEquals(1500f, a.first, 0.01f)
    }

    @Test
    fun orientedSourceAnchorsLayersToTheUprightFrame() {
        // A 400x200 raw frame that EXIF says to rotate is 200x400 upright; layers use that frame.
        val geometry = DrawGeometry.forOrientedSource(400, 200, listOf(EditOperation.Rotate(90)), emptyList())
        assertEquals(200, geometry.sourceWidth)
        assertEquals(400, geometry.sourceHeight)
        assertEquals(200, geometry.outputWidth)
    }

    @Test
    fun strokeDrawsInOutputPixelsAfterRotation() {
        val geometry = DrawGeometry.forOperations(100, 50, listOf(EditOperation.Rotate(90)))
        val bitmap = Bitmap.createBitmap(geometry.outputWidth, geometry.outputHeight, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        val stroke = DrawLayer.Stroke(
            brush = DrawBrush.Pen,
            points = listOf(DrawPoint(0.1f, 0.5f), DrawPoint(0.9f, 0.5f)),
            colorArgb = Color.RED, strokeWidth = 0.1f,
        )
        DrawLayerRasterizer.draw(bitmap, listOf(stroke), geometry)
        // The horizontal source midline is vertical in the 50x100 rotated frame, at x = 25.
        assertEquals(Color.RED, bitmap.getPixel(25, 50))
        assertEquals(Color.WHITE, bitmap.getPixel(5, 50))
    }

    @Test
    fun tileRenderEqualsFullRenderOverTheSameRect() {
        val geometry = DrawGeometry.forOperations(200, 200, emptyList())
        val layers = listOf<DrawLayer>(
            DrawLayer.Shape(kind = DrawShapeKind.Oval, points = listOf(DrawPoint(0.2f, 0.2f), DrawPoint(0.8f, 0.8f)), colorArgb = Color.BLUE, filled = true),
        )
        val full = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
        DrawLayerRasterizer.draw(full, layers, geometry)
        val window = Rect(100, 50, 200, 150)
        val tile = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
        DrawLayerRasterizer.draw(tile, layers, geometry, window)
        for (y in 0 until 100 step 7) for (x in 0 until 100 step 7) {
            val expected = full.getPixel(window.left + x, window.top + y)
            val actual = tile.getPixel(x, y)
            // Anti-aliased edge pixels may differ by a rounding step when the path is offset.
            assertTrue("($x,$y) $expected vs $actual", channelsClose(expected, actual))
        }
    }

    private fun channelsClose(a: Int, b: Int, tolerance: Int = 24) =
        kotlin.math.abs(Color.red(a) - Color.red(b)) <= tolerance &&
            kotlin.math.abs(Color.green(a) - Color.green(b)) <= tolerance &&
            kotlin.math.abs(Color.blue(a) - Color.blue(b)) <= tolerance

    @Test
    fun layersIntersectingSkipsLayersOutsideTheTile() {
        val geometry = DrawGeometry.forOperations(1000, 1000, emptyList())
        val topLeft = DrawLayer.Sticker(emoji = "x", centerX = 0.05f, centerY = 0.05f, sizeFraction = 0.02f)
        val bottomRight = DrawLayer.Sticker(emoji = "y", centerX = 0.95f, centerY = 0.95f, sizeFraction = 0.02f)
        val hit = DrawLayerRasterizer.layersIntersecting(listOf(topLeft, bottomRight), geometry, Rect(900, 900, 1000, 1000))
        assertEquals(listOf(bottomRight), hit)
    }

    @Test
    fun mosaicAveragesCellsAndKeepsOutsidePixels() {
        val geometry = DrawGeometry.forOperations(100, 100, emptyList())
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        for (y in 0 until 100) for (x in 0 until 100) bitmap.setPixel(x, y, if ((x + y) % 2 == 0) Color.BLACK else Color.WHITE)
        val redact = DrawLayer.Redact(
            mode = RedactMode.Mosaic, intensity = 0.5f,
            region = RedactRegion.Rect(DrawPoint(0.25f, 0.25f), DrawPoint(0.75f, 0.75f)),
        )
        DrawLayerRasterizer.draw(bitmap, listOf(redact), geometry)
        val inside = bitmap.getPixel(50, 50)
        assertNotEquals(Color.BLACK, inside)
        assertNotEquals(Color.WHITE, inside)
        // Outside the region the checkerboard is untouched.
        assertEquals(Color.BLACK, bitmap.getPixel(10, 10))
        assertEquals(Color.WHITE, bitmap.getPixel(11, 10))
    }

    @Test
    fun tiledMosaicMatchesFullFrameWhenTheWindowHasTheMargin() {
        val geometry = DrawGeometry.forOperations(120, 120, emptyList())
        fun source() = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).also {
            for (y in 0 until 120) for (x in 0 until 120) it.setPixel(x, y, Color.rgb(x * 2, y * 2, (x * y) % 256))
        }
        val redact = DrawLayer.Redact(
            mode = RedactMode.Mosaic, intensity = 0.4f,
            region = RedactRegion.Rect(DrawPoint(0.1f, 0.1f), DrawPoint(0.9f, 0.9f)),
        )
        val full = source().also { DrawLayerRasterizer.draw(it, listOf(redact), geometry) }
        val margin = DrawLayerRasterizer.requiredMargin(listOf(redact), geometry)
        assertTrue(margin > 0)
        val tile = Rect(40, 40, 80, 80)
        val window = Rect(tile.left - margin, tile.top - margin, tile.right + margin, tile.bottom + margin)
        val windowBitmap = Bitmap.createBitmap(source(), window.left, window.top, window.width(), window.height())
            .copy(Bitmap.Config.ARGB_8888, true)
        DrawLayerRasterizer.draw(windowBitmap, listOf(redact), geometry, window)
        for (y in tile.top until tile.bottom) for (x in tile.left until tile.right) {
            assertEquals("($x,$y)", full.getPixel(x, y), windowBitmap.getPixel(x - window.left, y - window.top))
        }
    }

    @Test
    fun blurSmoothsEdgesWithinTheMask() {
        val geometry = DrawGeometry.forOperations(100, 100, emptyList())
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        for (y in 0 until 100) for (x in 0 until 100) bitmap.setPixel(x, y, if (x < 50) Color.BLACK else Color.WHITE)
        val redact = DrawLayer.Redact(
            mode = RedactMode.Blur, intensity = 1f,
            region = RedactRegion.Rect(DrawPoint(0.2f, 0.2f), DrawPoint(0.8f, 0.8f)),
        )
        DrawLayerRasterizer.draw(bitmap, listOf(redact), geometry)
        val edge = Color.red(bitmap.getPixel(50, 50))
        assertTrue("edge should be mid grey, was $edge", edge in 60..200)
        assertEquals(Color.BLACK, bitmap.getPixel(5, 50))
    }

    @Test
    fun pixelFiltersAreStableOnFlatAreas() {
        val flat = IntArray(64) { Color.rgb(10, 20, 30) }
        PixelFilters.boxBlur(flat, 8, 8, 2)
        assertTrue(flat.all { it == Color.rgb(10, 20, 30) })
        PixelFilters.mosaic(flat, 8, 8, 3, originX = 5, originY = 1)
        assertTrue(flat.all { it == Color.rgb(10, 20, 30) })
    }

    @Test
    fun imageLoaderIsAskedForTheOutputSizedBitmap() {
        val geometry = DrawGeometry.forOperations(1000, 500, emptyList())
        var asked: Pair<Int, Int>? = null
        val bitmap = Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
        val image = DrawLayer.Image(uri = "content://x", centerX = 0.5f, centerY = 0.5f, widthFraction = 0.4f, aspectRatio = 2f)
        DrawLayerRasterizer.draw(bitmap, listOf(image), geometry, imageLoader = { _, w, h ->
            asked = w to h
            Bitmap.createBitmap(4, 2, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.GREEN) }
        })
        assertEquals(400 to 200, asked)
        assertEquals(Color.GREEN, bitmap.getPixel(500, 250))
        assertEquals(Color.WHITE, bitmap.getPixel(100, 250))
    }

    @Test
    fun sampleSizeNeverUndershootsTheRequestedSize() {
        assertEquals(1, ContentResolverDrawBitmapLoader.sampleSize(1000, 1000, 600, 600))
        assertEquals(4, ContentResolverDrawBitmapLoader.sampleSize(4000, 3000, 900, 700))
    }
}
