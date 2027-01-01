package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionBarCountTest {
    @Test fun theWholeLabelShowsWhenItFits() {
        assertEquals("2 seleccionados", selectionCountText("2 seleccionados", "2", 300, 300))
    }

    @Test fun onlyTheNumberShowsWhenTheLabelWouldBeCut() {
        assertEquals("12345", selectionCountText("12345 seleccionados", "12345", 301, 300))
    }

    @Test fun aNumberWithinTheCountRoomLeavesTheBarAsItWas() {
        assertEquals(GallerySelectionBarDefaults.FixedWidth, selectionBarFixedWidth(50.dp))
    }

    /** 1080 px at 420 dpi: a very long number at a large font moves an action out instead of cutting it. */
    @Test fun aWideNumberMakesRoomByMovingActions() {
        val available = 387.dp
        val usual = selectionBarArrangement(available, 3, true, selectionBarFixedWidth(50.dp))
        assertEquals(SelectionBarArrangement(stacked = false, inlineCount = 3), usual)
        val wide = selectionBarArrangement(available, 3, true, selectionBarFixedWidth(140.dp))
        assertEquals(true, wide.stacked)
    }
}
