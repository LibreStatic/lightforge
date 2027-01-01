package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteFolderCoverTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private val folders by lazy { RemoteFolders(RemoteSessions { _, _ -> server.connect() }, RemoteFolderCache(folder.newFolder())) }

    @Before
    fun fill() {
        server.tellsLinks = true
        server.file("/other/secret.jpg")
        server.entries["/album"] = null
        server.entries["/album/link"] = null
        server.links["/album/link"] = "/other"
    }

    private fun cover(path: String, link: Boolean = false) =
        folders.cover("s", RemotePath.parse(path), read = true, link = link)?.path?.toString()

    /** Opening an album shows a card for each of its folders, and a link among them must not be read for that. */
    @Test
    fun aLinkIsNeverReadToFindItsCover() {
        val shown = folders.load("s", RemotePath.parse("/album")).links.single()
        server.asked.clear()
        assertNull(cover("/album/link", shown.link))
        assertEquals(emptyList<String>(), server.asked.toList())
    }

    @Test
    fun theCoverOfAFolderDoesNotComeFromALinkInsideIt() {
        assertNull(cover("/album"))
        assertEquals(listOf("/album"), server.asked.toList())
    }

    private fun previews(path: String, link: Boolean = false, root: String = "/album", read: Boolean = true) =
        folders.previews("s", RemotePath.parse(root), RemotePath.parse(path), read, link).map { it.path.toString() }

    /** Every tile of the grid asks for these, so neither a link nor a place out of the album may be read for them. */
    @Test
    fun thePreviewsNeverLeaveTheAlbum() {
        assertEquals(emptyList<String>(), previews("/album/link", link = true))
        assertEquals(emptyList<String>(), previews("/other"))
        assertEquals(emptyList<String>(), previews("/"))
        assertEquals(emptyList<String>(), server.asked.toList())
        assertEquals("a link inside", emptyList<String>(), previews("/album"))
        assertEquals(listOf("/album"), server.asked.toList())
    }

    @Test
    fun thePreviewsAreTheThreeNewestWithTheNewestFirst() {
        for (i in 1..4) server.file("/album/sub/$i.jpg", date = i * 1000L)
        server.file("/album/deep/one/a.jpg", date = 1000)
        server.file("/album/deep/two/b.jpg", date = 2000)
        assertEquals("nothing is read without asking", emptyList<String>(), previews("/album/sub", read = false))
        assertEquals(emptyList<String>(), server.asked.toList())
        assertEquals(listOf("/album/sub/4.jpg", "/album/sub/3.jpg", "/album/sub/2.jpg"), previews("/album/sub"))
        assertEquals(listOf("/album/sub/4.jpg", "/album/sub/3.jpg", "/album/sub/2.jpg"), previews("/album/sub", read = false))
        assertEquals(listOf("/album/deep/two/b.jpg", "/album/deep/one/a.jpg"), previews("/album/deep"))
    }

    @Test
    fun aFolderWithoutPhotosUsesOneOfItsFolders() {
        server.file("/album/sub/1.jpg")
        assertEquals("/album/sub/1.jpg", cover("/album"))
        assertEquals(listOf("/album", "/album/sub"), server.asked.toList())
    }
}
