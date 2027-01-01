package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteHiddenTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private var show = false
    private val sessions = RemoteSessions { _, _ -> server.connect() }
    private val folders by lazy {
        RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()), showHidden = { it == "s" && show })
    }
    private val album = RemotePath.parse("/fotos")

    @Before
    fun fill() {
        server.file("$album/a.jpg")
        server.file("$album/marked.jpg")
        server.file("$album/._a.jpg")
        server.file("$album/.upload-123.jpg")
        server.file("$album/trips/b.jpg")
        server.file("$album/.private/c.jpg")
        server.file("$album/.private/deep/d.jpg")
        server.file("$album/Windows/e.jpg")
        server.file("$album/@eaDir/copy.jpg")
        server.file("$album/#recycle/old.jpg")
        server.hidden += listOf("$album/Windows", "$album/marked.jpg", "$album/@eaDir", "$album/.private")
    }

    private fun RemoteFolder.names() = folders.map { it.name } to media.map { it.name }.sorted()

    @Test
    fun hiddenFoldersAreOnlyShownWhenAsked() {
        assertEquals(listOf("trips") to listOf("a.jpg"), folders.load("s", album).names())
        show = true
        // What the server makes for itself, and what others leave beside a photo, never are.
        val all = listOf(".private", "trips", "Windows") to listOf("a.jpg", "marked.jpg")
        // With what was already read: nothing is asked again.
        assertEquals(all, folders.saved("s", album)!!.names())
        assertEquals(all, folders.load("s", album, maxAgeMillis = 60_000).names())
        assertEquals(listOf("$album"), server.lists.toList())
        assertEquals("the other server follows its own setting", listOf("trips"), folders.load("t", album).folders.map { it.name })
    }

    @Test
    fun aHiddenFolderThatWasChosenOpens() {
        for (chosen in listOf(".private", "Windows")) assertEquals(1, folders.load("s", album.child(chosen)).media.size)
        assertEquals(listOf("deep"), folders.load("s", album.child(".private")).folders.map { it.name })
        assertEquals("c.jpg", folders.cover("s", album.child(".private"), read = true, link = false)?.name)
    }

    @Test
    fun aFolderThatWasRenamedAndGotItsNameBackIsAsItWas() {
        show = true
        for (path in listOf("$album/.private", "$album/trips", "$album")) {
            val folder = RemotePath.parse(path)
            val before = folders.load("s", folder).names()
            rename(path, "/elsewhere")
            repeat(2) {
                val problem = assertThrows(IOException::class.java) { folders.load("s", folder) }
                assertEquals(RemoteProblem.NotFound, RemoteProblem.of(problem))
            }
            assertNull("nothing is left of when it was there", folders.saved("s", folder))
            rename("/elsewhere", path)
            assertEquals(path, before, folders.load("s", folder).names())
        }
        assertTrue(".private" in folders.load("s", album).folders.map { it.name })
    }

    private fun rename(from: String, to: String) {
        for (path in server.entries.keys.filter { it == from || it.startsWith("$from/") }) {
            server.entries[to + path.removePrefix(from)] = server.entries.remove(path)
        }
    }

    @Test
    fun choosingAFolderMarksTheHiddenOnes() {
        val read = folders.load("s", album, hidden = true)
        assertEquals(
            listOf(RemoteFolderChoice(".private", true), RemoteFolderChoice("trips"), RemoteFolderChoice("Windows", true)),
            read.choices(withLinks = true),
        )
        // Looking there does not change what the album shows.
        assertEquals(listOf("trips"), folders.saved("s", album)!!.folders.map { it.name })
    }

    @Test
    fun aHiddenLinkIsNeitherFollowedNorAFolder() {
        server.tellsLinks = true
        for (name in listOf(".way", ".photo.jpg")) {
            server.entries["$album/$name"] = null
            server.links["$album/$name"] = "/secret"
            server.says["$album/$name"] = "../secret"
        }
        server.file("/secret/id.jpg")
        assertEquals(emptyList<String>(), folders.load("s", album).links.map { it.name })
        show = true
        val shown = folders.load("s", album)
        assertEquals(listOf(".way"), shown.links.map { it.name })
        assertTrue(shown.folders.none { it.name == ".way" })
        assertNull(folders.follow("s", album, album.child(".way")))
        assertTrue(server.asked.none { it.startsWith("/secret") || it.contains(".way") })
    }

    /** A link of the album cannot be used to open what is hidden there. */
    @Test
    fun aLinkIntoAHiddenFolderNeedsThemShown() {
        server.tellsLinks = true
        server.entries["$album/way"] = null
        server.links["$album/way"] = "$album/.private"
        server.says["$album/way"] = ".private"
        assertNull(folders.follow("s", album, album.child("way")))
        show = true
        assertEquals(RemoteLinkTarget.Folder(album.child(".private")), folders.follow("s", album, album.child("way")))
    }

    /** A hidden folder shows where it is, one level down, and not among the folders of the album. */
    @Test
    fun aHiddenFolderInsideAnotherIsListedInItsPlace() {
        server.file("$album/Screenshots/s.png")
        server.file("$album/Screenshots/.test/x.png")
        val screenshots = album.child("Screenshots")
        assertEquals(emptyList<String>() to listOf("s.png"), folders.load("s", screenshots).names())
        val top = folders.load("s", album).folders.map { it.name }
        server.asked.clear()
        show = true
        // Read and saved before the option was on: it is there without asking the server again.
        assertEquals(listOf(".test") to listOf("s.png"), folders.saved("s", screenshots)!!.names())
        assertEquals(listOf(".test") to listOf("s.png"), folders.load("s", screenshots, maxAgeMillis = 60_000).names())
        assertEquals(emptyList<String>(), server.asked.toList())
        // And read anew.
        assertEquals(listOf(".test") to listOf("s.png"), folders.load("s", screenshots).names())
        assertEquals(listOf("x.png"), folders.load("s", screenshots.child(".test")).media.map { it.name })
        assertTrue(".test" !in top && ".test" !in folders.load("s", album).folders.map { it.name })
        assertEquals(listOf("x.png"), folders.previews("s", album, screenshots.child(".test"), read = true, link = false).map { it.name })
    }

    private fun search(root: RemotePath): Set<String> = runBlocking {
        val scope = CoroutineScope(SupervisorJob())
        try {
            val library = RemoteLibrary(scope, Dispatchers.IO, folders, sessions, { true })
            library.open("s", root)
            val state = withTimeout(20_000) { library.state.first { it != null && !it.running }!! }
            state.media.map { it.path.toString().removePrefix("$album/") }.toSet()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun allFilesGoesIntoHiddenFoldersOnlyWhenAsked() {
        assertEquals(setOf("a.jpg", "trips/b.jpg"), search(album))
        assertTrue(server.lists.none { it.contains(".private") || it.contains("Windows") })
        // An album that is a hidden folder shows everything it has.
        assertEquals(setOf(".private/c.jpg", ".private/deep/d.jpg"), search(album.child(".private")))
        show = true
        assertEquals(
            setOf("a.jpg", "marked.jpg", "trips/b.jpg", ".private/c.jpg", ".private/deep/d.jpg", "Windows/e.jpg"),
            search(album),
        )
        assertTrue(server.lists.none { it.contains("@eaDir") || it.contains("#recycle") })
    }
}
