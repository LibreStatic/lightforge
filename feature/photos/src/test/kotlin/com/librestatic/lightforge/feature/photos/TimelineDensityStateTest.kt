package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.preferences.MaxGridColumns
import com.librestatic.lightforge.core.preferences.MinGridColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineDensityStateTest {
    @Test
    fun pinchLevelsCenterOnTheSharedGridDefault() {
        assertEquals(listOf(2, 3, 4, 5, 7), adaptiveDensityColumns(393).toList())
        listOf(360, 577, 673, 756, 1000, 1184, 1824).forEach { width ->
            val levels = adaptiveDensityColumns(width).toList()
            val default = com.librestatic.lightforge.core.designsystem.mediaGridLayout(
                androidx.compose.ui.unit.Dp(width.toFloat()),
            ).columns
            assertEquals("width $width", minOf(default, MaxGridColumns - 3), levels[1])
            assertEquals("width $width", levels.sorted().distinct(), levels)
            assertTrue("width $width", levels.first() >= 2)
        }
    }

    @Test
    fun everyPinchLevelStaysWithinSharedBounds() {
        for (width in 320..2560 step 8) {
            val levels = adaptiveDensityColumns(width).toList()
            assertTrue("width $width: $levels", levels.all { it in MinGridColumns..MaxGridColumns })
            assertEquals("width $width", levels.sorted().distinct(), levels)
        }
    }

    @Test
    fun compactScaleReachesTwoColumnsLikeGooglePhotos() {
        val state = TimelineDensityState(0, 0, 0)
        assertEquals(2, state.columns(widthDp = 360))
    }

    @Test
    fun seedFromPreferredColumnsSnapsOnceToClosestOption() {
        val state = TimelineDensityState(0, 0, 0)
        // Persisted gridColumns=4 snaps exactly to the 4-column option.
        state.seedFromPreferredColumns(columns = 4, widthDp = 360)
        assertEquals(4, state.columns(360))

        // A second seed is ignored: later preference updates never override
        // user pinch/button changes made during the session.
        state.seedFromPreferredColumns(columns = 2, widthDp = 360)
        assertEquals(4, state.columns(360))
    }

    @Test
    fun explicitColumnsOutsideThePinchLevelsAreShownExactly() {
        val state = TimelineDensityState(0, 0, 0)
        state.seedFromPreferredColumns(columns = 8, widthDp = 360)
        assertEquals(8, state.columns(360))
        // The first pinch hands over to the nearest pinch level.
        assertTrue(state.changeDensity(delta = -1, anchorIndex = 0))
        assertEquals(5, state.columns(360))
    }

    @Test
    fun automaticColumnsFollowWidthUntilTheUserAdjusts() {
        val state = TimelineDensityState(0, 0, 0)
        state.seedFromPreferredColumns(columns = null, widthDp = 411)
        assertEquals(3, state.columns(411))
        // Unfolded inner display next to the rail (~730 dp) gets ~140 dp tiles.
        state.seedFromPreferredColumns(columns = null, widthDp = 730)
        assertEquals(5, state.columns(730))
        state.seedFromPreferredColumns(columns = null, widthDp = 1000)
        assertEquals(6, state.columns(1000))
        assertFalse(state.userAdjusted)
        assertTrue(state.changeDensity(delta = 1, anchorIndex = 0))
        assertTrue(state.userAdjusted)
        state.seedFromPreferredColumns(columns = null, widthDp = 1000)
        assertEquals(8, state.columns(1000))
    }

    @Test
    fun anotherScreenStartsFromItsOwnColumns() {
        val state = TimelineDensityState(0, 0, 0)
        state.seedFromPreferredColumns(columns = 3, widthDp = 393, screen = "outside")
        assertTrue(state.changeDensity(delta = 1, anchorIndex = 0))
        assertEquals(4, state.columns(393))
        // Unfolding must neither carry the pinch over nor count as one, or it would be stored for the inside.
        state.seedFromPreferredColumns(columns = null, widthDp = 811, screen = "inside")
        assertFalse(state.userAdjusted)
        assertEquals(adaptiveDensityColumns(811)[1], state.columns(811))
        state.seedFromPreferredColumns(columns = 4, widthDp = 393, screen = "outside")
        assertEquals(4, state.columns(393))
    }

    @Test
    fun aPinchedCountSurvivesRotation() {
        val state = TimelineDensityState(0, 0, 0)
        state.seedFromPreferredColumns(columns = null, widthDp = 393, screen = "outside")
        assertTrue(state.changeDensity(delta = 1, anchorIndex = 0))
        state.seedFromPreferredColumns(columns = 4, widthDp = 852, screen = "outside")
        assertEquals(4, state.columns(852))
        // The next pinch goes on from the nearest level of the new width.
        assertTrue(state.changeDensity(delta = 1, anchorIndex = 0))
        assertTrue(state.columns(852) > 4)
    }

    @Test
    fun changeDensityCanReachTwoColumnFloorAndStopThere() {
        val state = TimelineDensityState(0, 0, 0)
        assertFalse(state.changeDensity(delta = -1, anchorIndex = 0))
        assertEquals(2, state.columns(360))
        repeat(4) { assertTrue(state.changeDensity(delta = 1, anchorIndex = 0)) }
        assertFalse(state.changeDensity(delta = 1, anchorIndex = 99))
        assertEquals(7, state.columns(360))
    }

    @Test
    fun densityChangeCapturesAnchorAndClampsAtLimits() {
        val state = TimelineDensityState(0, 0, 0)
        assertTrue(state.changeDensity(1, anchorIndex = 42, anchorOffset = 17))
        assertEquals(42, state.anchorIndex)
        assertEquals(17, state.anchorOffset)
        repeat(3) { assertTrue(state.changeDensity(1, 42)) }
        assertFalse(state.changeDensity(1, 99))
        assertEquals(4, state.densityIndex)
    }

    @Test
    fun cycleDensityWrapsAfterLargestGridAndPreservesAnchor() {
        val state = TimelineDensityState(4, 0, 0)
        assertTrue(state.cycleDensity(anchorIndex = 24, anchorOffset = 9))
        assertEquals(0, state.densityIndex)
        assertEquals(24, state.anchorIndex)
        assertEquals(9, state.anchorOffset)
    }

    @Test
    fun pendingDensityRestoreCannotBeOverwrittenByOldLayoutObservation() {
        val state = TimelineDensityState(0, 5, 0)

        assertTrue(state.changeDensity(1, anchorIndex = 42, anchorOffset = 17))
        state.observeAnchor(index = 8, offset = 2)

        assertEquals(42, state.anchorIndex)
        assertEquals(17, state.anchorOffset)
        state.completeAnchorRestore(index = 42, offset = 0)
        state.observeAnchor(index = 43, offset = 3)
        assertEquals(43, state.anchorIndex)
        assertEquals(3, state.anchorOffset)
    }

    @Test
    fun pendingDensityRestorePrefersStableKeyResolution() {
        val state = TimelineDensityState(0, 5, 0)

        assertTrue(
            state.changeDensity(
                delta = 1,
                anchorIndex = 42,
                anchorStableKey = "media:external_primary:123",
            ),
        )

        assertEquals(39, state.resolveRestoreIndex { key -> if (key.endsWith(":123")) 39 else null })
    }

    @Test
    fun adaptiveColumnChangeCapturesPreLayoutStableAnchor() {
        val state = TimelineDensityState(0, 5, 0)

        state.prepareColumnChange(columns = 7, index = 5, stableKey = "media:primary:5")
        state.prepareColumnChange(columns = 5, index = 42, stableKey = "media:sd:42")
        state.observeAnchor(index = 99, offset = 7)

        assertEquals(42, state.anchorIndex)
        assertEquals(37, state.resolveRestoreIndex { key -> if (key == "media:sd:42") 37 else null })
    }

    @Test
    fun foldingAgainAndAgainStaysAroundTheSamePhoto() {
        val state = TimelineDensityState(0, 0, 0)
        state.prepareColumnChange(columns = 3, index = 0, stableKey = null)
        // Unfolded with photo 100 first: five columns put it inside the row that starts at 98.
        state.prepareColumnChange(columns = 5, index = 100, stableKey = "photo:100", lastIndex = 117)
        state.completeAnchorRestore(index = 100, offset = 0)
        state.observeAnchor(index = 98, offset = 0)
        state.prepareColumnChange(columns = 3, index = 98, stableKey = "photo:98", lastIndex = 130)
        assertEquals(100, state.anchorIndex)
        assertEquals(100, state.resolveRestoreIndex { if (it == "photo:100") 100 else null })
        state.completeAnchorRestore(index = 100, offset = 0)

        // Once the person scrolls, what is in sight counts.
        state.releaseHeldAnchor()
        state.prepareColumnChange(columns = 5, index = 99, stableKey = null, lastIndex = 117)
        assertEquals(99, state.anchorIndex)
        state.completeAnchorRestore(index = 99, offset = 0)
        // Nor does it when it is no longer in sight.
        state.prepareColumnChange(columns = 3, index = 300, stableKey = null, lastIndex = 320)
        assertEquals(300, state.anchorIndex)
    }
}
