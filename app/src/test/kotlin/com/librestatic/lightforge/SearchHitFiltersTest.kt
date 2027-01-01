package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.SearchQueryParser
import com.librestatic.lightforge.core.search.SearchRankingDebug
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHitFiltersTest {
    private val parser = SearchQueryParser(ZoneOffset.UTC)
    private val august = LocalDate.of(2025, 8, 10).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun hit(id: Long, favorite: Boolean = false, kind: MediaKind = MediaKind.Image, time: Long = august + id) =
        MediaSearchHit(
            key = MediaKey("external_primary", id), kind = kind, displayName = "$id.jpg", timelineSortMillis = time,
            generationModified = 1, favorite = favorite, debug = SearchRankingDebug("", "test", 1.0, emptyList()),
        )

    @Test fun `favorite, type and date filters drop results found outside the index`() {
        val parsed = parser.parse("playa favoritos type:photo fecha:2025-08")
        val hits = listOf(
            hit(1, favorite = true),
            hit(2),
            hit(3, favorite = true, kind = MediaKind.Video),
            hit(4, favorite = true, time = 0),
        )

        assertEquals(listOf(1L), hits.filter(parsed::acceptsHit).map { it.key.mediaStoreId })
    }

    @Test fun `a person search lists the photos of everyone named that pass the filters`() = runBlocking<Unit> {
        val photos = mapOf(
            "a" to listOf(hit(1, favorite = true), hit(2), hit(3, favorite = true)),
            "b" to listOf(hit(3, favorite = true), hit(1, favorite = true)),
        )
        suspend fun found(query: String) =
            personSearchHits(parser.parse(query)) { photos.getValue(it) }.map { it.key.mediaStoreId }

        assertEquals(listOf(3L, 2L, 1L), found("person:a"))
        assertEquals(listOf(3L, 1L), found("person:a favorites"))
        assertEquals(listOf(3L, 1L), found("person:a person:b"))
    }
}
