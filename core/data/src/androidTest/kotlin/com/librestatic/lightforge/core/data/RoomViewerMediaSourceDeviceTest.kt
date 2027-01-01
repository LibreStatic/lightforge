package com.librestatic.lightforge.core.data

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.TrashPagingSource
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

    @Test fun trashGridAndViewerAgreeAcrossTiesAndUnknownExpiries() = runBlocking {
        val rows = listOf(300L, null, 100L, 100L, null).mapIndexed { index, expiry ->
            media(index + 1L).copy(isTrashed = true, dateExpiresSeconds = expiry)
        }
        database.libraryDao().upsertMedia(rows + media(6))
        val grid = TrashPagingSource(database)
        val first = grid.load(PagingSource.LoadParams.Refresh(null, 1, false)) as PagingSource.LoadResult.Page
        val second = grid.load(
            PagingSource.LoadParams.Append(requireNotNull(first.nextKey), 3, false),
        ) as PagingSource.LoadResult.Page
        val third = grid.load(
            PagingSource.LoadParams.Append(requireNotNull(second.nextKey), 3, false),
        ) as PagingSource.LoadResult.Page
        val expected = listOf(3L, 4L, 1L, 2L, 5L)
        assertEquals(expected, (first.data + second.data + third.data).map { it.mediaStoreId })
        assertEquals(null, third.nextKey)
        val query = MediaQuery(trashedOnly = true, archiveMode = MediaQuery.ArchiveMode.Include)
        val anchor = requireNotNull(RoomSelectionTargetSource(database).firstMedia(query))
        assertEquals(expected.first(), anchor.key.mediaStoreId)
        assertEquals(expected.take(3), source.all(query, anchor, maxItems = 3).map { it.key.mediaStoreId })
        for (row in rows) {
            val window = source.window(query, row.toTimelineMedia(), radius = 5)
            assertEquals(expected, window.items.map { it.key.mediaStoreId })
        }
    }

    @Test fun trashSelectionContinuesAfterTheFirstRestoredBatchLeavesTheQuery() = runBlocking {
        val rows = (1L..501L).map { media(it).copy(isTrashed = true, dateExpiresSeconds = 502L - it) }
        val dao = database.libraryDao()
        dao.upsertMedia(rows + media(502))
        val targets = RoomSelectionTargetSource(database)
        val query = MediaQuery(trashedOnly = true, archiveMode = MediaQuery.ArchiveMode.Include)
        val first = targets.page(query, null, 500)
        assertEquals((1L..500L).toList(), first.map { it.key.mediaStoreId })
        dao.upsertMedia(rows.take(500).map { it.copy(isTrashed = false) })
        assertEquals(1L, targets.count(query))
        assertEquals(listOf(501L), targets.page(query, first.last().key, 500).map { it.key.mediaStoreId })
    }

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

    @Test fun viewerAnchorUsesCurrentWhenItStillBelongsToTheQuery() = runBlocking {
        database.libraryDao().upsertMedia((1L..420L).map(::media))
        val query = MediaQuery(
            scope = MediaQuery.Scope.PhysicalAlbum("external_primary", 10),
            kindFilter = MediaQuery.KindFilter.Images,
        )
        val current = timeline(5)
        assertTrue(source.contains(query, current))
        assertFalse(source.contains(query, timeline(999)))
        assertFalse(
            source.contains(
                query.copy(scope = MediaQuery.Scope.PhysicalAlbum("external_primary", 99)),
                current,
            ),
        )

        val items = source.all(query, current, maxItems = 7)

        assertEquals((11L downTo 5L).toList(), items.map { it.key.mediaStoreId })
    }

    @Test fun queryAllExclusionsAreSkippedBeforeReducedLimitAndKeepViewerOrder() = runBlocking {
        database.libraryDao().upsertMedia((1L..1_020L).map(::media))
        val selection = RoomSelectionTargetSource(database)
        val base = MediaQuery(
            scope = MediaQuery.Scope.PhysicalAlbum("external_primary", 10),
            kindFilter = MediaQuery.KindFilter.Images,
        )
        val cases = listOf(
            MediaQuery.Sort.NewestFirst to (1_020L downTo 21L).toList(),
            MediaQuery.Sort.OldestFirst to (1L..1_000L).toList(),
        )
        for ((sort, excludedIds) in cases) {
            val query = base.copy(sort = sort)
            val exclusions = excludedIds.map { MediaKey("external_primary", it) }.toSet()
            val anchor = requireNotNull(selection.firstMedia(query))
            assertTrue(anchor.key in exclusions)

            val items = source.all(query, anchor, maxItems = 7, exclusions = exclusions)

            val expected = if (sort == MediaQuery.Sort.NewestFirst) {
                (20L downTo 14L).toList()
            } else {
                (1_001L..1_007L).toList()
            }
            assertEquals(expected, items.map { it.key.mediaStoreId })
            assertTrue(items.none { it.key in exclusions })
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
