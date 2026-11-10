package com.librestatic.lightforge.core.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.model.AlbumKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlbumFolderRepositoryDeviceTest {
    private lateinit var database: GalleryDatabase
    private lateinit var folders: AlbumFolderRepository
    private lateinit var albums: GalleryAlbumRepository

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GalleryDatabase::class.java,
        ).build()
        folders = AlbumFolderRepository(database) { 1_000L }
        albums = GalleryAlbumRepository(database) { 1_000L }
    }

    @After fun closeDatabase() = database.close()

    @Test fun siblingNamesAreUniquePerParentButReusableElsewhere() = runBlocking {
        val a = folders.createFolder("  Trips ")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { folders.createFolder("trips") } }
        val b = folders.createFolder("Other")
        folders.createFolder("Trips", b)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { folders.renameFolder(b, "TRIPS") } }
        assertEquals(listOf("Other", "Trips"), folders.observe(null).first().folders.map { it.name })
        assertTrue(a > 0)
    }

    @Test fun moveFolderRejectsCyclesAndDepthOverflow() = runBlocking {
        val root = folders.createFolder("root")
        val child = folders.createFolder("child", root)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { folders.moveFolder(root, root) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { folders.moveFolder(root, child) } }
        var parent: Long? = null
        repeat(AlbumFolderRules.MAX_FOLDER_DEPTH) { parent = folders.createFolder("d$it", parent) }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { folders.createFolder("too deep", parent) } }
        val lone = folders.createFolder("lone")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { folders.moveFolder(lone, parent) } }
        assertTrue(folders.moveFolder(child, null))
    }

    @Test fun deleteMovesAlbumsAndSubfoldersUpAndNeverDeletesAlbums() = runBlocking {
        val album = albums.createVirtualAlbum("Holiday")
        val top = folders.createFolder("top")
        val mid = folders.createFolder("mid", top)
        folders.createFolder("sub", mid)
        folders.createFolder("sub", top)
        folders.moveAlbums(listOf(AlbumKey.Virtual(album)), mid)
        assertTrue(folders.deleteFolder(mid))
        val inTop = folders.observe(top).first()
        assertEquals(listOf("sub", "sub (2)"), inTop.folders.map { it.name })
        assertEquals(listOf<AlbumKey>(AlbumKey.Virtual(album)), inTop.albumKeys)
        assertTrue(folders.deleteFolder(top))
        assertEquals(setOf<AlbumKey>(), folders.observeGroupedAlbumKeys().first())
        assertEquals(2, folders.observe(null).first().folders.size)
        assertTrue(database.libraryDao().virtualAlbum(album) != null)
    }

    @Test fun anAlbumLivesInOneFolderAndOrphansAreIgnored() = runBlocking {
        val album = albums.createVirtualAlbum("A")
        val one = folders.createFolder("one")
        val two = folders.createFolder("two")
        val key = AlbumKey.Virtual(album)
        folders.moveAlbums(listOf(key), one)
        folders.moveAlbums(listOf(key), two)
        assertEquals(emptyList<AlbumKey>(), folders.observe(one).first().albumKeys)
        assertEquals(listOf<AlbumKey>(key), folders.observe(two).first().albumKeys)
        folders.moveAlbums(listOf(AlbumKey.Physical("external_primary", 99)), two)
        assertEquals(setOf<AlbumKey>(key), folders.observeGroupedAlbumKeys().first())
        assertTrue(albums.deleteVirtualAlbum(album))
        assertEquals(setOf<AlbumKey>(), folders.observeGroupedAlbumKeys().first())
        assertFalse(database.libraryDao().albumFolderMemberOf("V", "", album) != null)
        folders.moveAlbums(listOf(key), null)
    }
}
