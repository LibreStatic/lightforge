package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Thumbnails of photos and videos whose names have no ending, or the one of something else. */
class RemoteWrongEndingTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val server = FakeServer()
    private val sessions = RemoteSessions { _, _ -> server.connect() }
    private val made = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
    private var readTypes = true

    private val video = container("isom", "mp42")
    private val types by lazy { RemoteFileTypes(folder.newFolder(), sessions) }
    private val folders by lazy { RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()), types, { readTypes }) }
    private val store by lazy { RemoteThumbnailStore(folder.newFolder(), RemoteCache(1_000_000)) }

    /** Like the real one: a picture only comes out when the file is read as what it is. */
    private val maker =
        object : RemoteThumbnailMaker {
            override fun fromFile(file: java.io.File, ref: RemoteMediaRef, turn: RemoteTurn) = RemoteThumbnail(ByteArray(1), full = true)

            override fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail? = null

            override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                val head = browser.open(ref.path).use { file -> ByteArray(2).also { file.read(0, it, 0, 2) } }
                val photo = head[0] == JpegHead[0] && head[1] == JpegHead[1]
                val right = photo == (ref.kind == MediaKind.Image)
                if (right) made += ref.name to ref.mimeType
                return RemoteThumbnail(ByteArray(if (right) 10 else 0), full = true)
            }
        }

    private val thumbnails by lazy { RemoteThumbnails(sessions, store, maker, retyped = folders::realType) }

    @After fun stop() = scope.cancel()

    private fun ref(name: String, type: String) =
        RemoteMediaRef(
            "s", RemotePath.parse("/a/$name"), server.entries.getValue("/a/$name")!!.size.toLong(), 5,
            RemoteMediaTypes.kindOf(type), type,
        )

    private val full = RemoteThumbnailEffort(embedded = true, full = true)

    private fun thumbnail(ref: RemoteMediaRef) = thumbnails.obtain(ref, needFull = false, full)!!

    @Test
    fun aFileNamedAsSomethingElseGetsItsThumbnailWithoutBeingOpened() {
        server.file("/a/photo.mp4", JpegHead, date = 5)
        server.file("/a/clip.jpg", video, date = 5)
        for ((name, named, real) in listOf(Triple("photo.mp4", "video/mp4", "image/jpeg"), Triple("clip.jpg", "image/jpeg", "video/mp4"))) {
            assertTrue(name, !thumbnail(ref(name, named)).isEmpty)
            assertEquals(name to real, made.last())
            val asked = server.opened.size
            assertTrue(name, !thumbnail(ref(name, named)).isEmpty)
            assertEquals("nothing is read again", asked, server.opened.size)
        }
    }

    /** What a tap on a tile that is still being checked does before the viewer opens. */
    @Test
    fun aTappedFileJoinsTheFolderAsWhatItIsAndTheViewerHasTheOthers() {
        server.file("/a/a.jpg", JpegHead, date = 5)
        server.file("/a/z.jpg", JpegHead, date = 5)
        server.file("/a/photo.mp4", JpegHead, date = 5)
        server.file("/a/clip.jpg", video, date = 5)
        server.file("/a/IMG_1", JpegHead, date = 5)
        val path = RemotePath.parse("/a")
        var content = folders.read("s", path, RemoteMediaSort.Newest).content
        for ((name, named, kind) in listOf(
            Triple("IMG_1", "application/octet-stream", MediaKind.Image),
            Triple("photo.mp4", "video/mp4", MediaKind.Image),
            Triple("clip.jpg", "image/jpeg", MediaKind.Video),
        )) {
            val tapped = ref(name, named)
            val real = folders.realType(tapped, mayRead = true, RemoteTurn.First)!!
            assertEquals(name, kind, real.kind)
            content = content.found(path, tapped, real)
            val here = content.media.filter { it.name == name }
            assertEquals(name, listOf(kind), here.map { it.kind })
            val around = content.media.near(here.single(), reach = 300).map { it.name }
            assertTrue("$name among $around", around.containsAll(listOf(name, "a.jpg", "z.jpg")))
        }
    }

    @Test
    fun aDamagedFileIsLookedAtOnlyOnce() {
        server.file("/a/broken.jpg", ByteArray(20), date = 5)
        assertTrue(thumbnail(ref("broken.jpg", "image/jpeg")).isEmpty)
        val asked = server.opened.size
        assertTrue(thumbnail(ref("broken.jpg", "image/jpeg")).isEmpty)
        assertEquals(asked, server.opened.size)
    }

    @Test
    fun withTheSettingOffTheNameCounts() {
        readTypes = false
        server.file("/a/photo.mp4", JpegHead, date = 5)
        assertTrue(thumbnail(ref("photo.mp4", "video/mp4")).isEmpty)
        assertEquals(1, server.opened.size)
    }

    @Test
    fun loadAheadMakesThemAlsoInTheFoldersBelow() {
        server.file("/a/b/IMG_1", JpegHead, date = 5)
        server.file("/a/b/photo.bak", JpegHead, date = 5)
        server.file("/a/b/photo.mp4", JpegHead, date = 5)
        server.file("/a/b/clip.jpg", video, date = 5)
        server.file("/a/b/notes", "hello".toByteArray(), date = 5)
        val cache = RemoteCache(1_000_000).also { it.measure() }
        val loadAhead = RemoteLoadAhead(scope, Dispatchers.IO, folders, thumbnails, { true }, cache = cache)
        loadAhead.enter("s", RemotePath.parse("/a"), levels = 2)
        runBlocking { withTimeout(10_000) { loadAhead.state.first { it?.status == RemoteLoadAheadState.Status.Done } } }
        assertEquals(
            listOf("IMG_1" to "image/jpeg", "clip.jpg" to "video/mp4", "photo.bak" to "image/jpeg", "photo.mp4" to "image/jpeg"),
            made.sortedBy { it.first },
        )
        // Each one once to say what it is, and the photos and videos once more for the thumbnail.
        assertEquals(9, server.opened.size)
    }

    @Test
    fun theTileOfAFolderShowsPhotosWithoutAnEnding() {
        server.file("/a/b/IMG_1", JpegHead, date = 5)
        server.file("/a/b/IMG_2", JpegHead, date = 5)
        val root = RemotePath.parse("/a")
        val found = folders.previews("s", root, RemotePath.parse("/a/b"), read = true, link = false)
        assertEquals(listOf("IMG_1", "IMG_2"), found.map { it.name }.sorted())
    }
}
