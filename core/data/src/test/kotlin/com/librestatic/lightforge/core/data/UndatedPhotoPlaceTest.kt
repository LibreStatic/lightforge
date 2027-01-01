package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.PortableTimelineOverrideEntity
import com.librestatic.lightforge.core.mediastore.ProbedDetails
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A photo without a date of its own, whose date was changed and then changed back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UndatedPhotoPlaceTest {
    private val volume = "external_primary"
    private val edited = 1_420_000_000_000L
    private val added = 900_000L

    private fun row(generation: Long, taken: Long?) = MediaItemEntity(
        volumeName = volume, mediaStoreId = 7, mediaType = 1, mimeType = "image/jpeg", displayName = "a.jpg",
        sizeBytes = 1, width = 4, height = 4, durationMillis = 0, orientationDegrees = 0, dateTakenMillis = taken,
        dateAddedSeconds = added / 1_000, dateModifiedSeconds = 900, timelineSortMillis = taken ?: added, generationAdded = 1,
        generationModified = generation, bucketId = null, bucketDisplayName = null, relativePath = null, isFavorite = false,
        isTrashed = false, isAccessible = true, lastSeenScanId = 0, needsProbe = taken == null,
    )

    /** The undo is read too early and still finds the edited date; the change that follows no longer has it. */
    private fun afterUndo(
        found: ProbedDetails,
        chosen: PortableTimelineOverrideEntity? = null,
        check: suspend (GalleryDatabase) -> Unit,
    ) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val dao = database.libraryDao()
            dao.upsertMedia(listOf(row(3, taken = edited)))
            chosen?.let { database.portableTimelineOverrideDao().put(it) }
            dao.upsertMedia(listOf(row(4, taken = null)))
            assertEquals(edited, dao.media(volume, 7)!!.timelineSortMillis)
            PendingMediaProber(RoomPendingProbeStore(dao), { _, _, _, _, _, _, _, _ -> found }).run()
            assertFalse(dao.media(volume, 7)!!.needsProbe)
            check(database)
        } finally {
            database.close()
        }
    }

    @Test
    fun aFileWithoutADateGoesBackToTheDayItWasAdded() =
        afterUndo(ProbedDetails(0, 4, 4, false, hasNoCaptureDate = true)) { database ->
            val media = database.libraryDao().media(volume, 7)!!
            assertNull(media.dateTakenMillis)
            assertEquals(added, media.timelineSortMillis)
        }

    @Test
    fun aFileThatCouldNotBeReadStaysWhereItWas() =
        afterUndo(ProbedDetails(0, 4, 4, false, unreadable = true)) { database ->
            assertEquals(edited, database.libraryDao().media(volume, 7)!!.timelineSortMillis)
        }

    @Test
    fun aDateThePersonChoseIsNeverDropped() = afterUndo(
        ProbedDetails(0, 4, 4, false, hasNoCaptureDate = true),
        chosen = PortableTimelineOverrideEntity(volume, 7, 1, edited, null),
    ) { database ->
        assertEquals(edited, database.libraryDao().media(volume, 7)!!.timelineSortMillis)
    }
}
