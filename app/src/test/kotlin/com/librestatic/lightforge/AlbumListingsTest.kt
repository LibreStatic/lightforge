package com.librestatic.lightforge

import androidx.paging.PagingData
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.TimelineDayBucket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumListingsTest {
    private val a = request(1)
    private val b = request(2)

    private fun request(bucket: Long, sort: AlbumSort = AlbumSort.NewestFirst) =
        AlbumRequest(AlbumKey.Physical("external_primary", bucket), AlbumMediaFilter.All, sort)

    /** Albums that are read when the test says so; [stopped] are the readings that were given up. */
    private class Library(scope: CoroutineScope) {
        val read = MutableStateFlow(emptySet<AlbumRequest>())
        val days = MutableStateFlow(emptySet<AlbumRequest>())
        val stopped = mutableListOf<AlbumRequest>()
        val listings = AlbumListings<String>(
            scope,
            media = { request, _ ->
                flow {
                    read.first { request in it }
                    emit(PagingData.from(listOf(request.toString())))
                    awaitCancellation()
                }.onCompletion { stopped += request }
            },
            days = { request ->
                flow {
                    days.first { request in it }
                    emit(emptyList<TimelineDayBucket>())
                }
            },
        )
    }

    private fun run(block: suspend (Library) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            withTimeout(10_000) { block(Library(scope)) }
        } finally {
            scope.cancel()
        }
    }

    @Test fun anotherAlbumTakesThePlaceOfTheLastOneBeforeItIsRead() = run { library ->
        library.read.value = setOf(a)
        library.days.value = setOf(a)
        library.listings.show(a)
        val first = library.listings.current.value!!
        first.pages.first()
        first.days.filterNotNull().first()

        library.listings.show(b)
        val second = library.listings.current.value!!
        // Nothing of the first one is left while the second is still being read.
        assertEquals(b, second.request)
        assertNull(withTimeoutOrNull(100) { second.pages.first() })
        assertNull(second.days.value)
        assertTrue(a in library.stopped)

        library.read.value = setOf(a, b)
        library.days.value = setOf(a, b)
        second.pages.first()
        assertEquals(emptyList<TimelineDayBucket>(), second.days.filterNotNull().first())
    }

    @Test fun whatWasKeptShowsAtOnceAndTheReadingTakesItsPlace() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val kept = PagingData.from(listOf("kept"))
        val fresh = PagingData.from(listOf("read"))
        val day = TimelineDayBucket(1, 1)
        val update = MutableStateFlow(false)
        val listings = AlbumListings<String>(
            scope,
            media = { _, _ -> flow { update.first { it }; emit(fresh) } },
            days = { flow { update.first { it }; emit(listOf(day.copy(count = 2))) } },
            saved = { request -> if (request == a) AlbumSaved(kept, listOf(day)) else null },
        )
        try {
            withTimeout(10_000) {
                listings.show(a)
                val listing = listings.current.value!!
                assertSame(kept, listing.pages.first())
                assertEquals(listOf(day), listing.days.value)
                update.value = true
                assertSame(fresh, listing.pages.first { it !== kept })
                assertEquals(2, listing.days.filterNotNull().first { it.single().count == 2 }.single().count)
                // What one folder kept is never shown for another.
                update.value = false
                listings.show(b)
                assertNull(withTimeoutOrNull(100) { listings.current.value!!.pages.first() })
                assertNull(listings.current.value!!.days.value)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test fun anotherOrderIsAnotherListingAndOpeningAgainStartsOver() = run { library ->
        library.listings.show(a)
        val first = library.listings.current.value!!
        library.listings.show(a)
        assertSame(first, library.listings.current.value)
        library.listings.show(a, reopen = true)
        assertNotEquals(first.opening, library.listings.current.value!!.opening)
        library.listings.show(request(1, AlbumSort.NameAscending))
        assertEquals(AlbumSort.NameAscending, library.listings.current.value!!.request.sort)
    }

    @Test fun thePhotosWaitForTheirDatesAndForTheRightListing() {
        assertFalse(albumListingReady(matches = false, daysRead = true, count = 60, reading = false))
        assertFalse(albumListingReady(matches = true, daysRead = false, count = 60, reading = false))
        assertFalse(albumListingReady(matches = true, daysRead = true, count = 0, reading = true))
        assertTrue(albumListingReady(matches = true, daysRead = true, count = 60, reading = true))
        assertTrue(albumListingReady(matches = true, daysRead = true, count = 0, reading = false))
    }
}
