package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Going from folder to folder in an album, and what is remembered about how. */
class RemoteNavigationTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun folder(text: String) = RemoteScreen.Folder("c", RemotePath.parse(text))

    private fun screens(vararg paths: String): List<RemoteScreen> = paths.map(::folder)

    private fun List<RemoteScreen>.to(text: String) = goingTo(RemotePath.parse(text)).map { (it as RemoteScreen.Folder).path.toString() }

    @Test
    fun backGoesUpWhereverThePersonCameFrom() {
        assertEquals(listOf("/al", "/al/b"), screens("/al", "/al/a").to("/al/b"))
        assertEquals(listOf("/al", "/al/b", "/al/b/c", "/al/b/c/d"), screens("/al", "/al/a", "/al/a/x").to("/al/b/c/d"))
        assertEquals(listOf("/al", "/al/a"), screens("/al", "/al/a", "/al/a/x").to("/al/a"))
        assertEquals(listOf("/al", "/al/a", "/al/a/x"), screens("/al", "/al/a").to("/al/a/x"))
        assertEquals(listOf("/al", "/al/a"), screens("/al", "/al/a").to("/al/a"))
    }

    @Test
    fun addingAnAlbumBeforeTheServersAreReadDoesNotForgetTheOnesThereAre() {
        val server = RemoteProfile(name = "Home", protocol = RemoteProtocol.SFTP, host = "h", username = "u", root = "/")
        assertEquals(RemoteScreen.ChooseServer, firstStepOfAdding(null))
        assertEquals(RemoteScreen.ChooseServer, firstStepOfAdding(listOf(server)))
        assertEquals(RemoteScreen.ConnectServer, firstStepOfAdding(emptyList()))

        val waiting = listOf<RemoteScreen>(firstStepOfAdding(null))
        assertEquals(waiting, waiting.once(listOf(server)))
        assertEquals(listOf<RemoteScreen>(RemoteScreen.ConnectServer), waiting.once(emptyList()))
        // Any other screen stays, whatever is found.
        assertEquals(screens("/al"), screens("/al").once(emptyList()))
        assertEquals(emptyList<RemoteScreen>(), emptyList<RemoteScreen>().once(emptyList()))
    }

    @Test
    fun anAlbumInsideAnotherDoesNotCutTheWayUp() {
        val screens = screens("/al", "/al/b", "/al/b/c")
        assertEquals("/al", screens.rootOf(folder("/al/b/c")).toString())
        // Opened from its own card, it is the limit.
        assertEquals("/al/b", screens("/al/b", "/al/b/c").rootOf(folder("/al/b/c")).toString())
        val all = RemoteScreen.AllFiles("c", RemotePath.parse("/al"))
        assertEquals("/al", listOf<RemoteScreen>(all).rootOf(folder("/al/b")).toString())
        assertEquals("/al/b", screens("/al").rootOf(RemoteScreen.Folder("other", RemotePath.parse("/al/b"))).toString())
    }

    private fun RemoteAlbumMode.at(path: String) = RemotePlace("c", RemotePath.parse(path), this).at(RemotePath.parse(path))

    @Test
    fun theWayToSeeAnAlbumGoesAlongFromFolderToFolder() {
        for (mode in RemoteAlbumMode.entries) {
            val inside = screens("/al", "/al/b").seenAs(mode)
            assertEquals("$mode is about the open folder", screens("/al") + mode.at("/al/b"), inside)
            val album = listOf(mode.at("/al"))
            val deep = album.goingTo(RemotePath.parse("/al/b/c"))
            assertEquals("Back goes up one by one", listOf(mode.at("/al"), mode.at("/al/b"), mode.at("/al/b/c")), deep)
            assertEquals("nothing piles up", listOf(mode.at("/al"), mode.at("/al/d")), deep.goingTo(RemotePath.parse("/al/d")))
            assertEquals(album, deep.goingTo(RemotePath.parse("/al")))
            assertEquals("the limit is still the album", "/al", deep.rootOf(folder("/al/b/c")).toString())
        }
    }

    @Test
    fun aFolderOpenedFromAllFoldersGoesBackToThem() {
        val all = RemoteAlbumMode.AllFolders.at("/al")
        val opened = listOf(all, folder("/al/b"))
        assertEquals(listOf(all, folder("/al/d")), opened.goingTo(RemotePath.parse("/al/d")))
        assertEquals(listOf(all, RemoteAlbumMode.AllFiles.at("/al/b")), opened.seenAs(RemoteAlbumMode.AllFiles))
        assertEquals(opened, opened.seenAs(RemoteAlbumMode.AllFiles).seenAs(RemoteAlbumMode.Folders))
    }

    @Test
    fun anAlbumOpensAsItWasSeenTheLastTime() {
        val file = temporary.newFile().also { it.delete() }
        val album = RemoteAlbum("a", "c", RemotePath.parse("/al"), "Al")
        assertEquals(folder("/al"), album.firstScreen())
        for (mode in RemoteAlbumMode.entries) {
            RemoteAlbumsStore(file).update { it.copy(albums = listOf(album.copy(mode = mode))) }
            val screen = RemoteAlbumsStore(file).data.value.albums.single().firstScreen()
            assertEquals(screens("/al").seenAs(mode).last(), screen)
        }
    }

    @Test
    fun howTheFoldersAreSeenIsRemembered() {
        val file = temporary.newFile().also { it.delete() }
        assertEquals(RemoteFolderView(RemoteFolderList.Full, separate = false), RemoteAlbumsStore(file).data.value.folderView)
        val chosen = RemoteFolderView(RemoteFolderList.Compact, separate = true)
        RemoteAlbumsStore(file).update { it.copy(folderView = chosen) }
        assertEquals(chosen, RemoteAlbumsStore(file).data.value.folderView)
    }

    /** Every version until 250 wrote "explore", which nobody chose: they get the folders among the photos too. */
    @Test
    fun whatAnOlderVersionSavedShowsTheFoldersAmongThePhotos() {
        for (old in listOf(true, false)) {
            val file = temporary.newFile()
            file.writeText("""{"version":1,"albums":[],"folderView":{"list":"Compact","explore":$old}}""")
            assertEquals(RemoteFolderView(RemoteFolderList.Compact, separate = false), RemoteAlbumsStore(file).data.value.folderView)
        }
    }

    /** A file that cannot be read is put aside with every album in it, so an odd value must not be enough for that. */
    @Test
    fun anUnknownWayOfSeeingThemLosesNoAlbum() {
        val album = """{"id":"a1","connection":"c","path":["al"],"name":"Al"}"""
        val views = listOf("", ""","folderView":{"list":"Sideways","separate":"maybe"}""", ""","folderView":3""")
        for (view in views) {
            val file = temporary.newFile()
            file.writeText("""{"version":1,"albums":[$album]$view}""")
            val data = RemoteAlbumsStore(file).data.value
            assertEquals(view, listOf("Al"), data.albums.map { it.name })
            assertEquals(view, RemoteFolderView(), data.folderView)
        }
    }

    /** Covers and thumbnails that were waiting must not hold back the folder that was just opened. */
    @Test
    fun theFolderThePersonOpensGetsTheNextFreeConnection() {
        val threads = Executors.newCachedThreadPool()
        try {
            val server = FakeServer(concurrent = false)
            val sessions = RemoteSessions(maxExclusive = 3) { _, _ -> server.connect() }
            val busy = List(3) { sessions.lease("a") }
            val order = java.util.concurrent.CopyOnWriteArrayList<String>()
            fun wait(name: String, first: Boolean) =
                threads.submit(Callable { sessions.use("a", turn = if (first) RemoteTurn.First else RemoteTurn.Normal) { order += name; Thread.sleep(20) } }).also { Thread.sleep(50) }
            val others = List(4) { wait("cover", first = false) }
            val opened = wait("folder", first = true)
            assertFalse(opened.isDone)
            busy.first().close()
            opened.get(5, TimeUnit.SECONDS)
            others.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals("folder", order.first())
            assertEquals(5, order.size)
            busy.drop(1).forEach { it.close() }
        } finally {
            threads.shutdownNow()
        }
    }
}
