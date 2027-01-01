package com.librestatic.lightforge.feature.viewer

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class TopScrimPolicyTest {
    private fun contrastOfWhiteOver(encoded: Float): Float {
        val linear = ((encoded + 0.055f) / 1.055f).pow(2.4f)
        return 1.05f / (linear + 0.05f)
    }

    @Test
    fun whiteTextStaysReadableOverAnyNormalPhoto() {
        for (step in 0..20) {
            val brightness = step / 20f
            val behind = brightness * (1f - TopScrimPolicy.alphaFor(brightness))
            assertTrue("brightness $brightness", contrastOfWhiteOver(behind) >= 4.5f)
        }
    }

    @Test
    fun whiteTextStaysReadableOverHdrHighlights() {
        // Four times the interface's white, as encoded in extended sRGB.
        val highlight = 1.055f * 4f.pow(1f / 2.4f) - 0.055f
        val behind = highlight * (1f - TopScrimPolicy.alphaFor(1f, headroom = 4f))
        assertTrue(contrastOfWhiteOver(behind) >= 4.5f)
    }

    @Test
    fun darkPhotosKeepALightVeil() {
        assertEquals(TopScrimPolicy.MinAlpha, TopScrimPolicy.alphaFor(0.1f), 0f)
        assertEquals(TopScrimPolicy.MinAlpha, TopScrimPolicy.alphaFor(0.3f, headroom = 4f), 0f)
    }

    @Test
    fun onlyThePartUnderTheBarCounts() {
        // Dark top half, white bottom half.
        val grid = LumaGrid(4, 4, FloatArray(16) { if (it < 8) 0.1f else 1f })
        val photo = Rect(0f, 0f, 100f, 400f)
        assertEquals(0.1f, TopScrimPolicy.brightnessUnderBar(grid, photo, 100f), 0f)
        assertEquals(1f, TopScrimPolicy.brightnessUnderBar(grid, photo, 400f), 0f)
    }

    @Test
    fun aPhotoBelowTheBarLeavesItBlack() {
        val grid = LumaGrid(2, 2, FloatArray(4) { 1f })
        assertEquals(0f, TopScrimPolicy.brightnessUnderBar(grid, Rect(0f, 200f, 100f, 300f), 120f), 0f)
    }

    @Test
    fun aBrightObjectUnderPartOfTheBarCounts() {
        // One column in four is white, the rest is dark.
        val grid = LumaGrid(4, 2, FloatArray(8) { if (it % 4 == 3) 1f else 0.1f })
        assertEquals(1f, TopScrimPolicy.brightnessUnderBar(grid, Rect(0f, 0f, 100f, 100f), 50f), 0f)
    }
}
