package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.DataOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The folder of an album is a privacy limit, also when the person taps a link by hand. */
class RemoteLinksTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private val saved by lazy { folder.newFolder() }
    private val folders by lazy { RemoteFolders(RemoteSessions { _, _ -> server.connect() }, RemoteFolderCache(saved)) }
    private val album = RemotePath.parse("/home/ana/Pictures")

    @Before
    fun fill() {
        server.tellsLinks = true
        server.file("$album/a.jpg")
        server.file("$album/trips/2024/b.jpg")
        server.file("$album/trips/notes.txt")
        server.file("/home/ana/Documents/id.jpg")
        server.file("/home/ana/Pictures 2/other.jpg")
    }

    /** [says] is what is written in the link and [leads] where the server would go. */
    private fun link(path: String, says: String?, leads: String) {
        server.entries["$album/$path"] = null
        server.links["$album/$path"] = leads
        server.says["$album/$path"] = says
    }

    private fun follow(path: String): RemoteLinkTarget? {
        server.asked.clear()
        val target = folders.follow("s", album, RemotePath.parse("$album/$path"))
        // Whatever came out, nothing out of the album was asked for, nor anything through a link.
        val asked = server.asked.toList().map(RemotePath::parse)
        assertEquals(emptyList<RemotePath>(), asked.filterNot(album::contains))
        assertEquals(emptyList<RemotePath>(), asked.filter { path -> server.links.keys.any { RemotePath.parse(it).contains(path) } })
        return target
    }

    private fun folderAt(path: String) = RemoteLinkTarget.Folder(RemotePath.parse("$album$path"))

    @Test
    fun aLinkIsNeitherAFolderNorAPhotoOfTheAlbum() {
        link("above", "..", "/home/ana")
        link("secret.jpg", "../Documents/id.jpg", "/home/ana/Documents/id.jpg")
        link("unnamed", "../Documents/id.jpg", "/home/ana/Documents/id.jpg")
        val read = folders.load("s", album)
        for (shown in listOf(read, folders.saved("s", album)!!)) {
            assertEquals(listOf("trips"), shown.folders.map { it.name })
            assertEquals(listOf("a.jpg"), shown.media.map { it.name })
            assertEquals(emptyList<String>(), shown.unchecked.map { it.name }.filter { it != "a.jpg" })
            assertEquals(listOf("above", "secret.jpg", "unnamed"), shown.links.map { it.name })
        }
        assertEquals(listOf("$album"), server.asked.toList())
    }

    /** Moving a photo into a link would write out of the album. */
    @Test
    fun onlyChoosingAnAlbumOffersLinksAsFolders() {
        link("above", "..", "/home/ana")
        link("secret.jpg", "../Documents/id.jpg", "/home/ana/Documents/id.jpg")
        val read = folders.load("s", album)
        assertEquals(listOf("trips"), read.choices(withLinks = false).map { it.name })
        assertEquals(listOf("above", "trips"), read.choices(withLinks = true).map { it.name })
    }

    @Test
    fun aLinkOutOfTheAlbumLeadsNowhere() {
        link("above", "..", "/home/ana")
        link("everything", "/", "/")
        link("beside", "/home/ana/Pictures 2", "/home/ana/Pictures 2")
        link("secret.jpg", "../Documents/id.jpg", "/home/ana/Documents/id.jpg")
        link("trips/up", "../../Documents", "/home/ana/Documents")
        // It comes back in, but nobody can tell that without looking outside.
        link("round", "../Pictures/trips", "$album/trips")
        for (name in listOf("above", "everything", "beside", "secret.jpg", "trips/up", "round")) assertNull(name, follow(name))
    }

    @Test
    fun oneThatCannotBeCheckedLeadsNowhere() {
        link("silent", null, "$album/trips")
        link("broken", "nothing/here", "$album/nothing/here")
        link("self", "self", "$album/self")
        link("text", "trips/notes.txt", "$album/trips/notes.txt")
        for (name in listOf("silent", "broken", "self", "text", "not there")) assertNull(name, follow(name))
    }

    @Test
    fun oneInsideTheAlbumOpensTheRealPlace() {
        link("newest", "trips/2024", "$album/trips/2024")
        link("whole", "$album/./trips/", "$album/trips")
        link("trips/top", "..", "$album")
        link("cover.jpg", "trips/2024/b.jpg", "$album/trips/2024/b.jpg")
        assertEquals(folderAt("/trips/2024"), follow("newest"))
        assertEquals(folderAt("/trips"), follow("whole"))
        assertEquals(folderAt(""), follow("trips/top"))
        assertEquals("$album/trips/2024/b.jpg", (follow("cover.jpg") as RemoteLinkTarget.Media).ref.path.toString())
    }

    @Test
    fun aLinkThatPassesThroughAnotherIsFollowedOnlyInside() {
        link("above", "..", "/home/ana")
        link("sly", "above/Documents", "/home/ana/Documents")
        link("newest", "trips/2024", "$album/trips/2024")
        // ".." counts from the real folder, as on the server, and not from the name of the link.
        link("near", "newest/..", "$album/trips")
        link("far", "newest/../../..", "/home/ana")
        assertNull(follow("sly"))
        assertNull(follow("far"))
        assertEquals(folderAt("/trips"), follow("near"))
    }

    /** They hold links as what they lead to, saved by versions that opened them. */
    @Test
    fun whatAnOlderVersionSavedIsNotShown() {
        folders.load("s", album)
        val file = saved.walk().single { it.isFile }
        DataOutputStream(GZIPOutputStream(file.outputStream())).use { output ->
            output.writeInt(2)
            output.writeLong(1)
            output.writeBoolean(false)
            output.writeInt(1)
            output.writeUTF("secret.jpg")
            output.writeBoolean(false)
            output.writeLong(5)
            output.writeLong(5)
            output.writeBoolean(true)
        }
        assertNull(folders.saved("s", album))
    }
}
