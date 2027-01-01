package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotoStackTrashTest {
    private val volume = "external_primary"

    private fun key(id: Long) = MediaKey(volume, id)

    private fun media(id: Long) = MediaItemEntity(
        volume, id, 1, "image/jpeg", "IMG_$id.jpg", 100, 10, 10, 0, 0, id * 1000, id, id, id * 1000,
        1, 1, 99, "Camera", "DCIM/Camera/", false, false, true, 1,
    )

    private fun run(block: suspend (GalleryDatabase, GalleryPhotoStackRepository) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            database.libraryDao().upsertMedia((1L..5L).map(::media))
            block(database, GalleryPhotoStackRepository(database))
        } finally {
            database.close()
        }
    }

    @Test
    fun aMoveToTrashThatLeavesPhotosOfAStackIsNoticed() = run { database, stacks ->
        stacks.create(listOf(key(1), key(2), key(3)))
        assertTrue(stacks.leavesPartOfAStack(setOf(key(1))))
        assertTrue(stacks.leavesPartOfAStack(setOf(key(2), key(3), key(5))))
        assertFalse(stacks.leavesPartOfAStack(setOf(key(1), key(2), key(3))))
        assertFalse(stacks.leavesPartOfAStack(setOf(key(4), key(5))))
        // What is left is in the trash already, so there is nothing to show for the stack.
        database.libraryDao().upsertMedia(listOf(media(3).copy(isTrashed = true)))
        assertFalse(stacks.leavesPartOfAStack(setOf(key(1), key(2))))
    }

    @Test
    fun undoKeepsThePhotosThatAreInTheTrashOrOnADriveThatIsAway() = run { database, stacks ->
        val id = stacks.create((1L..4L).map(::key))
        database.libraryDao().upsertMedia(listOf(media(3).copy(isTrashed = true), media(4).copy(isAccessible = false)))
        val before = stacks.snapshot(id)!!
        stacks.setCover(id, before.revision, key(2))
        stacks.restore(before)
        assertEquals((1L..4L).toList(), database.photoStackDao().rawMembers(id).map { it.mediaStoreId })
        assertEquals(1L, database.photoStackDao().get(id)!!.coverMediaStoreId)
    }
}
