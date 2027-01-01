package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoEditorLayoutRulesTest {
    private val sizes = PhotoChromeSizes(topRow = 64f, zoomRow = 56f, tools = 72f, optionsReserve = 300f, options = 280f)
    private val phone = Size(412f, 890f)
    private val phoneSafe = Rect(0f, 24f, 412f, 866f)

    private fun phone(aspect: Float?, sizes: PhotoChromeSizes = this.sizes, keepClear: Boolean = false) =
        photoPlacement(phone, phoneSafe, aspect, PhotoToolsShape.Strip, sizes, keepClear)

    @Test
    fun shapeFollowsTheWindowOnly() {
        assertEquals(PhotoToolsShape.Strip, photoToolsShape(412f, 890f))
        assertEquals(PhotoToolsShape.Strip, photoToolsShape(800f, 1280f))
        assertEquals("near-square inner screen", PhotoToolsShape.Rail, photoToolsShape(800f, 880f))
        assertEquals("landscape phone", PhotoToolsShape.Rail, photoToolsShape(890f, 412f))
        assertEquals("landscape tablet", PhotoToolsShape.Rail, photoToolsShape(1280f, 800f))
    }

    @Test
    fun controlsThatFitAreFixedAndDoNotCoverThePhoto() {
        val placement = phone(4f / 3f)
        assertTrue(placement.fixed)
        // The whole fitted photo is between the top row and the options.
        assertTrue(placement.viewport.top >= 88f)
        assertTrue(placement.viewport.bottom <= 890f - 24f - 72f - 280f)
        assertTrue(placement.viewport.height >= 412f / (4f / 3f))
    }

    @Test
    fun controlsThatDoNotFitFloatWithoutShrinkingThePhoto() {
        val placement = phone(3f / 4f)
        assertFalse(placement.fixed)
        assertEquals(88f, placement.viewport.top, 0.01f)
        assertEquals(412f / 0.75f, placement.viewport.height, 0.01f)
    }

    @Test
    fun theDecisionUsesTheOptionsOnScreenAndThePhotoStaysStill() {
        val tall = phone(3f / 4f)
        val short = phone(3f / 4f, sizes.copy(options = 100f))
        assertFalse(tall.fixed)
        assertTrue(short.fixed)
        assertEquals(tall.viewport, short.viewport)
    }

    @Test
    fun aPhotoOfTheScreensShapeUsesAllOfIt() {
        val placement = phone(412f / 890f)
        assertFalse(placement.fixed)
        assertEquals(Rect(0f, 0f, 412f, 890f), placement.viewport)
    }

    @Test
    fun railIsFixedBesideATallPhotoAndFloatsOverAWideOne() {
        val window = Size(1280f, 800f)
        val safe = Rect(0f, 24f, 1280f, 776f)
        val tall = photoPlacement(window, safe, 3f / 4f, PhotoToolsShape.Rail, sizes)
        assertTrue(tall.fixed)
        assertTrue(tall.viewport.right <= 1280f - 72f - 280f)
        assertFalse(photoPlacement(window, safe, 16f / 9f, PhotoToolsShape.Rail, sizes).fixed)
        val mirrored = photoPlacement(window, safe, 3f / 4f, PhotoToolsShape.Rail, sizes, endIsLeft = true)
        assertEquals(1280f - tall.viewport.right, mirrored.viewport.left, 0.01f)
    }

    @Test
    fun cropKeepsThePhotoClearOfEveryControl() {
        val placement = phone(9f / 16f, keepClear = true)
        assertTrue(placement.fixed)
        assertEquals(Rect(0f, 88f, 412f, 890f - 24f - 72f - 300f), placement.viewport)
    }

    @Test
    fun cropBesideARailUsesTheRoomAboveTheOptionsWhenThePhotoGetsLarger() {
        val window = Size(800f, 880f)
        val safe = Rect(16f, 24f, 784f, 850f)
        fun crop(aspect: Float) = photoPlacement(
            window, safe, aspect, PhotoToolsShape.Rail, sizes.copy(railOptionsHeight = 250f), keepClear = true,
        ).viewport
        assertEquals(Rect(16f, 88f, 712f, 600f), crop(4f / 3f))
        assertEquals(Rect(16f, 88f, 412f, 850f), crop(9f / 16f))
    }

    @Test
    fun hiddenToolsGiveTheirRoomBack() {
        val hidden = phone(4f / 3f, sizes.copy(tools = 0f, optionsReserve = 0f, options = 0f))
        assertEquals(890f, hidden.viewport.bottom, 0.01f)
    }

    @Test
    fun foldingGoesFromOptionsToToolsToHidden() {
        assertEquals(PhotoToolsVisibility.ToolsOnly, PhotoToolsVisibility.Open.folded())
        assertEquals(PhotoToolsVisibility.Hidden, PhotoToolsVisibility.ToolsOnly.folded())
        assertEquals(PhotoToolsVisibility.Hidden, PhotoToolsVisibility.Hidden.folded())
    }

    @Test
    fun aControlTurnsSeeThroughWhileAPointerIsUnderItAndUntilItLifts() {
        val bounds = mapOf("options" to Rect(0f, 500f, 400f, 700f), "tools" to Rect(0f, 720f, 400f, 800f))
        assertEquals(emptySet<String>(), controlsUnderPointers(emptySet(), bounds, listOf(Offset(100f, 300f)), 10f))
        val under = controlsUnderPointers(emptySet(), bounds, listOf(Offset(100f, 495f)), 10f)
        assertEquals(setOf("options"), under)
        assertEquals(under, controlsUnderPointers(under, bounds, listOf(Offset(100f, 100f)), 10f))
        assertEquals(emptySet<String>(), controlsUnderPointers(under, bounds, emptyList(), 10f))
    }
}
