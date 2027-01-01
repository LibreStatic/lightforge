package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pictures of a folder without photos, and the places of the files that nobody knows yet. */
class RemoteNearestTest {
    private fun path(text: String) = RemotePath.parse(text)

    private fun file(name: String, date: Long = 1, directory: Boolean = false) = RemoteItem(name, directory, if (directory) 0 else 10, date)

    private fun folder(at: String, vararg items: RemoteItem) =
        remoteFolder("c", path(at), items.asList(), truncated = false, readAtMillis = 0, types = emptyMap())

    @Test
    fun aFolderWithoutPhotosShowsTheOnesOfTheNearestBelow() {
        val tree =
            mapOf(
                "/al" to folder("/al", *(1..5).map { file("empty $it", directory = true) }.toTypedArray(), file("x", directory = true)),
                "/al/x" to folder("/al/x", file("y", directory = true)),
                "/al/x/y" to folder("/al/x/y", file("a.jpg", 1), file("b.jpg", 3), file("c.jpg", 2), file("z", directory = true)),
                "/al/x/y/z" to folder("/al/x/y/z", file("deeper.jpg", 9)),
            )
        val read = ArrayList<String>()
        fun nearest(at: String, count: Int = 2) =
            nearestPictures(path(at), count) { read += it.toString(); tree[it.toString()] }.map { it.name }
        for (at in listOf("/al/x/y", "/al/x", "/al")) assertEquals(at, listOf("b.jpg", "c.jpg"), nearest(at))
        assertFalse("it stops at the first that has some", "/al/x/y/z" in read)
        assertEquals(listOf("deeper.jpg"), nearest("/al/x/y/z"))
        assertEquals(emptyList<String>(), nearest("/al/empty 1"))
    }

    @Test
    fun aHugeTreeWithoutPhotosIsNotReadWhole() {
        var reads = 0
        val nothing =
            nearestPictures(path("/al"), 3) { at ->
                reads++
                folder(at.toString(), *(1..50).map { file("f$it", directory = true) }.toTypedArray())
            }
        assertEquals(emptyList<Any>(), nothing)
        assertTrue("$reads", reads <= 24)
    }

    @Test
    fun aFileThatNobodyKnowsHasItsPlaceUntilItIsKnown() {
        val at = path("/a")
        val first = folder("/a", file("photo", 3), file("notes", 2), file("real.jpg", 1))
        fun RemoteFolder.shown(looking: Boolean, keep: Boolean) =
            visibleMedia(media + places("c", at, looking, keep), emptySet(), RemoteMediaSort.Name, sorted = null).map { it.name to it.isMedia }
        assertEquals(listOf("notes" to false, "photo" to false, "real.jpg" to true), first.shown(looking = true, keep = false))
        assertEquals(listOf("real.jpg" to true), first.shown(looking = false, keep = false))

        val types =
            mapOf("photo" to RemoteFileType(10, 3, "image/jpeg"), "notes" to RemoteFileType(10, 2, null))
        val known = first.corrected("c", at, first.unchecked.filter { it.name in types }, types)
        // The photo stays in its place, and only what is something else goes.
        assertEquals(listOf("photo" to true, "real.jpg" to true), known.shown(looking = true, keep = false))
        assertEquals(listOf("notes" to false, "photo" to true, "real.jpg" to true), known.shown(looking = false, keep = true))
        assertEquals(MediaKind.Image, known.media.first { it.name == "photo" }.kind)
    }
}
