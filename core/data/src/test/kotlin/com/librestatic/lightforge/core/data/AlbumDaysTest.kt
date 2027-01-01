package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumPagingSource
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.AlbumTarget
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The dates among the photos of an album have to count what its grid shows, in the same order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlbumDaysTest {
    private val volume = "external_primary"
    private val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java).build()
    private val album = AlbumTarget.Physical(volume, 5)

    @After
    fun close() = database.close()

    private fun at(day: String, hour: Int) =
        LocalDate.parse(day).atTime(hour, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun row(id: Long, taken: Long, changed: Long = taken, type: Int = 1, bucket: Long = 5, trashed: Boolean = false) = MediaItemEntity(
        volumeName = volume, mediaStoreId = id, mediaType = type, mimeType = "image/jpeg", displayName = "$id.jpg",
        sizeBytes = 1, width = 4, height = 4, durationMillis = 0, orientationDegrees = 0, dateTakenMillis = taken,
        dateAddedSeconds = 1, dateModifiedSeconds = changed / 1_000, timelineSortMillis = taken, generationAdded = 1,
        generationModified = 1, bucketId = bucket, bucketDisplayName = "Trip", relativePath = "DCIM/Trip/", isFavorite = false,
        isTrashed = trashed, isAccessible = true, lastSeenScanId = 0, needsProbe = false,
    )

    private fun days(sort: AlbumSort, filter: AlbumMediaFilter = AlbumMediaFilter.All) = runBlocking {
        val counts = AlbumDays.counts(AlbumPagingSource.query(album, filter, sort), sort) ?: return@runBlocking null
        database.libraryDao().albumDayCounts(counts).first().map { it.day to it.count }
    }

    private fun fill() = runBlocking {
        database.libraryDao().upsertMediaRows(
            listOf(
                row(1, at("2024-03-01", 0)),
                row(2, at("2024-03-01", 23), changed = at("2025-01-01", 12)),
                row(3, at("2024-03-02", 0), type = 3),
                row(4, at("2023-12-31", 23)),
                row(5, at("2024-03-02", 12), bucket = 6),
                row(6, at("2024-03-02", 12), trashed = true),
            ),
        )
    }

    @Test
    fun eachDayHasWhatTheAlbumShows() {
        fill()
        assertEquals(listOf("2024-03-02" to 1, "2024-03-01" to 2, "2023-12-31" to 1), days(AlbumSort.NewestFirst))
        assertEquals(listOf("2023-12-31" to 1, "2024-03-01" to 2, "2024-03-02" to 1), days(AlbumSort.OldestFirst))
        assertEquals(listOf("2024-03-01" to 2, "2023-12-31" to 1), days(AlbumSort.NewestFirst, AlbumMediaFilter.Images))
        assertEquals("2025-01-01" to 1, days(AlbumSort.ModifiedNewest)?.first())
    }

    @Test
    fun anOrderWithoutDatesHasNone() {
        assertNull(days(AlbumSort.NameAscending))
        assertNull(days(AlbumSort.Random))
    }

    @Test
    fun aTitleFindsItsPhotosWhereverTheyAre() {
        fill()
        val list = AlbumPagingSource.query(album, AlbumMediaFilter.All, AlbumSort.NewestFirst)
        val rows = runBlocking { database.libraryDao().albumRows(AlbumDays.rows(list, 1..2)) }
        assertEquals(listOf(2L, 1L), rows.map { it.mediaStoreId })
    }
}
