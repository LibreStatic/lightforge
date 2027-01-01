package com.librestatic.lightforge.core.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaLabelEntity
import com.librestatic.lightforge.core.database.MediaOcrEntity
import com.librestatic.lightforge.core.database.LabelSuppressionEntity
import com.librestatic.lightforge.core.database.DuplicateHashEntity
import com.librestatic.lightforge.core.database.SimilarityFeatureEntity
import com.librestatic.lightforge.core.database.VirtualAlbumEntity
import com.librestatic.lightforge.core.database.VirtualAlbumMediaEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.selection.MediaQuery
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomSelectionTargetSourceDeviceTest {
    private lateinit var database: GalleryDatabase
    private lateinit var source: RoomSelectionTargetSource

    @Before fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GalleryDatabase::class.java,
        ).build()
        source = RoomSelectionTargetSource(database)
    }

    @After fun tearDown() = database.close()

    @Test fun pagesByCompositeIdentityAndAppliesTypedFilters() = runBlocking {
        database.libraryDao().upsertMedia(
            listOf(
                media("external_primary", 2, MediaKind.Image, favorite = true),
                media("external_primary", 3, MediaKind.Video, favorite = true),
                media("sd-card", 1, MediaKind.Image, favorite = false),
                media("sd-card", 4, MediaKind.Image, favorite = true, trashed = true),
            ),
        )
        val query = MediaQuery(favoriteOnly = true)

        assertEquals(2, source.count(query))
        val first = source.page(query, null, 1)
        val second = source.page(query, first.single().key, 1)

        assertEquals(listOf(MediaKey("external_primary", 2)), first.map { it.key })
        assertEquals(listOf(MediaKey("external_primary", 3)), second.map { it.key })
        assertEquals(MediaKind.Video, second.single().kind)
        assertEquals(1, source.count(MediaQuery(trashedOnly = true)))
    }

    @Test fun virtualAlbumScopeReturnsOnlyMembershipRows() = runBlocking {
        val dao = database.libraryDao()
        dao.upsertMedia(listOf(media("external_primary", 7, MediaKind.Image), media("sd", 8, MediaKind.Video)))
        val albumId = dao.insertVirtualAlbum(VirtualAlbumEntity(name = "Trip", normalizedName = "trip", createdAtMillis = 1, updatedAtMillis = 1))
        dao.addVirtualAlbumMedia(listOf(VirtualAlbumMediaEntity(albumId, "sd", 8, 1)))

        val query = MediaQuery(scope = MediaQuery.Scope.VirtualAlbum(albumId))
        assertEquals(listOf(MediaKey("sd", 8)), source.page(query, null, 500).map { it.key })
        assertEquals(1, source.count(query))
    }

    @Test fun searchRebuildSourceUsesCompositeKeysetAndExcludesRevokedOrTrashedRows() = runBlocking {
        val dao = database.libraryDao()
        dao.upsertMedia(
            listOf(
                media("external_primary", 2, MediaKind.Image),
                media("sd", 1, MediaKind.Video),
                media("sd", 2, MediaKind.Image, trashed = true),
                media("sd", 3, MediaKind.Image).copy(isAccessible = false),
            ),
        )
        dao.upsertLabels(
            listOf(
                MediaLabelEntity("external_primary", 2, "beach", "Beach", .9f, "mlkit-image-labeling-17.0.9-default"),
                MediaLabelEntity("external_primary", 2, "dog", "Dog", .8f, "mlkit-image-labeling-17.0.9-default"),
            ),
        )
        dao.suppressLabel(LabelSuppressionEntity("dog", 1))
        dao.upsertOcr(
            MediaOcrEntity(
                "external_primary", 2, 1, "mlkit-text-recognition-16.0.1-latin",
                "FACTURA 123", "factura 123", "[]", 1,
            ),
        )
        val source = RoomSearchDocumentSource(database)

        val first = source.page(null, 1)
        val second = source.page(first.single().key, 1)
        val terminal = source.page(second.single().key, 1)

        assertEquals(listOf(MediaKey("external_primary", 2)), first.map { it.key })
        assertEquals(listOf("beach"), first.single().canonicalLabels)
        assertEquals("FACTURA 123", first.single().ocrText)
        assertEquals(17_009, first.single().labelModelVersion)
        assertEquals(16_001, first.single().ocrModelVersion)
        assertEquals(listOf(MediaKey("sd", 1)), second.map { it.key })
        assertEquals(MediaKind.Video, second.single().kind)
        assertTrue(terminal.isEmpty())
    }

    @Test fun cleanupScopesStreamTypedTargetsWithoutMaterializingIds() = runBlocking {
        val dao = database.libraryDao()
        dao.upsertMedia(
            listOf(
                media("external_primary", 20, MediaKind.Video).copy(sizeBytes = 200L * 1_024 * 1_024),
                media("external_primary", 21, MediaKind.Image).copy(bucketDisplayName = "Screenshots"),
                media("external_primary", 22, MediaKind.Image),
                media("external_primary", 23, MediaKind.Image).copy(sizeBytes = 1_000),
                media("external_primary", 24, MediaKind.Image).copy(sizeBytes = 1_000),
            ),
        )
        dao.upsertSimilarityFeature(
            SimilarityFeatureEntity(
                "external_primary", 22, 1, "phash64-rgb48-v1", 0, ByteArray(48),
                0, 0, 0, 0, 5f, 1,
            ),
        )
        val sha = "a".repeat(64)
        dao.upsertDuplicateHashes(listOf(23L, 24L).map { id ->
            DuplicateHashEntity("external_primary", id, 1, 1_000, "sha256-sampled-v1", "sample", sha, 1)
        })

        assertEquals(1, source.count(MediaQuery(scope = MediaQuery.Scope.LargeVideos(100L * 1_024 * 1_024))))
        assertEquals(1, source.count(MediaQuery(scope = MediaQuery.Scope.Screenshots)))
        assertEquals(
            listOf(MediaKey("external_primary", 22)),
            source.page(
                MediaQuery(scope = MediaQuery.Scope.BlurryCandidates(20f, "phash64-rgb48-v1")),
                null,
                500,
            ).map { it.key },
        )
        assertEquals(
            2,
            source.count(MediaQuery(scope = MediaQuery.Scope.ExactDuplicateGroup(sha, 1_000, "sha256-sampled-v1"))),
        )
    }

    @Test fun memoryLimitCountsOnlyAvailablePhotosInTimelineOrder() = runBlocking {
        val volume = "external_primary"
        database.libraryDao().upsertMedia(listOf(
            media(volume, 1, MediaKind.Video),
            media(volume, 2, MediaKind.Image, trashed = true),
            media(volume, 3, MediaKind.Image).copy(timelineSortMillis = 9),
            media(volume, 4, MediaKind.Image),
            media(volume, 5, MediaKind.Image),
            media(volume, 6, MediaKind.Image).copy(timelineSortMillis = 10),
            media(volume, 7, MediaKind.Image),
        ))
        database.memoryExclusionDao().insertDate(
            com.librestatic.lightforge.core.database.MemoryDateExclusionEntity("hidden", 0, 0, "UTC", 7, 8, 1),
        )
        val day = MediaQuery(fromTimelineMillisInclusive = 1, toTimelineMillisExclusive = 10)
        assertEquals(listOf(3L, 5L), source.memoryKeys(day, 2).map { it.mediaStoreId })
        assertEquals(listOf(4L, 5L), source.memoryKeys(day.copy(sort = MediaQuery.Sort.OldestFirst), 2).map { it.mediaStoreId })
        assertTrue(source.memoryKeys(day.copy(kindFilter = MediaQuery.KindFilter.Videos), 2).isEmpty())
    }

    @Test fun searchSuggestionsAndFiltersUpdateWhenSourcesAreArchived() = runBlocking {
        val volume = "external_primary"
        val dao = database.libraryDao()
        val photo = media(volume, 1, MediaKind.Image).copy(
            displayName = "selfie.dng", mimeType = "image/x-adobe-dng", bucketDisplayName = "Selfies",
        )
        dao.upsertMedia(listOf(photo, media(volume, 2, MediaKind.Video)))
        database.documentDao().put(com.librestatic.lightforge.core.database.DocumentAnnotationEntity(volume, 1, "Note", 1))
        val ids = listOf(1L, 2L)
        val suggestions = SearchSuggestionsRepository(database).suggestions(
            kotlinx.coroutines.flow.flowOf(emptyList()), kotlinx.coroutines.flow.flowOf(false),
        ) { _, _ -> error("No location permission") }
        val changes = kotlinx.coroutines.channels.Channel<Set<String>>(2)
        val job = launch { suggestions.collect { result -> changes.send(result.types.map { it.kind.name }.toSet()) } }
        try {
            withTimeout(15_000) {
                assertEquals(setOf("Raw", "Selfies", "Camera", "Videos", "Documents"), changes.receive())
                assertEquals(listOf(1L), database.rawMediaIds(volume, ids))
                assertEquals(listOf(1L), dao.idsInSelfieFolders(volume, ids))
                dao.upsertArchived(com.librestatic.lightforge.core.database.ArchivedMediaEntity(volume, 1, 1))
                assertEquals(setOf("Camera", "Videos"), changes.receive())
                assertTrue(database.rawMediaIds(volume, ids).isEmpty())
                assertTrue(dao.idsInSelfieFolders(volume, ids).isEmpty())
                assertTrue(LibraryTypeSearchCursor(dao, "type:raw", true, false, null).nextPage().hits.isEmpty())
                assertEquals(1L, dao.searchTypeCounts().camera)
            }
        } finally {
            job.cancel()
        }
    }

    private fun media(
        volume: String,
        id: Long,
        kind: MediaKind,
        favorite: Boolean = false,
        trashed: Boolean = false,
    ) = MediaItemEntity(
        volumeName = volume, mediaStoreId = id, mediaType = if (kind == MediaKind.Video) 3 else 1,
        mimeType = if (kind == MediaKind.Video) "video/mp4" else "image/jpeg", displayName = "$id",
        sizeBytes = 1, width = 1, height = 1, durationMillis = 0, orientationDegrees = 0,
        dateTakenMillis = 1, dateAddedSeconds = 1, dateModifiedSeconds = 1, timelineSortMillis = id,
        generationAdded = 1, generationModified = 1, bucketId = 10, bucketDisplayName = "Camera",
        relativePath = "DCIM/Camera/", isFavorite = favorite, isTrashed = trashed,
        isAccessible = true, lastSeenScanId = 1,
    )
}
