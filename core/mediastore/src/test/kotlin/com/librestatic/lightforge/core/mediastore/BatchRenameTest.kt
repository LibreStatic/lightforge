package com.librestatic.lightforge.core.mediastore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class BatchRenameTest {
    private val utc = ZoneId.of("UTC")
    private val millis = 1_759_276_800_000L + 3_723_000L // 2025-10-01T01:02:03Z

    private fun pattern(source: String): RenamePattern =
        (RenamePattern.parse(source) as RenamePatternResult.Valid).pattern

    private fun invalid(source: String): RenamePatternResult.Invalid =
        RenamePattern.parse(source) as RenamePatternResult.Invalid

    private fun format(
        source: String,
        index: Int = 0,
        name: String = "IMG_1",
        album: String? = "Trip",
        locale: Locale = Locale.US,
    ) = pattern(source).format(index, name, album, millis, locale, utc)

    private fun item(name: String, date: Long = millis, folder: String = "f", album: String? = "Trip") =
        BatchRenameItem(name, name, date, album, folder)

    private fun plan(
        items: List<BatchRenameItem<String>>,
        source: String,
        existing: Map<String, Set<String>> = emptyMap(),
    ) = BatchRenamePlanner.plan(items, pattern(source), existing, Locale.US, utc)

    @Test
    fun tokensAndDefaults() {
        assertEquals("20251001", format("{date}"))
        assertEquals("010203", format("{time}"))
        assertEquals("2025-10-01 01.02", format("{date:yyyy-MM-dd} {time:HH.mm}"))
        assertEquals("IMG_1 in Trip", format("{name} in {album}"))
        assertEquals("1", format("{n}"))
        assertEquals("Trip", format("{album}", album = "Trip"))
        assertEquals("", format("{album}", album = null))
    }

    @Test
    fun sequencePaddingAndStart() {
        assertEquals("007", format("{n:3:7}"))
        assertEquals("010", format("{n:3:7}", index = 3))
        assertEquals("0001", format("{n:4}"))
        assertEquals("12", format("{n:1}", index = 11))
        assertEquals("1234", format("{n:2}", index = 1233))
    }

    @Test
    fun bracesCanBeEscaped() {
        assertEquals("{a}", format("{{a}}"))
        assertEquals("{1}", format("{{{n}}}"))
    }

    @Test
    fun invalidPatternsReportTheReasonAndNeverThrow() {
        assertEquals(RenamePatternError.UnclosedBrace, invalid("a{date").reason)
        assertEquals(1, invalid("a{date").position)
        assertEquals(RenamePatternError.UnknownToken, invalid("{foo}").reason)
        assertEquals(RenamePatternError.UnknownToken, invalid("{name:3}").reason)
        assertEquals(RenamePatternError.BadDateFormat, invalid("{date:yyyy-QQQQQQ}").reason)
        assertEquals(RenamePatternError.BadDateFormat, invalid("{date:}").reason)
        assertEquals(RenamePatternError.BadDateFormat, invalid("{time:'x}").reason)
        assertEquals(RenamePatternError.UnmatchedClosingBrace, invalid("a}b").reason)
        assertEquals(RenamePatternError.BadSequence, invalid("{n:0}").reason)
        assertEquals(RenamePatternError.BadSequence, invalid("{n:x}").reason)
        assertEquals(RenamePatternError.BadSequence, invalid("{n:2:-1}").reason)
        assertEquals(RenamePatternError.BadSequence, invalid("{n:2:1:1}").reason)
    }

    @Test
    fun localesAffectNamesButDigitsStayAscii() {
        assertEquals("oct", format("{date:MMM}", locale = Locale.forLanguageTag("es")).lowercase().trimEnd('.'))
        assertTrue(format("{date:MMMM}", locale = Locale.forLanguageTag("es")).equals("octubre", true))
        assertTrue(format("{date:MMMM}", locale = Locale.GERMAN).equals("Oktober", true))
        val arabic = Locale.forLanguageTag("ar")
        assertEquals("20251001", format("{date}", locale = arabic))
        assertEquals("010203", format("{time}", locale = arabic))
        assertEquals("005", format("{n:3:5}", locale = arabic))
    }

    @Test
    fun zoneChangesTheDate() {
        val result = pattern("{date}_{time}").format(0, "x", null, millis, Locale.US, ZoneId.of("GMT-03:00"))
        assertEquals("20250930_220203", result)
    }

    @Test
    fun illegalCharactersAreReplaced() {
        val r = plan(listOf(item("a.jpg")), "x/y\\z:w*v?u\"t<s>r|q\u0001p").single()
        assertEquals("x_y_z_w_v_u_t_s_r_q_p.jpg", r.newName)
    }

    @Test
    fun leadingAndTrailingDotsAndSpacesAreStripped() {
        assertEquals("hidden.jpg", plan(listOf(item("a.jpg")), "..hidden").single().newName)
        assertEquals("x.jpg", plan(listOf(item("a.jpg")), "  x. . ").single().newName)
    }

    @Test
    fun emptyBaseIsInvalidAndKeepsTheOldName() {
        val r = plan(listOf(item("a.jpg")), "{album}").single()
        assertEquals("Trip.jpg", r.newName)
        val bad = plan(listOf(item("a.jpg", album = null)), " {album}. ").single()
        assertEquals(RenameStatus.Invalid, bad.status)
        assertEquals("a.jpg", bad.newName)
    }

    @Test
    fun extensionIsKept() {
        assertEquals("x.jpg", plan(listOf(item("a.jpg")), "x").single().newName)
        assertEquals("x", plan(listOf(item("noext")), "x").single().newName)
        assertEquals("x.gz", plan(listOf(item("a.b.tar.gz")), "x").single().newName)
        assertEquals("x.JPG", plan(listOf(item("a.JPG")), "x").single().newName)
        assertEquals("a.b_x.png", plan(listOf(item("a.b.png")), "{name}_x").single().newName)
        assertEquals("x.jpg.jpg", plan(listOf(item("a.jpg")), "x.jpg").single().newName)
        assertEquals("nomedia", plan(listOf(item(".nomedia")), "{name}").single().newName)
    }

    @Test
    fun nameTokenUsesBaseWithoutExtension() {
        assertEquals("IMG_5-1.jpg", plan(listOf(item("IMG_5.jpg")), "{name}-{n}").single().newName)
    }

    @Test
    fun nameIsCappedAt255BytesKeepingExtension() {
        val long = "é".repeat(200) // 400 bytes
        val name = plan(listOf(item("a.jpg")), long).single().newName
        assertTrue(name.endsWith(".jpg"))
        assertTrue(name.toByteArray().size <= 255)
        assertEquals(125, name.removeSuffix(".jpg").length) // 125 * 2 + 4 = 254
    }

    @Test
    fun capNeverSplitsASurrogatePair() {
        val emoji = "😀".repeat(100) // 4 bytes each
        val name = plan(listOf(item("a.jpeg")), emoji).single().newName
        assertTrue(name.toByteArray().size <= 255)
        val base = name.removeSuffix(".jpeg")
        assertEquals(base, String(base.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertEquals(base.codePointCount(0, base.length) * 2, base.length)
        assertEquals(62, base.codePointCount(0, base.length)) // 251 / 4
    }

    @Test
    fun intraBatchCollisionsGetCounters() {
        val result = plan(listOf(item("a.jpg", 1), item("b.jpg", 2), item("c.jpg", 3)), "same")
        assertEquals(listOf("same.jpg", "same (2).jpg", "same (3).jpg"), result.map { it.newName })
        assertEquals(
            listOf(RenameStatus.Renamed, RenameStatus.RenamedWithSuffix, RenameStatus.RenamedWithSuffix),
            result.map { it.status },
        )
    }

    @Test
    fun sameNamesInDifferentFoldersDoNotCollide() {
        val result = plan(listOf(item("a.jpg", 1, "f1"), item("b.jpg", 2, "f2")), "same")
        assertEquals(listOf("same.jpg", "same.jpg"), result.map { it.newName })
    }

    @Test
    fun existingNamesCollideCaseInsensitively() {
        val existing = mapOf("f" to setOf("a.jpg", "Photo.JPG", "photo (2).jpg"))
        val r = plan(listOf(item("a.jpg")), "photo", existing).single()
        assertEquals("photo (3).jpg", r.newName)
        assertEquals(RenameStatus.RenamedWithSuffix, r.status)
    }

    @Test
    fun nameFreedByTheBatchCanBeReused() {
        val existing = mapOf("f" to setOf("1.jpg", "2.jpg"))
        val result = plan(listOf(item("1.jpg", 1), item("2.jpg", 2)), "{n:1:2}", existing)
        // 1.jpg -> 2.jpg (freed by item 2), 2.jpg -> 3.jpg
        assertEquals(listOf("2.jpg", "3.jpg"), result.map { it.newName })
        assertEquals(listOf(RenameStatus.Renamed, RenameStatus.Renamed), result.map { it.status })
    }

    @Test
    fun swapIsAllowed() {
        val existing = mapOf("f" to setOf("1.jpg", "2.jpg"))
        // oldest is "2.jpg" and gets number 1, the other gets 2
        val result = plan(listOf(item("1.jpg", 20), item("2.jpg", 10)), "{n}", existing)
        assertEquals(listOf("2.jpg", "1.jpg"), result.map { it.newName })
        assertEquals(listOf(RenameStatus.Renamed, RenameStatus.Renamed), result.map { it.status })
    }

    @Test
    fun caseOnlyRenameIsARename() {
        val existing = mapOf("f" to setOf("a.jpg"))
        val r = plan(listOf(item("a.jpg")), "A", existing).single()
        assertEquals("A.jpg", r.newName)
        assertEquals(RenameStatus.Renamed, r.status)
    }

    @Test
    fun unchangedItemsKeepTheirNameReserved() {
        val existing = mapOf("f" to setOf("x.jpg", "y.jpg"))
        val result = plan(listOf(item("x.jpg", 1), item("y.jpg", 2)), "x", existing)
        assertEquals(RenameStatus.Unchanged, result[0].status)
        assertEquals("x.jpg", result[0].newName)
        assertEquals("x (2).jpg", result[1].newName)
        assertEquals(RenameStatus.RenamedWithSuffix, result[1].status)
    }

    @Test
    fun resultKeepsInputOrderButNumbersByDate() {
        val result = plan(listOf(item("c.jpg", 300), item("a.jpg", 100), item("b.jpg", 200)), "p{n}")
        assertEquals(listOf("c.jpg", "a.jpg", "b.jpg"), result.map { it.key })
        assertEquals(listOf("p3.jpg", "p1.jpg", "p2.jpg"), result.map { it.newName })
    }

    @Test
    fun equalDatesAreOrderedByName() {
        val result = plan(listOf(item("b.jpg", 5), item("a.jpg", 5)), "p{n}")
        assertEquals(listOf("p2.jpg", "p1.jpg"), result.map { it.newName })
    }

    @Test
    fun invalidItemDoesNotTakeAFreedNameAwayFromReservation() {
        val existing = mapOf("f" to setOf("a.jpg", "b.jpg"))
        val result = plan(listOf(item("a.jpg", 1, album = null), item("b.jpg", 2)), "{album}", existing)
        assertEquals(RenameStatus.Invalid, result[0].status)
        assertEquals("Trip.jpg", result[1].newName)
    }
}
