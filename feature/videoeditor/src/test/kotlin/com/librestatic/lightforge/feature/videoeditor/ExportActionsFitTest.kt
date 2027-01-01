package com.librestatic.lightforge.feature.videoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportActionsFitTest {
    @Test
    fun shortLabelsShareTheRowInHalves() {
        val fit = exportActionsFit(300f, listOf(110f, 140f)) { error("not needed") }
        assertTrue(fit.iconBeside)
        assertEquals(listOf(150f, 150f), fit.widths)
    }

    @Test
    fun theLongerLabelTakesTheRoomTheShorterOneLeaves() {
        val fit = exportActionsFit(300f, listOf(100f, 180f)) { error("not needed") }
        assertTrue(fit.iconBeside)
        assertEquals(listOf(110f, 190f), fit.widths)
    }

    @Test
    fun iconsGoAboveBeforeTheTextShrinks() {
        val fit = exportActionsFit(240f, listOf(130f, 180f)) { scale -> listOf(90f * scale, 140f * scale) }
        assertFalse(fit.iconBeside)
        assertEquals(1f, fit.textScale, 0f)
        assertEquals(240f, fit.widths.sum(), 0.01f)
        assertTrue(fit.widths[1] >= 140f)
    }

    @Test
    fun hugeTextShrinksJustUntilEveryWordFits() {
        val words = { scale: Float -> listOf(24f + 130f * scale, 24f + 170f * scale) }
        val fit = exportActionsFit(248f, listOf(200f, 260f), words)
        assertFalse(fit.iconBeside)
        assertTrue(fit.textScale < 1f)
        assertTrue(words(fit.textScale).zip(fit.widths).all { (need, width) -> width >= need })
        // One step larger would have cut a word.
        assertTrue(words(fit.textScale + 0.05f).sum() > 248f)
    }
}
