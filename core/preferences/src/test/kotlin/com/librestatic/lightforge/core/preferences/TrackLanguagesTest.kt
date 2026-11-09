package com.librestatic.lightforge.core.preferences

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackLanguagesTest {
    @Test fun `three letter and two letter codes name the same language`() {
        assertEquals("en", TrackLanguages.primaryLanguage("eng"))
        assertEquals("fr", TrackLanguages.primaryLanguage("fre"))
        assertEquals("fr", TrackLanguages.primaryLanguage("fra"))
        assertEquals("de", TrackLanguages.primaryLanguage("ger"))
        assertEquals("pt", TrackLanguages.primaryLanguage("pt_BR"))
        assertEquals("es", TrackLanguages.primaryLanguage(" ES "))
    }

    @Test fun `undetermined languages never match`() {
        assertNull(TrackLanguages.primaryLanguage("und"))
        assertNull(TrackLanguages.primaryLanguage(null))
        assertNull(TrackLanguages.primaryLanguage(""))
        assertFalse(TrackLanguages.matches("en", "und"))
        assertFalse(TrackLanguages.matches(TrackLanguages.None, "en"))
    }

    @Test fun `a language preference accepts any region and a regional one rejects other regions`() {
        assertTrue(TrackLanguages.matches("pt", "pt-BR"))
        assertTrue(TrackLanguages.matches("pt-BR", "pt"))
        assertTrue(TrackLanguages.matches("pt-BR", "por"))
        assertFalse(TrackLanguages.matches("pt-BR", "pt-PT"))
        assertFalse(TrackLanguages.matches("es", "en"))
    }

    @Test fun `best match prefers the exact region then the first track`() {
        val tracks = listOf("en", "pt-PT", "pt-BR", "pt")
        assertEquals(2, TrackLanguages.bestMatch("pt-BR", tracks))
        assertEquals(1, TrackLanguages.bestMatch("pt", tracks))
        assertEquals(0, TrackLanguages.bestMatch("eng", tracks))
        assertNull(TrackLanguages.bestMatch("ja", tracks))
        assertNull(TrackLanguages.bestMatch("en", emptyList()))
    }

    @Test fun `sanitize keeps recognised tags and drops the rest`() {
        assertEquals("en", TrackLanguages.sanitize("eng"))
        assertEquals("pt-BR", TrackLanguages.sanitize("pt_br"))
        assertEquals(TrackLanguages.None, TrackLanguages.sanitize("nonsense-value"))
        assertEquals(TrackLanguages.None, TrackLanguages.sanitize(null))
    }

    @Test fun `display name follows the given locale`() {
        assertEquals("Spanish", TrackLanguages.displayName("es", Locale.ENGLISH))
        assertEquals("Español", TrackLanguages.displayName("es", Locale.forLanguageTag("es")))
    }

    @Test fun `playback defaults keep audio automatic and subtitles off`() {
        assertEquals(TrackLanguages.None, PlaybackSettings().preferredAudioLanguage)
        assertEquals(TrackLanguages.None, PlaybackSettings().preferredSubtitleLanguage)
    }
}
