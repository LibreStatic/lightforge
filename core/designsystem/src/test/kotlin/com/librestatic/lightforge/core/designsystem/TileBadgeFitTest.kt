package com.librestatic.lightforge.core.designsystem

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TileBadgeFitTest {
    @Test
    fun oneLineNeedsTheWholeWidth() {
        assertTrue(tileBadgeFits(longestWord = 30, oneLine = 70, available = 70, lines = 1))
        assertFalse(tileBadgeFits(longestWord = 30, oneLine = 71, available = 70, lines = 1))
    }

    @Test
    fun twoLinesTakeALongerTextButNeverBreakAWord() {
        assertTrue(tileBadgeFits(longestWord = 40, oneLine = 85, available = 68, lines = 2))
        assertFalse(tileBadgeFits(longestWord = 50, oneLine = 60, available = 38, lines = 2))
        assertFalse(tileBadgeFits(longestWord = 40, oneLine = 100, available = 68, lines = 2))
    }
}
