package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationPanelClearanceTest {
    private val gap = 8f

    @Test
    fun aRowAtAnyHeightOfAnyShortWindowEndsBesideThePanel() {
        for ((width, height) in listOf(640f to 360f, 732f to 360f, 851f to 393f, 914f to 411f, 960f to 479f)) {
            for (rowHeight in listOf(48f, 62f)) {
                val panel = Rect(width - 244f, height - 100f, width - 24f, height - 44f)
                var top = 0f
                while (top < height) {
                    val row = Rect(48f, top, width - 16f, top + rowHeight)
                    val clear = navigationPanelClearance(row, panel, gap)
                    val drawn = Rect(row.left + clear.left, row.top, row.right - clear.right, row.bottom)
                    assertTrue("$width x $height at $top", !drawn.overlaps(panel))
                    top += 4f
                }
            }
        }
    }

    @Test
    fun aRowAwayFromThePanelKeepsItsWidth() {
        val panel = Rect(600f, 300f, 820f, 356f)
        assertEquals(NavigationPanelClearance(), navigationPanelClearance(Rect(0f, 0f, 851f, 48f), panel, gap))
        assertEquals(NavigationPanelClearance(), navigationPanelClearance(Rect(0f, 320f, 400f, 368f), panel, gap))
        assertEquals(NavigationPanelClearance(), navigationPanelClearance(Rect(0f, 320f, 851f, 368f), null, gap))
    }

    @Test
    fun aPanelOnTheLeftMovesTheStartOfTheRow() {
        val clear = navigationPanelClearance(Rect(0f, 320f, 851f, 368f), Rect(24f, 300f, 244f, 356f), gap)
        assertEquals(NavigationPanelClearance(left = 252f), clear)
    }
}
