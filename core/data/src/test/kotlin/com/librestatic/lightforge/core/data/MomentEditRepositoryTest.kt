package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.DocumentAnnotationEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentMemberEntity
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MomentEditRepositoryTest {
    private val volume = "external_primary"

    private fun key(id: Long) = MediaKey(volume, id)

    private fun media(id: Long, bucket: String = "Camera") = MediaItemEntity(
        volume, id, 1, "image/jpeg", "IMG_$id.jpg", 100, 10, 10, 0, 0, id * 1000, id, id, id * 1000,
        1, 1, 99, bucket, "DCIM/$bucket/", false, false, true, 1,
    )

    /** A suggestion with the photos 1, 2 and 3; 4 to 6 are in the library but not in it. */
    private fun run(block: suspend (GalleryDatabase, MomentEditRepository) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            database.libraryDao().upsertMedia((1L..6L).map { media(it) })
            database.momentDao().upsertMoment(MomentEntity(
                momentId = "m", origin = "AUTO", state = "SUGGESTED", algorithmVersion = "test", startMillis = 1_000, endMillis = 3_000,
                title = null, titleMode = "AUTO", isUserEdited = false, createdAtMillis = 0, updatedAtMillis = 0,
            ))
            database.momentDao().insertMembers((1L..3L).map { MomentMemberEntity("m", it.toInt() - 1, volume, it, 1, "AUTO", 1f) })
            block(database, MomentEditRepository(database) { 77L })
        } finally {
            database.close()
        }
    }

    private suspend fun GalleryDatabase.ids() = momentDao().allMembers("m").map { it.mediaStoreId }

    private fun request(order: List<Long>, cover: Long = order.first(), title: String = "", seen: List<Long> = listOf(1, 2, 3), special: Boolean = false) =
        MomentEditRequest("m", title, seen.map(::key), order.map(::key), key(cover), special)

    @Test fun everythingIsSavedAtOnceAndTheMemoryIsKept() = run { database, repository ->
        assertEquals(MomentEditResult.Saved, repository.save(request(listOf(3, 5, 1), cover = 5, title = "  Trip ")))
        assertEquals(listOf(3L, 5L, 1L), database.ids())
        assertEquals(listOf(0, 1, 2), database.momentDao().allMembers("m").map { it.ordinal })
        val moment = requireNotNull(database.momentDao().moment("m"))
        assertEquals(listOf("SAVED", "Trip", "USER", true, 77L), listOf(moment.state, moment.title, moment.titleMode, moment.isUserEdited, moment.updatedAtMillis))
        // The dates follow the photos it has now.
        assertEquals(1_000L to 5_000L, moment.startMillis to moment.endMillis)
        assertEquals(key(5), repository.open("m")?.cover)
    }

    @Test fun anEmptyTitleGoesBackToTheAutomaticOne() = run { database, repository ->
        repository.save(request(listOf(1, 2, 3), title = "Trip"))
        repository.save(request(listOf(1, 2, 3), title = " "))
        val moment = requireNotNull(database.momentDao().moment("m"))
        assertNull(moment.title)
        assertEquals("AUTO", moment.titleMode)
    }

    @Test fun aPhotoTheEditorCouldNotShowStaysInTheMemory() = run { database, repository ->
        database.libraryDao().upsertMedia(listOf(media(2).copy(isTrashed = true)))
        val draft = requireNotNull(repository.open("m"))
        assertEquals(listOf(1L, 3L), draft.sources.map { it.key.mediaStoreId })
        assertEquals(MomentEditResult.Saved, repository.save(request(listOf(3), seen = listOf(1, 3))))
        assertEquals(setOf(2L, 3L), database.ids().toSet())
    }

    @Test fun aMissingPhotoOrCoverSavesNothing() = run { database, repository ->
        assertEquals(MomentEditResult.Unavailable, repository.save(request(listOf(1, 99), title = "Trip")))
        assertEquals(MomentEditResult.Unavailable, repository.save(request(listOf(1, 2), cover = 3, title = "Trip")))
        assertEquals(listOf(1L, 2L, 3L), database.ids())
        assertEquals("SUGGESTED", database.momentDao().moment("m")?.state)
        assertNull(database.momentDao().moment("m")?.title)
    }

    @Test fun aDeletedMemoryCannotBeOpenedOrSaved() = run { database, repository ->
        val moment = requireNotNull(database.momentDao().moment("m"))
        database.momentDao().upsertMoment(moment.copy(state = "DISMISSED"))
        assertNull(repository.open("m"))
        assertEquals(MomentEditResult.Unavailable, repository.save(request(listOf(1))))
        assertNull(repository.open("other"))
    }

    @Test fun aDocumentLeftOutIsHiddenAndNotRemoved() = run { database, repository ->
        database.documentDao().put(DocumentAnnotationEntity(volume, 2, "Receipt", 1))
        assertEquals(listOf(false, true, false), requireNotNull(repository.open("m")).sources.map { it.special })
        assertEquals(MomentEditResult.Unavailable, repository.save(request(listOf(1, 2, 3), cover = 2)))
        assertEquals(MomentEditResult.Saved, repository.save(request(listOf(1, 2, 3))))
        assertEquals(listOf(1L, 2L, 3L), database.ids())
        assertEquals(false, database.momentDao().moment("m")?.includeSpecialMedia)
        assertEquals(MomentEditResult.Saved, repository.save(request(listOf(2, 1, 3), cover = 2, special = true)))
        assertEquals(true, database.momentDao().moment("m")?.includeSpecialMedia)
    }

    @Test fun onlyUsablePhotosCanBeAddedUpToTheLimit() = run { database, repository ->
        database.libraryDao().upsertMedia(listOf(media(5).copy(isTrashed = true)) + (100L..230L).map { media(it) })
        assertEquals(listOf(6L, 4L), repository.sources(listOf(key(6), key(5), key(4), key(6))).map { it.key.mediaStoreId })
        assertEquals(MomentEditResult.Unavailable, repository.save(request(listOf(1L) + (100L..219L))))
        assertEquals(MomentEditResult.Saved, repository.save(request(listOf(1L) + (100L..218L))))
        assertEquals(120, database.ids().size)
        assertNotNull(repository.open("m"))
    }
}
