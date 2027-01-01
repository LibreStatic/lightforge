package com.librestatic.lightforge

import com.librestatic.lightforge.core.data.withoutHidden
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumCountsTest {
    private val trip = AlbumKey.Physical("external_primary", 1)
    private val best = AlbumKey.Virtual(1)

    private fun album(key: AlbumKey, items: Long) = AlbumSummary(
        key = key, name = "Album", itemCount = items, latestSortMillis = 0, cover = null, availability = AlbumAvailability.Available,
    )

    @Test fun pickingTheOpenAlbumAgainKeepsItsLiveCount() {
        // The card still said 200 and the count, already sent once, would not be sent again.
        assertEquals(0L, album(trip, 200).withLiveCount(LiveAlbumCount(trip, 0)).itemCount)
    }

    @Test fun anotherAlbumKeepsTheCountItCameWith() {
        assertEquals(12L, album(best, 12).withLiveCount(LiveAlbumCount(trip, 0)).itemCount)
        assertEquals(12L, album(best, 12).withLiveCount(null).itemCount)
    }

    @Test fun theOpenAlbumIsFollowedAndAClosedOneIsNot() = runBlocking {
        val counts = openAlbumCounts(flowOf(trip, null, best)) { if (it == trip) flowOf(200L) else flowOf(3L) }.toList()
        assertEquals(LiveAlbumCount(best, 3), counts.last())
    }

    @Test fun aCardNeverGoesBelowZero() {
        assertEquals(0L, album(trip, 1).withoutHidden(mapOf(trip to 2L)).itemCount)
        assertEquals(5L, album(best, 5).withoutHidden(mapOf(trip to 2L)).itemCount)
    }
}
