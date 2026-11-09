package com.librestatic.lightforge.feature.viewer.shared

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSpeedOptionsTest {
    @Test
    fun labelsDropTrailingZerosAndKeepTheTimesSign() {
        val labels = PlaybackSpeedOptions.Speeds.map { PlaybackSpeedOptions.label(it, Locale.US) }
        assertEquals(listOf("0.25×", "0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×"), labels)
    }

    @Test
    fun labelsFollowTheLocaleDecimalSeparator() {
        assertEquals("1,5×", PlaybackSpeedOptions.label(1.5f, Locale.forLanguageTag("es")))
    }

    @Test
    fun nearestPicksTheClosestOfferedSpeed() {
        assertEquals(1f, PlaybackSpeedOptions.nearest(1f))
        assertEquals(1.5f, PlaybackSpeedOptions.nearest(1.6f))
        assertEquals(0.25f, PlaybackSpeedOptions.nearest(0.1f))
        assertEquals(2f, PlaybackSpeedOptions.nearest(4f))
    }
}
