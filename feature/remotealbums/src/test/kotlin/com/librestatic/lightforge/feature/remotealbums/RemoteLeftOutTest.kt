package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A folder that the person left out of an album is never listed nor read. */
class RemoteLeftOutTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private val album = RemotePath.parse("/fotos")
    private val private = album.child("private")
    private var out = setOf(private)
    private val sessions = RemoteSessions { _, _ -> server.connect() }
    private val folders by lazy {
        RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()), leftOut = { if (it == "s") out else emptySet() })
    }

    @Before
    fun fill() {
        server.file("$album/trips/b.jpg")
        server.file("$private/c.jpg")
        server.file("$private/deep/d.jpg")
    }

    private fun assertNeverAsked() =
        assertTrue(server.asked.toString(), (server.asked + server.lists + server.opened).none { it.startsWith("$private") })

    @Test
    fun itsTileHasNoPreviews() {
        assertEquals(emptyList<RemoteMediaRef>(), folders.previews("s", album, private, read = true, link = false))
        assertEquals(emptyList<RemoteMediaRef>(), folders.previews("s", album, private.child("deep"), read = true, link = false))
        assertNeverAsked()
    }

    private fun withScope(block: suspend (CoroutineScope) -> Unit): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(20_000) { block(scope) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun itIsInNoListingAndGivesNoPicture() {
        assertEquals(listOf("trips"), folders.load("s", album).folders.map { it.name })
        assertEquals(listOf("trips"), folders.saved("s", album)!!.folders.map { it.name })
        assertEquals("b.jpg", folders.cover("s", album, read = true, link = false)?.name)
        assertNeverAsked()
        assertEquals("another server", listOf("private", "trips"), folders.load("t", album).folders.map { it.name })
    }

    @Test
    fun choosingFoldersStillShowsItToBringItBack() {
        assertEquals(listOf("private", "trips"), folders.load("s", album, all = true).choices(withLinks = true).map { it.name })
        assertEquals("the album does not change", listOf("trips"), folders.load("s", album, maxAgeMillis = 60_000).folders.map { it.name })
        out = emptySet()
        assertEquals(listOf("private", "trips"), folders.saved("s", album)!!.folders.map { it.name })
    }

    @Test
    fun allFilesDoesNotGoIntoIt() = withScope { scope ->
        val library = RemoteLibrary(scope, Dispatchers.IO, folders, sessions, { true })
        library.open("s", album)
        val state = library.state.first { it != null && !it.running }!!
        assertEquals(listOf("b.jpg"), state.media.map { it.name })
        // Also after something changed in it from somewhere else.
        library.refresh("s", listOf(private, private.child("deep")))
        delay(300)
        assertEquals(listOf("b.jpg"), library.state.value!!.media.map { it.name })
        assertNeverAsked()

        // The same steps do find it where it was not left out.
        library.open("t", album)
        library.state.first { it?.connectionId == "t" && !it.running }
        server.file("$private/new.jpg")
        library.refresh("t", listOf(private))
        library.state.first { state -> state!!.media.any { it.name == "new.jpg" } }
    }

    @Test
    fun theTreeDoesNotShowIt() = withScope { scope ->
        val tree = RemoteFolderTree(scope, Dispatchers.IO, folders)
        tree.enter("s", album, album)
        tree.know("s", album, folders.load("s", album))
        assertEquals(listOf(album, album.child("trips")), tree.state.value!!.rows.map { it.path })
        assertNeverAsked()
    }

    /** An album can be a folder inside one that was left out of another. */
    @Test
    fun anAlbumInsideItOpens() {
        val deep = private.child("deep")
        assertEquals(listOf("d.jpg"), folders.load("s", deep).media.map { it.name })
        assertTrue(folders.isLeftOut("s", album, deep))
        assertFalse(folders.isLeftOut("s", deep, deep))
    }

    @Test
    fun aLinkDoesNotLeadIntoIt() {
        server.tellsLinks = true
        server.entries["$album/way"] = null
        server.links["$album/way"] = "$private"
        server.says["$album/way"] = "private"
        assertEquals(listOf("way"), folders.load("s", album).links.map { it.name })
        assertNull(folders.follow("s", album, album.child("way")))
        assertNeverAsked()
        out = out + album.child("way")
        assertEquals("the link can be left out too", emptyList<String>(), folders.load("s", album).links.map { it.name })
    }

    @Test
    fun noThumbnailsAreMadeAheadOfTime() = withScope { scope ->
        val made = java.util.concurrent.CopyOnWriteArrayList<String>()
        val maker =
            object : RemoteThumbnailMaker {
                override fun fromFile(file: java.io.File, ref: RemoteMediaRef, turn: RemoteTurn) = RemoteThumbnail(ByteArray(1), full = true)

            override fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail? = null

                override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                    made += ref.path.toString()
                    return RemoteThumbnail(ByteArray(10), full = true)
                }
            }
        val cache = RemoteCache(1_000_000)
        val store = RemoteThumbnailStore(folder.newFolder(), cache)
        cache.measure()
        val loadAhead = RemoteLoadAhead(scope, Dispatchers.IO, folders, RemoteThumbnails(sessions, store, maker), { true })
        loadAhead.enter("s", album, levels = 5)
        loadAhead.state.first { it != null && it.status != RemoteLoadAheadState.Status.Running }
        assertEquals(listOf("$album/trips/b.jpg"), made.toList())
        assertNeverAsked()
    }
}
