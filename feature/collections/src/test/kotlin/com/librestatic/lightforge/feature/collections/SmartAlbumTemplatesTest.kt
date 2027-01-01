package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.data.SmartAlbumRule
import com.librestatic.lightforge.core.data.SmartMediaKind
import com.librestatic.lightforge.core.database.SmartAlbumPersonOption
import org.junit.Assert.*
import org.junit.Test

class SmartAlbumTemplatesTest {
    @Test
    fun withoutPersonOffersFavoritesLast() {
        val list = smartAlbumTemplates(null)
        assertEquals(
            listOf("screenshots-this-month", "videos-over-minute", "raw-photos", "favorites"),
            list.map { it.id },
        )
        assertTrue(list.last().rule.favoritesOnly)
        assertEquals(SmartMediaKind.Screenshot, list[0].rule.mediaKind)
        assertTrue(list[0].rule.thisMonth)
        assertEquals(60_000L, list[1].rule.minDurationMillis)
        assertEquals(SmartMediaKind.Raw, list[2].rule.mediaKind)
    }

    @Test
    fun unnamedPersonFallsBackToFavorites() {
        val list = smartAlbumTemplates(SmartAlbumPersonOption("c", "v1", "  "))
        assertEquals("favorites", list.last().id)
        assertNull(list.last().nameArg)
    }

    @Test
    fun namedPersonBecomesFourthTemplateWithTruncatedName() {
        val long = "A".repeat(200)
        val last = smartAlbumTemplates(SmartAlbumPersonOption("c", "v1", long)).last()
        assertEquals("c", last.rule.personClusterId)
        assertEquals("v1", last.rule.personAlgorithmVersion)
        assertEquals(SmartTemplateMaxPersonName, last.nameArg!!.length)
        // "Photos of " style prefixes stay well inside the 80 character album-name limit.
        SmartAlbumRule.normalizeName("Fotos de ${last.nameArg}")
    }

    @Test
    fun personNameDoesNotSplitSurrogatePairAtLimit() {
        val name = "A".repeat(39) + "😀"
        val arg = smartAlbumTemplates(SmartAlbumPersonOption("c", "v1", name)).last().nameArg!!
        assertEquals("A".repeat(39), arg)
        assertEquals(39, arg.length)
        assertTrue(arg.none { it.isHighSurrogate() || it.isLowSurrogate() })
        SmartAlbumRule.normalizeName("Fotos de $arg")
    }

    @Test
    fun longPersonNameUsesUtf16BudgetWithoutSplittingPairs() {
        val name = "A".repeat(38) + "😀".repeat(50)
        val arg = smartAlbumTemplates(SmartAlbumPersonOption("c", "v1", name)).last().nameArg!!
        assertEquals(SmartTemplateMaxPersonName, arg.length)
        assertEquals("A".repeat(38) + "😀", arg)
    }

    @Test
    fun longFullAlbumNameStaysWithinUtf16Limit() {
        val long = "A".repeat(79) + "😀" + "B".repeat(50)
        val truncated = truncateUtf16(long, SmartAlbumMaxNameLength)
        assertEquals("A".repeat(79), truncated)
        assertEquals(79, truncated.length)
        assertTrue(truncated.none { it.isHighSurrogate() || it.isLowSurrogate() })
        SmartAlbumRule.normalizeName(truncated)
        val ascii = truncateUtf16("A".repeat(120), SmartAlbumMaxNameLength)
        assertEquals(SmartAlbumMaxNameLength, ascii.length)
    }

    @Test
    fun fullAlbumNameKeepsSurrogatePairWhenItFits() {
        val fits = truncateUtf16("A".repeat(78) + "😀" + "B", SmartAlbumMaxNameLength)
        assertEquals("A".repeat(78) + "😀", fits)
        assertEquals(SmartAlbumMaxNameLength, fits.length)
    }

    @Test
    fun rulesAreValid() {
        smartAlbumTemplates(SmartAlbumPersonOption("c", "v1", "Ana")).forEach {
            assertTrue(it.rule.normalized().zoneId.isNotBlank())
        }
    }
}
