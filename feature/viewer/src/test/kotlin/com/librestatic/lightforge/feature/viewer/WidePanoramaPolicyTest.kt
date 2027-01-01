package com.librestatic.lightforge.feature.viewer

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidePanoramaPolicyTest {
    @Test
    fun onlyVeryWidePhotosAreWide() {
        assertFalse(WidePanoramaPolicy.isWide(4000f, 3000f))
        assertFalse(WidePanoramaPolicy.isWide(4000f, 2000f)) // 2:1 stays a regular photo
        assertTrue(WidePanoramaPolicy.isWide(5000f, 2000f))
        assertTrue(WidePanoramaPolicy.isWide(12000f, 2000f))
        assertFalse(WidePanoramaPolicy.isWide(0f, 0f))
    }

    @Test
    fun fillScaleFillsTheHeightInPortrait() {
        // 10000 x 2000 on a 1000 x 2000 screen: fit = 0.1, fill = 1.0 -> 10x.
        assertEquals(10f, WidePanoramaPolicy.fillScale(10000f, 2000f, 1000f, 2000f, 20f), 1e-4f)
    }

    @Test
    fun fillScaleIsCappedByTheMaximumZoom() {
        assertEquals(4f, WidePanoramaPolicy.fillScale(10000f, 2000f, 1000f, 2000f, 4f), 1e-4f)
    }

    @Test
    fun fillScaleIsOneWhenItWouldNotHelp() {
        // Landscape screen: a 2.6:1 photo already almost fills the height.
        assertEquals(1f, WidePanoramaPolicy.fillScale(2600f, 1000f, 2400f, 1000f, 8f), 0f)
        assertEquals(1f, WidePanoramaPolicy.fillScale(4000f, 3000f, 1000f, 2000f, 8f), 0f)
        assertEquals(1f, WidePanoramaPolicy.fillScale(10000f, 2000f, 0f, 0f, 8f), 0f)
    }

    @Test
    fun leadingEdgeOffsetPutsTheLeftEdgeAtTheScreenEdge() {
        // 10000 x 2000 filled on a 1000 x 2000 screen is 10000 wide: half of the 9000 left over.
        assertEquals(4500f, WidePanoramaPolicy.leadingEdgeOffset(10000f, 2000f, Size(1000f, 2000f), 10f), 1e-2f)
        assertEquals(0f, WidePanoramaPolicy.leadingEdgeOffset(10000f, 2000f, Size(1000f, 2000f), 1f), 0f)
    }

    @Test
    fun doubleTapTogglesFitAndFill() {
        val default = 2.5f
        assertEquals(10f, WidePanoramaPolicy.doubleTapTarget(1f, 10f, default), 0f)
        assertEquals(1f, WidePanoramaPolicy.doubleTapTarget(10f, 10f, default), 0f)
        assertEquals(1f, WidePanoramaPolicy.doubleTapTarget(14f, 10f, default), 0f)
        // Regular photos keep the usual zoom toggle.
        assertEquals(default, WidePanoramaPolicy.doubleTapTarget(1f, 1f, default), 0f)
        assertEquals(1f, WidePanoramaPolicy.doubleTapTarget(2.5f, 1f, default), 0f)
    }

    @Test
    fun pagerLockMatchesTheOldRuleForRegularPhotos() {
        assertFalse(WidePanoramaPolicy.locksPager(1.005f, 1f))
        assertTrue(WidePanoramaPolicy.locksPager(1.5f, 1f))
    }

    @Test
    fun pagerStaysFreeAtTheFillButLocksBeyondIt() {
        assertFalse(WidePanoramaPolicy.locksPager(10f, 10f))
        assertFalse(WidePanoramaPolicy.locksPager(5f, 10f))
        assertTrue(WidePanoramaPolicy.locksPager(12f, 10f))
    }

    @Test
    fun edgeDragsGoToThePager() {
        val max = 4000f
        // At the left edge (offset = +max): dragging right cannot move the photo -> previous page.
        assertTrue(WidePanoramaPolicy.yieldsToParent(30f, 2f, max, max, 0f, 10f, 10f))
        // ...but dragging left pans along the panorama.
        assertFalse(WidePanoramaPolicy.yieldsToParent(-30f, 2f, max, max, 0f, 10f, 10f))
        // At the right edge (offset = -max): the mirror image.
        assertTrue(WidePanoramaPolicy.yieldsToParent(-30f, 2f, -max, max, 0f, 10f, 10f))
        assertFalse(WidePanoramaPolicy.yieldsToParent(30f, 2f, -max, max, 0f, 10f, 10f))
        // In the middle either direction pans.
        assertFalse(WidePanoramaPolicy.yieldsToParent(30f, 2f, 0f, max, 0f, 10f, 10f))
        assertFalse(WidePanoramaPolicy.yieldsToParent(-30f, 2f, 0f, max, 0f, 10f, 10f))
    }

    @Test
    fun verticalDragsGoToTheViewerWhenTheHeightIsFilled() {
        assertTrue(WidePanoramaPolicy.yieldsToParent(2f, -40f, 0f, 4000f, 0f, 10f, 10f))
        // Zoomed past the fill there is vertical room to pan, and nothing is yielded.
        assertFalse(WidePanoramaPolicy.yieldsToParent(2f, -40f, 0f, 9000f, 500f, 14f, 10f))
    }

    @Test
    fun nothingIsYieldedOnceThePagerIsLocked() {
        assertFalse(WidePanoramaPolicy.yieldsToParent(30f, 2f, 9000f, 9000f, 500f, 14f, 10f))
        // Regular zoomed photos behave as before: the pager is locked, the photo takes every drag.
        assertFalse(WidePanoramaPolicy.yieldsToParent(30f, 2f, 500f, 500f, 500f, 2.5f, 1f))
    }
}
