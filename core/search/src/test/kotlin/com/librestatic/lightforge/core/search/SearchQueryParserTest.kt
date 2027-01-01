package com.librestatic.lightforge.core.search

import com.librestatic.lightforge.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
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
            "(beach OR playa) AND kind:image AND favoriteToken:favorite AND personIds:abc-1 AND " +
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

    @Test fun `tag filters are repeatable normalized and may be quoted`() {
        val parsed = parser.parse("tag:Vacaciones tag:\"New York\" tag:Árbol sunset")

        assertEquals(listOf("vacaciones", "new york", "arbol"), parsed.tags)
        assertEquals(listOf("sunset"), parsed.normalizedTerms)
        assertFalse(parsed.isEmpty)
    }

    @Test fun `rating operators map to inclusive ranges`() {
        fun range(query: String) = parser.parse(query).let { it.ratingMin to it.ratingMax }

        assertEquals(4 to 5, range("rating:>=4"))
        assertEquals(5 to 5, range("rating:>4"))
        assertEquals(0 to 3, range("rating:<=3"))
        assertEquals(0 to 2, range("rating:<3"))
        assertEquals(3 to 3, range("rating:=3"))
        assertEquals(2 to 2, range("rating:2"))
        assertEquals(0 to 0, range("rating:0"))
    }

    @Test fun `rating tokens intersect and invalid ones are ignored`() {
        assertEquals(2 to 4, parser.parse("rating:>=2 rating:<=4").let { it.ratingMin to it.ratingMax })
        assertNull(parser.parse("rating:abc").ratingMin)
        assertNull(parser.parse("rating:9").ratingMax)
    }

    @Test fun `annotation only queries are answered by the library`() {
        assertTrue(isLibraryOnlyTypeQuery(parser.parse("tag:trip rating:>=4")))
        assertTrue(isLibraryOnlyTypeQuery(parser.parse("rating:5 in:Pictures/Trip")))
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("tag:trip beach")))
    }
}

class SearchQueryParserNaturalDateTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private val clock = Clock.fixed(LocalDate.of(2026, 11, 9).atTime(10, 0).atZone(zone).toInstant(), zone)
    private val parser = SearchQueryParser(zone, clock)

    private fun LocalDate.start() = atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun `a season with a year becomes the date range and leaves the other terms`() {
        val parsed = parser.parse("beach summer 2023")

        assertEquals(listOf("beach"), parsed.normalizedTerms)
        assertEquals(LocalDate.of(2023, 6, 1).start(), parsed.fromMillisInclusive)
        assertEquals(LocalDate.of(2023, 9, 1).start(), parsed.toMillisExclusive)
        assertEquals(DateChip(LocalDate.of(2023, 6, 1), LocalDate.of(2023, 8, 31), "summer", "summer 2023"), parsed.dateChip)
        assertFalse(parsed.isEmpty)
    }

    @Test fun `a date alone is a valid query`() {
        val parsed = parser.parse("yesterday")
        assertTrue(parsed.normalizedTerms.isEmpty())
        assertEquals(LocalDate.of(2026, 11, 8).start(), parsed.fromMillisInclusive)
        assertEquals(LocalDate.of(2026, 11, 9).start(), parsed.toMillisExclusive)
        assertFalse(parsed.isEmpty)
        assertFalse(isLibraryOnlyTypeQuery(parser.parse("type:raw yesterday")))
    }

    @Test fun `ambiguous month words stay text unless anchored`() {
        val may2023 = parser.parse("may 2023")
        assertTrue(may2023.normalizedTerms.isEmpty())
        assertEquals(LocalDate.of(2023, 5, 1).start(), may2023.fromMillisInclusive)
        assertEquals(LocalDate.of(2023, 6, 1).start(), may2023.toMillisExclusive)

        val bare = parser.parse("may")
        assertEquals(listOf("may"), bare.normalizedTerms)
        assertNull(bare.fromMillisInclusive)
        assertNull(bare.dateChip)
        assertEquals(listOf("march", "sunset"), parser.parse("March sunset").normalizedTerms)
        assertEquals(listOf("5"), parser.parse("5").normalizedTerms)
    }

    @Test fun `explicit date tokens win over natural dates`() {
        val parsed = parser.parse("date:2020 yesterday")

        assertEquals(LocalDate.of(2020, 1, 1).start(), parsed.fromMillisInclusive)
        assertEquals(LocalDate.of(2021, 1, 1).start(), parsed.toMillisExclusive)
        assertNull(parsed.dateChip)
        assertEquals(listOf("yesterday"), parsed.normalizedTerms)
    }

    @Test fun `a date combines with the folder scope and other filters`() {
        val parsed = parser.parse("in:Pictures/Trip yesterday favoritos")

        assertEquals("Pictures/Trip/", parsed.folderPath)
        assertTrue(parsed.favoriteOnly)
        assertTrue(parsed.normalizedTerms.isEmpty())
        assertEquals(LocalDate.of(2026, 11, 8).start(), parsed.fromMillisInclusive)
    }

    @Test fun `words separated by another token do not form an expression`() {
        val parsed = parser.parse("last favorites week")
        assertEquals(listOf("last", "week"), parsed.normalizedTerms)
        assertNull(parsed.dateChip)
        assertNull(parsed.fromMillisInclusive)
    }

    @Test fun `only the first expression is used and localized phrases work`() {
        val parsed = parser.parse("playa la semana pasada ayer")
        assertEquals(listOf("beach", "ayer"), parsed.normalizedTerms)
        assertEquals("la semana pasada", parsed.dateChip?.sourceText)
        assertEquals(LocalDate.of(2026, 11, 2), parsed.dateChip?.fromDate)
        assertEquals(LocalDate.of(2026, 11, 8), parsed.dateChip?.toDateInclusive)
    }

    @Test fun `a daylight saving day lasts 23 or 25 hours`() {
        val newYork = ZoneId.of("America/New_York")
        fun parserOn(date: LocalDate) = SearchQueryParser(
            newYork, Clock.fixed(date.atTime(12, 0).atZone(newYork).toInstant(), newYork),
        )

        val spring = parserOn(LocalDate.of(2026, 3, 9)).parse("yesterday")
        assertEquals(23L * 3_600_000, spring.toMillisExclusive!! - spring.fromMillisInclusive!!)
        val fall = parserOn(LocalDate.of(2026, 11, 2)).parse("yesterday")
        assertEquals(25L * 3_600_000, fall.toMillisExclusive!! - fall.fromMillisInclusive!!)
    }

    @Test fun `the southern hemisphere and week start reach the parser`() {
        val south = SearchQueryParser(zone, clock, Hemisphere.South).parse("summer")
        assertEquals(LocalDate.of(2025, 12, 1), south.dateChip?.fromDate)
        val sunday = SearchQueryParser(zone, clock, weekStart = java.time.DayOfWeek.SUNDAY).parse("last week")
        assertEquals(LocalDate.of(2026, 11, 1), sunday.dateChip?.fromDate)
    }

    @Test fun `removing the date expression restores the text query`() {
        val chip = parser.parse("beach summer 2023").dateChip!!
        assertEquals("beach", removeDateExpression("beach summer 2023", chip))
        assertEquals("beach", removeDateExpression("Summer   2023 beach", chip))
        assertEquals("beach sunset", removeDateExpression("beach SUMMER 2023 sunset", chip))
        assertEquals("beach", removeDateExpression("beach", chip))
        assertEquals("", removeDateExpression("summer 2023", chip))

        val folder = parser.parse("in:\"My Trip/A B\" ayer playa")
        assertEquals("in:\"My Trip/A B\" playa", removeDateExpression("in:\"My Trip/A B\" ayer playa", folder.dateChip!!))

        val accented = parser.parse("Cumpleaños 5. Juni")
        assertEquals("Cumpleaños", removeDateExpression("Cumpleaños 5. Juni", accented.dateChip!!))
    }

    @Test fun `quoted words are searched as written`() {
        val parsed = parser.parse("\"Reunión ayer\"")
        assertEquals(listOf("reunion ayer"), parsed.normalizedTerms)
        assertEquals(setOf("reunion ayer"), parsed.phrases)
        assertEquals("reunion ayer", parsed.expression())
        assertEquals(null, parsed.dateChip)
        assertEquals(null, parsed.fromMillisInclusive)

        val mixed = parser.parse("\"video ayer\" type:raw in:\"My Trip/A B\"")
        assertEquals(listOf("video ayer"), mixed.normalizedTerms)
        assertEquals(null, mixed.kind)
        assertEquals(true, mixed.rawOnly)
        assertEquals("My Trip/A B/", mixed.folderPath)

        assertEquals(emptySet<String>(), parser.parse("\"factura\"").phrases)
        assertEquals(setOf("agua tibia"), parser.parse("harina \"agua tibia\"").phrases)
    }
}
