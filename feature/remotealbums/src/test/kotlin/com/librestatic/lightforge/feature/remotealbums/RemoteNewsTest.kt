package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the app says that is new, and the order of the folders among the photos. */
class RemoteNewsTest {
    private val album = RemotePath.parse("/album")

    private fun photo(path: RemotePath, size: Long = 1) = RemoteMediaRef("s", path, size, 1, MediaKind.Image)

    private fun folder(folders: List<String>, photos: List<RemoteMediaRef>) =
        RemoteFolder(folders.map { RemoteItem(it, true, 0, 0) }, photos, truncated = false, readAtMillis = 1)

    @Test
    fun countsThePhotosAndFoldersThatWereNotThere() {
        val before = folder(listOf("x"), listOf(photo(album.child("a.jpg"))))
        val now = folder(listOf("x", "y"), listOf(photo(album.child("a.jpg"), size = 9), photo(album.child("b.jpg"))))
        assertEquals("one that changed is not new", 2, RemoteNews.of(before, now, asked = false)?.added)
        assertNull("nobody asked", RemoteNews.of(now, now, asked = false))
        assertEquals(0, RemoteNews.of(now, now, asked = true)?.added)
        assertEquals("one that left is not new", 0, RemoteNews.of(now, before, asked = true)?.added)
    }

    @Test
    fun aFolderReadForTheFirstTimeIsNewOnlyWhenItWasNotThere() {
        val known = RemoteKnown(mapOf(album to listOf(photo(album.child("a.jpg")))), mapOf(album to setOf("old")))
        val old = album.child("old")
        val new = album.child("new")
        val now =
            mapOf(
                album to listOf(photo(album.child("a.jpg")), photo(album.child("b.jpg"))),
                old to listOf(photo(old.child("1.jpg")), photo(old.child("2.jpg"))),
                new.child("deep") to listOf(photo(new.child("deep").child("3.jpg"))),
            )
        assertEquals(2, known.newIn(album, now))
        assertNull(RemoteNews.of(RemoteKnown(emptyMap(), emptyMap()), album, now, asked = true))
    }

    @Test
    fun theFoldersFollowTheOrderOfThePhotos() {
        val folders = listOf(RemoteItem("trip 10", true, 0, 5), RemoteItem("trip 2", true, 0, 9), RemoteItem("Beach", true, 0, 1))
        fun names(sort: RemoteMediaSort) = folders.foldersInOrder(sort).map { it.name }
        assertEquals(listOf("trip 2", "trip 10", "Beach"), names(RemoteMediaSort.Newest))
        assertEquals(listOf("Beach", "trip 10", "trip 2"), names(RemoteMediaSort.Oldest))
        assertEquals(listOf("Beach", "trip 2", "trip 10"), names(RemoteMediaSort.Name))
        assertEquals("nobody knows how large they are", names(RemoteMediaSort.Name), names(RemoteMediaSort.Largest))
    }
}
