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
    fun rulesAreValid() {
        smartAlbumTemplates(SmartAlbumPersonOption("c", "v1", "Ana")).forEach {
            assertTrue(it.rule.normalized().zoneId.isNotBlank())
        }
    }
}
