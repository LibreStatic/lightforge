package com.librestatic.lightforge.feature.pdfstudio

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfMediaGridLayoutTest {
    @Test
    fun tilesFillThePanelWithTheGapOfPhotos() {
        listOf(256, 336, 388, 700).forEach { width ->
            val layout = pdfMediaGridLayout(width.dp, details = false)
            assertEquals(0.dp, layout.startPadding)
            assertEquals(2.dp, layout.gap)
            assertEquals(width.toFloat(), layout.contentWidth.value, 0.1f)
            assertTrue(layout.cellSize >= 96.dp)
        }
    }

    @Test
    fun namesGetAWiderGapAndTheSameMargin() {
        val layout = pdfMediaGridLayout(256.dp, details = true)
        assertEquals(0.dp, layout.startPadding)
        assertEquals(8.dp, layout.gap)
        assertEquals(2, layout.columns)
    }
}
