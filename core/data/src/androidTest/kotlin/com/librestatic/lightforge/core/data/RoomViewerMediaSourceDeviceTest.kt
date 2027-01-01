package com.librestatic.lightforge.core.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.selection.MediaQuery
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomViewerMediaSourceDeviceTest {
    private lateinit var database: GalleryDatabase
    private lateinit var source: RoomViewerMediaSource

    @Before fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GalleryDatabase::class.java,
        ).build()
        source = RoomViewerMediaSource(database)
    }

    @After fun tearDown() = database.close()

    @Test fun timelineWindowKeepsSourceOrderAndSignalsBothBoundaries() = runBlocking {
        database.libraryDao().upsertMedia((1L..7L).map(::media))
        val window = source.window(MediaQuery(), timeline(4), radius = 2)

        assertEquals(listOf(6L, 5L, 4L, 3L, 2L), window.items.map { it.key.mediaStoreId })
        assertTrue(window.hasPrevious)
        assertTrue(window.hasNext)
    }

    @Test fun oldestTimelineWindowKeepsSourceOrderAndNearestNeighbors() = runBlocking {
        database.libraryDao().upsertMedia((1L..7L).map(::media))
        val window = source.window(
            MediaQuery(sort = MediaQuery.Sort.OldestFirst),
            timeline(4),
            radius = 2,
        )

        assertEquals(listOf(2L, 3L, 4L, 5L, 6L), window.items.map { it.key.mediaStoreId })
        assertTrue(window.hasPrevious)
        assertTrue(window.hasNext)
    }

    @Test fun oldestAlbumWindowAppliesScopeAndKindFilter() = runBlocking {
        database.libraryDao().upsertMedia(
            listOf(
                media(1),
                media(2).copy(mediaType = 3, mimeType = "video/mp4"),
                media(3),
                media(4).copy(bucketId = 99),
            ),
        )
        val query = MediaQuery(
            scope = MediaQuery.Scope.PhysicalAlbum("external_primary", 10),
            kindFilter = MediaQuery.KindFilter.Images,
            sort = MediaQuery.Sort.OldestFirst,
        )
        val window = source.window(query, timeline(3), radius = 5)

        assertEquals(listOf(1L, 3L), window.items.map { it.key.mediaStoreId })
        assertFalse(window.hasPrevious)
        assertFalse(window.hasNext)
    }

    @Test fun cleanupScreenshotsWindowPagesOnlyThatList() = runBlocking {
        database.libraryDao().upsertMedia(
            listOf(
                media(1).copy(displayName = "Screenshot_1.png"),
                media(2),
                media(3).copy(displayName = "Screenshot_3.png"),
                media(4).copy(displayName = "Screenshot_4.png"),
            ),
        )
        val query = MediaQuery(scope = MediaQuery.Scope.Screenshots, kindFilter = MediaQuery.KindFilter.Images)
        val window = source.window(query, timeline(3), radius = 5)

        assertEquals(listOf(4L, 3L, 1L), window.items.map { it.key.mediaStoreId })
    }

    @Test fun albumAllWalksEveryWindowInViewerOrderAndFirstMediaStartsIt() = runBlocking {
        database.libraryDao().upsertMedia((1L..410L).map(::media) + media(999).copy(bucketId = 99))
        val selection = RoomSelectionTargetSource(database)
        val base = MediaQuery(
            scope = MediaQuery.Scope.PhysicalAlbum("external_primary", 10),
            kindFilter = MediaQuery.KindFilter.Images,
        )
        val cases = listOf(
            MediaQuery.Sort.NewestFirst to (410L downTo 1L).toList(),
            MediaQuery.Sort.OldestFirst to (1L..410L).toList(),
        )
        for ((sort, expected) in cases) {
            val query = base.copy(sort = sort)
            val all = source.all(query, timeline(205))

            assertEquals(expected, all.map { it.key.mediaStoreId })
            assertEquals(expected.size, all.map { it.key }.toSet().size)
            val first = requireNotNull(selection.firstMedia(query))
            assertEquals(MediaKey("external_primary", expected.first()), first.key)
            assertEquals(expected.take(207), source.all(query, first, maxItems = 207).map { it.key.mediaStoreId })
        }
    }

    private fun timeline(id: Long) = TimelineMedia(
        MediaKey("external_primary", id), MediaKind.Image, 1, id, 1, 1, 0,
    )

    private fun media(id: Long) = MediaItemEntity(
        volumeName = "external_primary", mediaStoreId = id, mediaType = 1,
        mimeType = "image/jpeg", displayName = "$id", sizeBytes = 1, width = 1, height = 1,
        durationMillis = 0, orientationDegrees = 0, dateTakenMillis = id,
        dateAddedSeconds = id, dateModifiedSeconds = id, timelineSortMillis = id,
        generationAdded = 1, generationModified = 1, bucketId = 10,
        bucketDisplayName = "Camera", relativePath = "DCIM/Camera/", isFavorite = false,
        isTrashed = false, isAccessible = true, lastSeenScanId = 1,
    )
}
