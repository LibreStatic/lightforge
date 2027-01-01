package com.librestatic.lightforge.core.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GridScreenTest {
    private val outside = GridScreen.of(1080, 2520, 2.75f)
    private val inside = GridScreen.of(2232, 2484, 2.75f)

    @Test
    fun rotatingKeepsTheScreen() {
        assertEquals(outside, GridScreen.of(2520, 1080, 2.75f))
        assertFalse(outside.matches(inside))
    }

    @Test
    fun changingDisplaySizeOrResolutionKeepsTheScreen() {
        assertTrue(outside.matches(GridScreen.of(1080, 2520, 3.6f)))
        assertTrue(GridScreen.of(1440, 3120, 3.5f).matches(GridScreen.of(1080, 2340, 2.625f)))
    }

    @Test
    fun bothSidesOfAFoldableWithTheSameShapeAreDifferentScreens() {
        // A 1:1.41 screen that opens into another 1:1.41 screen.
        assertFalse(GridScreen.of(1200, 1697, 2.6f).matches(GridScreen.of(1697, 2400, 2.6f)))
    }

    @Test
    fun theCountChosenBeforeGoesToTheFirstScreenAndTheOtherStartsAutomatic() {
        val updated = ThumbnailSettings(gridColumns = 5)
        assertEquals(5, updated.columnsOn(outside))
        val first = updated.withScreen(outside)
        assertEquals(5, first.columnsOn(outside))
        // Already before the inside is stored, so its first frame is right.
        assertEquals(AutoGridColumns, first.columnsOn(inside))
        assertEquals(AutoGridColumns, first.withScreen(inside).columnsOn(inside))
    }

    @Test
    fun eachScreenKeepsItsChoice() {
        val settings = ThumbnailSettings().withScreen(outside).withScreen(inside).withColumnsOn(outside, 3).withColumnsOn(inside, 8)
        assertEquals(3, settings.columnsOn(outside))
        assertEquals(8, settings.columnsOn(inside))
        assertEquals(AutoGridColumns, settings.withColumnsOn(inside, AutoGridColumns).columnsOn(inside))
        assertEquals(settings, settings.withScreen(outside))
    }

    @Test
    fun turningItOffOrOnDoesNotChangeTheScreenInUse() {
        val settings = ThumbnailSettings().withColumnsOn(outside, 3).withColumnsOn(inside, 8)
        val shared = settings.withColumnsPerScreen(false, outside)
        assertEquals(3, shared.columnsOn(outside))
        assertEquals(3, shared.columnsOn(inside))
        val again = shared.withColumnsOn(outside, 4).withColumnsPerScreen(true, outside)
        assertEquals(4, again.columnsOn(outside))
        assertEquals(8, again.columnsOn(inside))
    }

    @Test
    fun storedScreensRoundTripAndDamagedOnesAreDropped() {
        val screens = listOf(GridScreenColumns(outside, 3), GridScreenColumns(inside))
        assertEquals(screens, GridScreensCodec.decode(GridScreensCodec.encode(screens)))
        assertEquals(emptyList<GridScreenColumns>(), GridScreensCodec.decode(null))
        assertEquals(emptyList<GridScreenColumns>(), GridScreensCodec.decode("1,2;x,y,z,3;0,0,0,4"))
        assertEquals(AutoGridColumns, GridScreensCodec.decode("1080,2520,392,99").single().columns)
    }
}
