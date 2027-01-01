package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.ParsedSearchQuery
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchMatchReason.Kind
import com.librestatic.lightforge.core.search.SearchRankingDebug
import com.librestatic.lightforge.feature.places.PlacePhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacePhotoHitsTest {
    private fun hit(id: Long, kind: Kind) = MediaSearchHit(
        MediaKey("external", id), MediaKind.Image, null, id, 1, false,
        SearchRankingDebug("tokio", "test", 1.0, emptyList()), reasons = listOf(SearchMatchReason(kind)),
    )

    @Test fun placePhotosFollowTheOthersAndAPhotoFoundTwiceKeepsBothReasons() {
        val merged = listOf(hit(1, Kind.Name), hit(2, Kind.Tag)).withPlaceHits(listOf(hit(3, Kind.Place), hit(2, Kind.Place)))
        assertEquals(listOf(1L, 2L, 3L), merged.map { it.key.mediaStoreId })
        assertEquals(setOf(Kind.Tag, Kind.Place), merged[1].reasons.map { it.kind }.toSet())
    }

    @Test fun theFiltersOfTheSearchApplyToPlacePhotos() {
        val photo = PlacePhoto(MediaKey("external", 1), 35.68, 139.65, 100, 1)
        fun accepts(query: ParsedSearchQuery) = query.acceptsPlacePhoto(photo)
        val tokyo = ParsedSearchQuery("tokio", listOf("tokio"))
        assertTrue(accepts(tokyo))
        assertTrue(accepts(tokyo.copy(kind = MediaKind.Image, fromMillisInclusive = 100, toMillisExclusive = 101)))
        assertFalse(accepts(tokyo.copy(kind = MediaKind.Video)))
        assertFalse(accepts(tokyo.copy(favoriteOnly = true)))
        assertFalse(accepts(tokyo.copy(toMillisExclusive = 100)))
        assertFalse(accepts(tokyo.copy(personIds = listOf("ana"))))
    }

    @Test fun aSearchThatNamesNoPlaceIsLeftAlone() {
        val hits = listOf(hit(1, Kind.Name))
        assertSame(hits, hits.withPlaceHits(emptyList()))
    }
}
