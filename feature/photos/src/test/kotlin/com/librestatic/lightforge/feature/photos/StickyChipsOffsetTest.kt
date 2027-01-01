package com.librestatic.lightforge.feature.photos

import org.junit.Assert.assertEquals
import org.junit.Test

class StickyChipsOffsetTest {
    @Test fun scrollingDownHidesUpToTheRowHeight() {
        assertEquals(-30f, stickyChipsOffset(0f, -30f, 100f), 0f)
        assertEquals(-100f, stickyChipsOffset(-90f, -50f, 100f), 0f)
    }

    @Test fun scrollingUpBringsItBackAndStopsAtZero() {
        assertEquals(-60f, stickyChipsOffset(-100f, 40f, 100f), 0f)
        assertEquals(0f, stickyChipsOffset(-10f, 500f, 100f), 0f)
    }

    @Test fun zeroHeightNeverMoves() {
        assertEquals(0f, stickyChipsOffset(0f, -40f, 0f), 0f)
    }

    @Test fun fullyShownAtTheTopFollowingTheHeader() {
        assertEquals(200f, stickyChipsY(200f, 0f, 0f), 0f)
        assertEquals(150f, stickyChipsY(200f, 50f, -100f), 0f)
    }

    @Test fun sticksToTheTopOnceTheHeaderIsGone() {
        assertEquals(0f, stickyChipsY(200f, 1_000f, 0f), 0f)
        assertEquals(-100f, stickyChipsY(200f, Int.MAX_VALUE.toFloat(), -100f), 0f)
        assertEquals(-40f, stickyChipsY(200f, 1_000f, -40f), 0f)
    }

    @Test fun continuousAcrossTheHeaderBoundary() {
        assertEquals(stickyChipsY(200f, 199f, -100f), stickyChipsY(200f, 201f, -100f) + 1f, 1.01f)
    }

    @Test fun coverFollowsTheRowSoTheFloatingDateNeverHidesBehindIt() {
        // At the top: the header and the row. Scrolled away: nothing. Back on the first scroll up: the row alone.
        assertEquals(300, stickyChipsCover(200f, 100f, 0f, 0f))
        assertEquals(0, stickyChipsCover(200f, 100f, 1_000f, -100f))
        assertEquals(40, stickyChipsCover(200f, 100f, 1_000f, -60f))
        assertEquals(100, stickyChipsCover(200f, 100f, Int.MAX_VALUE.toFloat(), 0f))
        assertEquals(0, stickyChipsCover(200f, 0f, 0f, 0f))
    }
}
