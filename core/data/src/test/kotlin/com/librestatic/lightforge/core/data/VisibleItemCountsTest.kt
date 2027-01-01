package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** An album of 200 items next to a folder with one, like the one whose header kept saying 200 once it was empty. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VisibleItemCountsTest {
    private val volume = "external_primary"
    private val trip = AlbumKey.Physical(volume, 1)
    private val ids = 1L..200L
    private val keys = ids.mapTo(HashSet()) { MediaKey(volume, it) }
    private val hidden = MutableStateFlow<Set<MediaKey>>(emptySet())

    private fun media(id: Long, bucket: Long = 1) = MediaItemEntity(
        volume, id, 1, "image/jpeg", "IMG_$id.jpg", 100, 10, 10, 0, 0, id * 1000, id, id, id * 1000,
        1, 1, bucket, "Folder$bucket", "Pictures/Folder$bucket/", false, false, true, 1,
    )

    private fun run(block: suspend (GalleryDatabase, GalleryAlbumRepository) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            database.libraryDao().upsertMedia(ids.map { media(it) } + media(500, bucket = 2))
            block(database, GalleryAlbumRepository(database))
        } finally {
            database.close()
        }
    }

    private suspend fun GalleryAlbumRepository.count(key: AlbumKey) = itemCount(key, hidden).first()

    private suspend fun shownInGrid(database: GalleryDatabase) =
        database.libraryDao().firstPhysicalAlbumPage(volume, 1, 0, 500).count { MediaKey(it.volumeName, it.mediaStoreId) !in hidden.value }.toLong()

    @Test fun theCountFollowsATrashedAlbumThroughTheUndoWindowAndARestore() = run { database, albums ->
        val dao = database.libraryDao()
        val seen = MutableStateFlow<Long?>(null)
        val following = launchCollecting(albums, seen)
        suspend fun reaches(expected: Long) {
            withTimeout(10_000) { seen.first { it == expected } }
            assertEquals(expected, shownInGrid(database))
        }
        reaches(200)
        // Approved: the grid hides them, the index has not heard yet.
        hidden.value = keys
        reaches(0)
        // Undo: nothing was written.
        hidden.value = emptySet()
        reaches(200)
        // The window ends: the index records the trash while the grid still hides the items, then lets go of them.
        hidden.value = keys
        reaches(0)
        ids.forEach { dao.upsertMedia(listOf(media(it).copy(isTrashed = true))) }
        hidden.value = emptySet()
        reaches(0)
        // Restored from the trash.
        dao.upsertMedia(ids.map { media(it) })
        reaches(200)
        following.cancelAndJoin()
    }

    private fun launchCollecting(albums: GalleryAlbumRepository, seen: MutableStateFlow<Long?>) =
        kotlinx.coroutines.CoroutineScope(Dispatchers.Default).launch { albums.itemCount(trip, hidden).collect { seen.value = it } }

    @Test fun filesThatAreGoneAreNotCounted() = run { database, albums ->
        // Another item keeps the volume mounted; these rows only wait for the library to forget them.
        database.libraryDao().markMediaIdsInaccessible(volume, ids.toList())
        assertEquals(0L, shownInGrid(database))
        assertEquals(0L, albums.count(trip))
    }

    @Test fun anItemHiddenAndAlreadyInTheTrashIsTakenOffOnce() = run { database, albums ->
        database.libraryDao().upsertMedia(listOf(media(1).copy(isTrashed = true)))
        hidden.value = setOf(MediaKey(volume, 1), MediaKey(volume, 2), MediaKey(volume, 500))
        assertEquals(198L, albums.count(trip))
        assertEquals(0L, albums.count(AlbumKey.Physical(volume, 2)))
    }

    @Test fun albumsAndCardsLeaveOutOnlyTheirOwnHiddenItems() = run { _, albums ->
        val id = albums.createVirtualAlbum("Best")
        albums.addToVirtualAlbum(id, listOf(MediaKey(volume, 1), MediaKey(volume, 2), MediaKey(volume, 500)))
        val best = AlbumKey.Virtual(id)
        hidden.value = setOf(MediaKey(volume, 2), MediaKey(volume, 3))
        assertEquals(2L, albums.count(best))
        assertEquals(mapOf(best to 1L, trip to 2L), albums.hiddenItemCounts(hidden).first { it.isNotEmpty() })
        hidden.value = emptySet()
        assertEquals(emptyMap<AlbumKey, Long>(), albums.hiddenItemCounts(hidden).first())
    }

    @Test fun foldersLeaveOutHiddenItemsAndStayUntilTheIndexDropsThem() = run { database, _ ->
        val folders = FolderTreeRepository(database.libraryDao())
        hidden.value = keys
        val emptied = folders.observeFolderTree(hidden).first().find(volume, "Pictures/Folder1/")!!.direct!!
        assertEquals(listOf(0L, 0L, 0L), listOf(emptied.directCount, emptied.imageCount, emptied.totalBytes))
        hidden.value = emptySet()
        val back = folders.observeFolderTree(hidden).first()
        assertEquals(200L, back.find(volume, "Pictures/Folder1/")!!.direct!!.directCount)
        assertEquals(1L, back.find(volume, "Pictures/Folder2/")!!.direct!!.directCount)
    }
}
