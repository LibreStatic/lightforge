package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteFoundFoldersTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val server = FakeServer().apply { tellsLinks = true }
    private val album = RemotePath.parse("/al")

    @After fun stop() = scope.cancel()

    private fun found(showHidden: Boolean = false, leftOut: Set<RemotePath> = emptySet(), sort: RemoteMediaSort = RemoteMediaSort.Name) = runBlocking {
        val sessions = RemoteSessions { _, _ -> server.connect() }
        val folders = RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()), showHidden = { showHidden }, leftOut = { leftOut })
        val library = RemoteLibrary(scope, Dispatchers.IO, folders, sessions, { false })
        library.open("s", album)
        val end = withTimeout(10_000) { library.state.first { it?.complete == true } }!!
        foundFolders(album, end.media, sort)
    }

    private fun List<RemoteFoundFolder>.paths() = map { it.path.toString() }

    @Test
    fun everyFolderWithPhotosHoweverDeepAndTheOneOfTheAlbum() {
        server.file("/al/1.jpg")
        server.file("/al/Trip/Day 2/b.jpg", date = 5)
        server.file("/al/Trip/Day 10/a.mp4", date = 9)
        server.file("/al/Only text/notes.txt")
        val found = found()
        assertEquals(listOf("/al", "/al/Trip/Day 2", "/al/Trip/Day 10"), found.paths())
        assertEquals(listOf(null, "Trip / Day 2", "Trip / Day 10"), found.map { it.below })
        assertEquals("the newest comes first", listOf("/al/Trip/Day 10", "/al/Trip/Day 2", "/al"), found(sort = RemoteMediaSort.Newest).paths())
    }

    @Test
    fun hiddenOnlyWhenAskedForAndNeverWhatWasLeftOutNorLinks() {
        server.file("/al/Screenshots/.test/s.jpg")
        server.file("/al/Private/p.jpg")
        server.file("/al/ok/o.jpg")
        server.file("/z/other.jpg")
        server.entries["/al/link"] = null
        server.links["/al/link"] = "/z"
        val out = setOf(RemotePath.parse("/al/Private"))
        assertEquals(listOf("/al/ok"), found(leftOut = out).paths())
        assertEquals(listOf("/al/Screenshots/.test", "/al/ok").sorted(), found(showHidden = true, leftOut = out).paths().sorted())
        assertFalse(server.asked.any { it.startsWith("/z") || it.startsWith("/al/Private") })
    }

    @Test
    fun aFolderOpenedFromThereGoesBackThere() {
        val all = RemoteScreen.AllFolders("s", album)
        fun folder(path: String) = RemoteScreen.Folder("s", RemotePath.parse(path))
        val opened = listOf(all, folder("/al/a/b"))
        assertEquals("the breadcrumb starts at the album", album, opened.rootOf(folder("/al/a/b")))
        assertEquals(opened + folder("/al/a/b/c"), opened.goingTo(RemotePath.parse("/al/a/b/c")))
        assertEquals("going up does not pile up", listOf(all, folder("/al/a")), opened.goingTo(RemotePath.parse("/al/a")))
        assertEquals(listOf(all, folder("/al")), opened.goingTo(album))
        assertEquals("its own folders", listOf(all, RemoteScreen.AllFolders("s", RemotePath.parse("/al/a/b"))), opened.seenAs(RemoteAlbumMode.AllFolders))
    }

    @Test
    fun theWaysToSeeAnAlbumTakeEachOthersPlace() {
        val folder = RemoteScreen.Folder("s", album)
        val files = listOf<RemoteScreen>(folder).seenAs(RemoteAlbumMode.AllFiles)
        assertEquals(listOf(RemoteScreen.AllFiles("s", album)), files)
        val folders = files.seenAs(RemoteAlbumMode.AllFolders)
        assertEquals(listOf(RemoteScreen.AllFolders("s", album)), folders)
        assertEquals(listOf(folder), folders.seenAs(RemoteAlbumMode.Folders))
        assertEquals("not twice", folders, (folders + folder).seenAs(RemoteAlbumMode.AllFolders))
    }
}
