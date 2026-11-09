package com.librestatic.lightforge.core.search

import com.librestatic.lightforge.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SearchQueryParserTest {
    private val zone = ZoneId.of("UTC")
    private val parser = SearchQueryParser(zone)

    @Test fun `Spanish diacritics synonyms and structured filters combine`() {
        val parsed = parser.parse("FÓTOS playa fecha:2025-08 persona:abc-1 favoritos")

        assertEquals(MediaKind.Image, parsed.kind)
        assertEquals(listOf("beach"), parsed.normalizedTerms)
        assertEquals(listOf("abc-1"), parsed.personIds)
        assertTrue(parsed.favoriteOnly)
        assertEquals(LocalDate.of(2025, 8, 1).start(), parsed.fromMillisInclusive)
        assertEquals(LocalDate.of(2025, 9, 1).start(), parsed.toMillisExclusive)
        assertEquals(
            "beach AND kind:image AND favoriteToken:favorite AND personIds:abc-1 AND " +
                "timelineSortMillis >= ${LocalDate.of(2025, 8, 1).start()} AND " +
                "timelineSortMillis < ${LocalDate.of(2025, 9, 1).start()}",
            parsed.expression(),
        )
    }

    @Test fun `in token scopes the search to a folder and keeps the other terms`() {
        val parsed = parser.parse("in:Pictures/Trip beach")
        assertEquals("Pictures/Trip/", parsed.folderPath)
        assertEquals(listOf("beach"), parsed.normalizedTerms)
        assertFalse(parsed.isEmpty)
    }

    @Test fun `a folder alone is a valid query and quoted paths keep their spaces`() {
        val parsed = parser.parse("in:\"Pictures/My Trip/\" tipo:video")
        assertEquals("Pictures/My Trip/", parsed.folderPath)
        assertEquals(com.librestatic.lightforge.core.model.MediaKind.Video, parsed.kind)
        assertEquals("Pictures/Trip/", parser.parse("en:Pictures\\Trip").folderPath)
        assertNull(parser.parse("beach").folderPath)
        assertEquals("in:\"Pictures/My Trip\"", folderScopeToken("Pictures/My Trip/"))
        assertEquals("Pictures/Trip/", parser.parse(folderScopeToken("Pictures/Trip/")).folderPath)
    }

    @Test fun `localized favorites labels select the favorites filter`() {
        listOf("Favorites", "Favoritos", "Favoris", "Favoriten", "Preferiti").forEach { label ->
            val parsed = parser.parse(label)
            assertTrue(label, parsed.favoriteOnly)
            assertEquals(label, emptyList<String>(), parsed.normalizedTerms)
        }
    }

    @Test fun `date bounds and video filter remain composable`() {
        val parsed = parser.parse("tipo:vídeo desde:2024-01-02 hasta:2024-01-05 documento")

        assertEquals(MediaKind.Video, parsed.kind)
        assertEquals(listOf("document"), parsed.normalizedTerms)
        assertEquals(LocalDate.of(2024, 1, 2).start(), parsed.fromMillisInclusive)
        assertEquals(LocalDate.of(2024, 1, 6).start(), parsed.toMillisExclusive)
    }

    @Test fun `pet discovery plurals match canonical labels`() {
        assertEquals(listOf("dog"), parser.parse("dogs").normalizedTerms)
        assertEquals(listOf("cat"), parser.parse("cats").normalizedTerms)
        assertEquals(listOf("dog"), parser.parse("perros").normalizedTerms)
        assertEquals(listOf("dog"), parser.parse("cães").normalizedTerms)
        assertEquals(listOf("cat"), parser.parse("Katzen").normalizedTerms)
    }

    @Test fun `localized phrases and discovery terms match canonical index labels`() {
        assertEquals(listOf("screenshot"), parser.parse("Capturas de pantalla").normalizedTerms)
        assertEquals(listOf("camera"), parser.parse("Appareil photo").normalizedTerms)
        assertEquals(listOf("landscape"), parser.parse("Landschaften").normalizedTerms)
        assertEquals(listOf("dog", "beach"), parser.parse("perros playas").normalizedTerms)
        assertEquals(MediaKind.Image, parser.parse("Fotos").kind)
        assertEquals(MediaKind.Video, parser.parse("tipo:Vidéos").kind)
        assertEquals(listOf("me"), parser.parse("Yo").normalizedTerms)
        assertEquals(listOf("person"), parser.parse("Gesichter").normalizedTerms)
    }

    @Test fun `normalization is locale independent and stable for indexing`() {
        assertEquals("camara nino sao-paulo", SearchTextNormalizer.normalize("Cámara NIÑO São-Paulo"))
        assertEquals(
            "camara nino beach",
            SearchTextNormalizer.normalizeForIndex(listOf("Cámara", "niño", "cámara", "beach")),
        )
    }

    @Test fun `invalid opaque people and dates are not turned into unsafe expressions`() {
        val parsed = parser.parse("persona:../../etc fecha:not-a-date")
        assertTrue(parsed.personIds.isEmpty())
        assertEquals(null, parsed.fromMillisInclusive)
        assertEquals(null, parsed.toMillisExclusive)
        assertFalse(parsed.expression().contains(".."))
    }

    private fun LocalDate.start() = atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun `has qr and type qr are a filter, not text terms, and combine with other filters`() {
        listOf("has:qr", "type:qr", "TIENE:QR", "avec:qr", "com:qr", "hat:qr", "ha:qr").forEach { query ->
            val parsed = parser.parse(query)
            assertTrue(query, parsed.hasQr)
            assertTrue(query, parsed.normalizedTerms.isEmpty())
            assertNull(query, parsed.kind)
            assertFalse(query, parsed.isEmpty)
        }
        assertFalse(parser.parse("has:qr").rawOnly)
        val combined = parser.parse("has:qr type:video in:Pictures/Trip fecha:2025 beach")
        assertTrue(combined.hasQr)
        assertEquals(MediaKind.Video, combined.kind)
        assertEquals("Pictures/Trip/", combined.folderPath)
        assertEquals(listOf("beach"), combined.normalizedTerms)
        assertEquals(LocalDate.of(2025, 1, 1).start(), combined.fromMillisInclusive)
        assertFalse(parser.parse("beach").hasQr)
        // Other values of the key are ordinary words, never silently dropped.
        val other = parser.parse("has:dog")
        assertFalse(other.hasQr)
        assertEquals(listOf("has dog"), other.normalizedTerms)
        assertTrue(isLibraryOnlyTypeQuery(parser.parse("has:qr")))
        assertTrue(isLibraryOnlyTypeQuery(parser.parse("has:qr in:Pictures/Trip")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("has:qr beach")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("has:qr type:video")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("has:qr fecha:2025")))
    }

    @Test fun `type raw and type selfie are filters, not text terms`() {
        val raw = parser.parse("type:raw")
        assertTrue(raw.rawOnly)
        assertTrue(raw.normalizedTerms.isEmpty())
        assertFalse(raw.isEmpty)
        assertTrue(parser.parse("tipo:RAW").rawOnly)
        assertTrue(parser.parse("type:selfies").selfieOnly)
        val combined = parser.parse("type:raw beach")
        assertTrue(combined.rawOnly)
        assertEquals(listOf("beach"), combined.normalizedTerms)
        assertEquals(MediaKind.Video, parser.parse("type:video").kind)
        assertFalse(parser.parse("type:video").rawOnly)
    }

    @Test fun `only filter-only type queries are answered by the library`() {
        assertTrue(isLibraryOnlyTypeQuery(parser.parse("type:raw")))
        assertTrue(isLibraryOnlyTypeQuery(parser.parse("type:selfie")))
        assertTrue(isLibraryOnlyTypeQuery(parser.parse("type:raw type:selfie")))
        assertTrue(isLibraryOnlyTypeQuery(parser.parse("type:raw in:Pictures/Trip")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("type:raw beach")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("type:raw favorites")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("type:raw persona:abc")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("type:raw fecha:2025")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("type:raw type:video")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("in:Pictures/Trip")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("beach")))
    }
}
