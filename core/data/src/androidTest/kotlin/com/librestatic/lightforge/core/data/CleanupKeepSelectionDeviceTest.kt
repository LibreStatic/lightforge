package com.librestatic.lightforge.core.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.database.ArchivedMediaEntity
import com.librestatic.lightforge.core.database.CleanupKeepChoiceEntity
import com.librestatic.lightforge.core.database.DuplicateHashEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.LibraryDao
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.SimilarityFeatureEntity
import com.librestatic.lightforge.core.selection.MediaQuery
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CleanupKeepSelectionDeviceTest {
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

    @Test fun keepChoiceOutsideThirtyItemPreviewRoundTripsAndStaysInDuplicateGroup() = runBlocking {
        val dao = database.libraryDao()
        val rows = seedExactDuplicateGroup(dao)
        val preview = dao.exactDuplicateMembers(HASH_VERSION, SHA, SIZE_BYTES, null, Long.MIN_VALUE, PREVIEW_LIMIT)
        assertEquals(PREVIEW_LIMIT, preview.size)
        assertEquals((1L..PREVIEW_LIMIT).toList(), preview.map { it.mediaStoreId })
        assertFalse(preview.any { it.mediaStoreId == CHOSEN_ID })

        storeAndReadChoice(dao)
        val chosen = requireNotNull(dao.media(VOLUME, CHOSEN_ID))
        assertEquals(rows.last(), chosen)
        assertTrue(source.contains(duplicateQuery(), chosen.toTimelineMedia()))
    }

    @Test fun rankingAndTrashTargetsExcludeArchivedCopiesAndHonorTheSavedChoice() = runBlocking {
        val dao = database.libraryDao()
        val rows = seedExactDuplicateGroup(dao)
        dao.upsertMedia(listOf(rows.first().copy(isFavorite = true)))
        assertEquals(1L, dao.exactDuplicateGroups(HASH_VERSION, null, null, 1).single().recommendedMediaStoreId)
        dao.upsertArchived(ArchivedMediaEntity(VOLUME, 1, 1))
        storeAndReadChoice(dao)
        val keep = dao.cleanupKeepChoices().single()
        val group = dao.exactDuplicateGroups(HASH_VERSION, null, null, 1).single()
        assertEquals(30L, group.memberCount)
        assertEquals(CHOSEN_ID, group.recommendedMediaStoreId)
        val targets = RoomSelectionTargetSource(database).page(duplicateQuery(), null, 500)
            .filterNot { it.key.volumeName == keep.volumeName && it.key.mediaStoreId == keep.mediaStoreId }
        assertEquals((2L until CHOSEN_ID).toList(), targets.map { it.key.mediaStoreId })
    }

    @Test fun chosenCopyInTrashIsRejectedFromDuplicateGroup() = runBlocking {
        val dao = database.libraryDao()
        seedExactDuplicateGroup(dao)
        storeAndReadChoice(dao)
        val chosen = requireNotNull(dao.media(VOLUME, CHOSEN_ID))
        assertTrue(source.contains(duplicateQuery(), chosen.toTimelineMedia()))

        dao.upsertMedia(listOf(chosen.copy(isTrashed = true)))
        val trashed = requireNotNull(dao.media(VOLUME, CHOSEN_ID))
        assertFalse(source.contains(duplicateQuery(), trashed.toTimelineMedia()))
    }

    @Test fun chosenCopyWithChangedGenerationIsRejectedFromDuplicateGroup() = runBlocking {
        val dao = database.libraryDao()
        seedExactDuplicateGroup(dao)
        storeAndReadChoice(dao)
        val chosen = requireNotNull(dao.media(VOLUME, CHOSEN_ID))
        assertTrue(source.contains(duplicateQuery(), chosen.toTimelineMedia()))

        dao.upsertMedia(listOf(chosen.copy(generationModified = chosen.generationModified + 1)))
        val regenerated = requireNotNull(dao.media(VOLUME, CHOSEN_ID))
        assertFalse(source.contains(duplicateQuery(), regenerated.toTimelineMedia()))
    }

    @Test fun blurryCountAndBytesBothIgnoreVideos() = runBlocking {
        val dao = database.libraryDao()
        dao.upsertMedia(listOf(media(1), media(2).copy(mediaType = 3, mimeType = "video/mp4")))
        dao.upsertSimilarityFeatures((1L..2L).map { id ->
            SimilarityFeatureEntity(VOLUME, id, 1, "test", 0, byteArrayOf(), 0, 0, 0, 0, 1f, 1)
        })
        val summary = dao.cleanupSummaryFlow(HASH_VERSION, "test", 100L, 20f).first()
        assertEquals(1L, summary.blurryCandidateCount)
        assertEquals(SIZE_BYTES, summary.blurryBytes)
    }

    private suspend fun seedExactDuplicateGroup(dao: LibraryDao): List<MediaItemEntity> {
        val rows = (1L..MEMBER_COUNT).map(::media)
        dao.upsertMedia(rows)
        dao.upsertDuplicateHashes(
            rows.map { row ->
                DuplicateHashEntity(
                    volumeName = row.volumeName,
                    mediaStoreId = row.mediaStoreId,
                    generationModified = row.generationModified,
                    sizeBytes = SIZE_BYTES,
                    hashVersion = HASH_VERSION,
                    sampleSha256 = "sample",
                    sha256 = SHA,
                    updatedAtMillis = 1,
                )
            },
        )
        return rows
    }

    private suspend fun storeAndReadChoice(dao: LibraryDao) {
        val choice = CleanupKeepChoiceEntity(
            groupId = GROUP_ID,
            volumeName = VOLUME,
            mediaStoreId = CHOSEN_ID,
        )
        dao.upsertCleanupKeepChoice(choice)
        assertEquals(listOf(choice), dao.cleanupKeepChoices())
    }

    private fun duplicateQuery() = MediaQuery(
        scope = MediaQuery.Scope.ExactDuplicateGroup(SHA, SIZE_BYTES, HASH_VERSION),
    )

    private fun media(id: Long) = MediaItemEntity(
        volumeName = VOLUME,
        mediaStoreId = id,
        mediaType = 1,
        mimeType = "image/jpeg",
        displayName = "$id.jpg",
        sizeBytes = SIZE_BYTES,
        width = 1,
        height = 1,
        durationMillis = 0,
        orientationDegrees = 0,
        dateTakenMillis = id,
        dateAddedSeconds = id,
        dateModifiedSeconds = id,
        timelineSortMillis = id,
        generationAdded = 1,
        generationModified = 1,
        bucketId = 10,
        bucketDisplayName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = false,
        isAccessible = true,
        lastSeenScanId = 1,
    )

    private companion object {
        const val VOLUME = "external_primary"
        const val MEMBER_COUNT = 31
        const val PREVIEW_LIMIT = 30
        const val CHOSEN_ID = 31L
        const val SIZE_BYTES = 4_096L
        const val HASH_VERSION = "sha256-sampled-v1"
        val SHA = "a".repeat(64)
        val GROUP_ID = "$SIZE_BYTES:$SHA"
    }
}
