package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteLibraryTest {
    @get:Rule val temporary = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob())
    private val server = FakeServer()
    private val directory by lazy { temporary.newFolder() }

    @After fun end() = scope.cancel()

    private fun library(limits: RemoteLibrary.Limits = quick(), server: FakeServer = this.server): RemoteLibrary {
        val sessions = RemoteSessions(waits = listOf(0L), patience = emptyList()) { _, _ -> server.connect() }
        val folders =
            RemoteFolders(sessions, RemoteFolderCache(directory.resolve("f")), RemoteFileTypes(directory.resolve("t"), sessions))
        return RemoteLibrary(
            scope, Dispatchers.IO, folders, sessions, { true }, limits,
        )
    }

    private fun quick(files: Int = 100_000) = RemoteLibrary.Limits(files = files, retryMillis = 20, publishMillis = 10, quietMillis = 0)

    private fun RemoteLibrary.result(connection: String = "s", root: String = "/", again: Boolean = false): RemoteLibraryState = runBlocking {
        val folder = RemotePath.parse(root)
        open(connection, folder, again)
        withTimeout(20_000) { state.first { it != null && it.root == folder && !it.running }!! }
    }

    private fun RemoteLibraryState.paths() = media.map { it.path.toString() }.sorted()

    @Test
    fun findsEverythingWhateverItsNameSays() {
        for (concurrent in listOf(true, false)) {
            val server = FakeServer(concurrent)
            server.file("/a.jpg", JpegHead)
            server.file("/trips/2024/b.txt", JpegHead)
            server.file("/trips/2024/deep/er/c", container("isom"))
            server.file("/trips/notes.txt", "nothing".toByteArray())
            server.file("/trips/fake.jpg", "%PDF-1".toByteArray())
            val state = library(server = server).result("s$concurrent")
            assertEquals(listOf("/a.jpg", "/trips/2024/b.txt", "/trips/2024/deep/er/c"), state.paths())
            assertTrue(state.complete)
            assertEquals(0, state.checking)
            assertEquals(emptyList<Any>(), state.leftOut)
        }
    }

    @Test
    fun saysWhatIsNewSinceTheLastTime() {
        server.file("/a.jpg", JpegHead)
        server.file("/trips/b.jpg", JpegHead)
        val library = library()
        assertEquals("the first time everything would be new", null, library.result().news)
        server.file("/trips/c.jpg", JpegHead)
        server.file("/new/d.jpg", JpegHead)
        val state = library.result(again = true)
        assertEquals(2, state.news?.added)
        assertTrue(state.updatedAtMillis > 0)
        assertEquals("who asked is told that there is nothing", 0, library.result(again = true).news?.added)
    }

    @Test
    fun linksThatLeadBackDoNotRepeatPhotosNorGoOnForever() {
        repeat(3) { server.file("/album/p$it.jpg", JpegHead + it.toByte(), date = 100L + it) }
        server.file("/album/inside/q.jpg", JpegHead, date = 50)
        server.entries["/album/inside/back"] = null
        server.dates["/album/inside/back"] = 7
        server.links["/album/inside/back"] = "/album"
        val state = library().result()
        assertEquals(listOf("/album/inside/q.jpg", "/album/p0.jpg", "/album/p1.jpg", "/album/p2.jpg"), state.paths())
        assertTrue(server.lists.size < 10)
    }

    @Test
    fun saysWhichFoldersItCouldNotOpen() {
        server.file("/open/a.jpg", JpegHead)
        server.file("/closed/b.jpg", JpegHead)
        server.forbidden += "/closed"
        val state = library().result()
        assertEquals(listOf("/open/a.jpg"), state.paths())
        assertEquals(listOf(RemoteLeftOut(RemotePath.parse("/closed"), RemoteLeftOut.Reason.NotAllowed)), state.leftOut)
        assertTrue(state.complete)
    }

    /** The server of someone who added only Pictures: around it there are more photos and other albums. */
    private fun home() {
        server.file("/home/ana/Pictures/a.jpg", JpegHead)
        server.file("/home/ana/Pictures/Screenshots/b.png", JpegHead)
        server.file("/home/ana/Pictures/Screenshots/old/c", JpegHead)
        server.file("/home/ana/Pictures 2/no.jpg", JpegHead)
        server.file("/home/ana/Documents/no.jpg", JpegHead)
        server.file("/home/ana/no.jpg", JpegHead)
        server.file("/srv/no.jpg", JpegHead)
    }

    private val pictures = "/home/ana/Pictures"
    private val inPictures = listOf("$pictures/Screenshots/b.png", "$pictures/Screenshots/old/c", "$pictures/a.jpg")

    private fun assertOnlyAskedInside(root: String) {
        val folder = RemotePath.parse(root)
        assertTrue(server.asked.isNotEmpty())
        assertEquals(emptyList<String>(), server.asked.toList().filterNot { folder.contains(RemotePath.parse(it)) })
    }

    @Test
    fun neverAsksForAnythingOutsideTheAlbum() {
        home()
        val state = library().result(root = pictures)
        assertEquals(inPictures, state.paths())
        assertTrue(state.complete)
        assertEquals(3, state.folders)
        assertOnlyAskedInside(pictures)
    }

    @Test
    fun aFailureDoesNotLookOutsideTheAlbumEither() {
        home()
        // One folder never answers, so the search asks whether the server is still there.
        server.before = { if (it.endsWith("/old")) throw RemoteStorageException(RemoteFailure.CONNECTION) }
        library().result(root = pictures)
        assertOnlyAskedInside(pictures)

        server.before = {}
        server.asked.clear()
        server.forbidden += pictures
        val state = library().result("other", pictures)
        assertEquals(RemoteProblem.Permission, state.problem)
        assertEquals(emptyList<String>(), state.paths())
        assertOnlyAskedInside(pictures)
    }

    @Test
    fun linksOutOfTheAlbumAreNotFollowedAndAreMentioned() {
        home()
        server.tellsLinks = true
        for ((name, target) in listOf("everything" to "/", "above" to "/home/ana", "beside" to "/home/ana/Documents")) {
            server.entries["$pictures/$name"] = null
            server.links["$pictures/$name"] = target
        }
        val library = library()
        val state = library.result(root = pictures)
        assertEquals(inPictures, state.paths())
        assertEquals(
            listOf("above", "beside", "everything").map { RemoteLeftOut(RemotePath.parse("$pictures/$it"), RemoteLeftOut.Reason.Link) },
            state.leftOut.sortedBy { it.path.toString() },
        )
        assertTrue(server.lists.none { path -> server.links.keys.any { path.startsWith(it) } })

        // Nor when a change is said to have been made there.
        library.refresh("s", listOf(RemotePath.parse("$pictures/beside"), RemotePath.parse("/home/ana/Documents")))
        library.refresh("s", listOf(RemotePath.parse("$pictures/Screenshots")))
        runBlocking { withTimeout(5_000) { while (server.lists.count { it == "$pictures/Screenshots" } < 2) delay(5) } }
        assertEquals(inPictures, library.state.value!!.paths())
        assertTrue(server.lists.none { path -> server.links.keys.any { path.startsWith(it) } })

        // Nor from what was saved, without a connection.
        server.failConnect = RemoteFailure.CONNECTION
        assertEquals(inPictures, library().result(root = pictures).paths())
    }

    @Test
    fun linksTheServerDoesNotTellAboutNeverMakeItGoOnForever() {
        for (dated in listOf(true, false)) {
            val server = FakeServer()
            fun date(day: Long) = if (dated) day else 0
            fun link(path: String, target: String) {
                server.entries[path] = null
                server.links[path] = target
                server.dates[path] = date(9)
            }
            repeat(3) { server.file("$pictures/p$it.jpg", JpegHead + it.toByte(), date(1L + it)) }
            server.file("/home/ana/Documents/scan.jpg", JpegHead, date(5))
            // Above the album, which holds the album again; two that lead to each other; and one to itself.
            link("$pictures/above", "/home/ana")
            link("$pictures/one", "$pictures/two")
            link("$pictures/two/back", "$pictures/one")
            server.entries["$pictures/two"] = null
            link("$pictures/self", "$pictures/self")
            val state = library(server = server).result("dated $dated", pictures)
            assertTrue(state.complete)
            assertFalse(state.full)
            assertTrue("${server.lists.size} folders", server.lists.size < if (dated) 20 else 400)
            assertTrue(server.asked.all { RemotePath.parse(pictures).contains(RemotePath.parse(it)) })
            // Seen through such a link the rest looks like part of the album; the album itself is not repeated.
            if (dated) {
                assertEquals(
                    listOf("$pictures/above/Documents/scan.jpg", "$pictures/p0.jpg", "$pictures/p1.jpg", "$pictures/p2.jpg"),
                    state.paths(),
                )
            }
        }
    }

    @Test
    fun whatWasSavedOfTheRestOfTheServerIsNotShown() {
        home()
        val library = library()
        assertEquals(7, library.result().media.size)
        server.asked.clear()
        assertEquals(inPictures, library.result(root = pictures).paths())
        assertEquals(inPictures, library.result(root = pictures, again = true).paths())
        assertOnlyAskedInside(pictures)
        assertEquals(listOf("/home/ana/Documents/no.jpg"), library.result(root = "/home/ana/Documents").paths())

        // The app was closed and there is no connection: only what is saved can be shown.
        server.failConnect = RemoteFailure.CONNECTION
        assertEquals(inPictures, library().result(root = pictures).paths())
    }

    @Test
    fun skipsTheSystemOfTheServer() {
        server.file("/etc/logo.png", JpegHead)
        server.file("/usr/share/icon.png", JpegHead)
        server.file("/var/media/a.jpg", JpegHead)
        server.file("/home/me/b.jpg", JpegHead)
        val state = library().result()
        assertEquals(listOf("/home/me/b.jpg"), state.paths())
        assertTrue(state.leftOut.all { it.reason == RemoteLeftOut.Reason.System })
        assertEquals(3, state.leftOut.size)
        // An album in one of them is still an album.
        assertEquals(listOf("/var/media/a.jpg"), library().result(root = "/var/media").paths())
    }

    @Test
    fun goesOnAfterAShortCut() {
        repeat(20) { server.file("/f$it/a.jpg", JpegHead) }
        val requests = AtomicInteger()
        server.before = { if (requests.incrementAndGet() == 6) server.generation++ }
        val state = library().result()
        assertEquals(20, state.media.size)
        assertTrue(state.complete)
    }

    @Test
    fun keepsWhatItFoundWhenTheServerGoesAwayAndGoesOnLater() {
        repeat(20) { server.file("/f$it/a.jpg", JpegHead) }
        val requests = AtomicInteger()
        server.before = { if (requests.incrementAndGet() > 8) throw RemoteStorageException(RemoteFailure.CONNECTION) }
        val library = library()
        val cut = library.result()
        assertEquals(RemoteProblem.Connection, cut.problem)
        assertFalse(cut.complete)
        assertTrue(cut.media.isNotEmpty())
        server.before = {}
        library.open("s", RemotePath.Root)
        val whole = runBlocking { withTimeout(20_000) { library.state.first { it!!.complete }!! } }
        assertEquals(20, whole.media.size)
        assertTrue(whole.generation > cut.generation)
    }

    @Test
    fun showsWhatWasSavedWithoutAConnection() {
        server.file("/a/one.txt", JpegHead)
        library().result()
        server.failConnect = RemoteFailure.CONNECTION
        val state = library().result()
        assertEquals(listOf("/a/one.txt"), state.paths())
        assertEquals(RemoteProblem.Connection, state.problem)
    }

    @Test
    fun forgetsWhatIsNoLongerThere() {
        server.file("/a/one.jpg", JpegHead)
        server.file("/b/two.jpg", JpegHead)
        val library = library()
        library.result()
        server.entries.keys.filter { it.startsWith("/b") }.forEach(server.entries::remove)
        library.open("s", RemotePath.Root, again = true)
        val state = runBlocking { withTimeout(20_000) { library.state.first { it!!.complete }!! } }
        assertEquals(listOf("/a/one.jpg"), state.paths())
    }

    @Test
    fun whatIsGoneLeavesBeforeEveryFileIsLookedAt() {
        server.file("/old/x.jpg", JpegHead)
        server.file("/a.jpg", JpegHead)
        library().result()
        server.entries -= listOf("/old/x.jpg", "/old")
        server.file("/slow.jpg", JpegHead)
        val answer = CountDownLatch(1)
        server.before = { if (it == "/slow.jpg") answer.await() }
        val library = library()
        try {
            library.open("s", RemotePath.Root, again = true)
            val state = runBlocking { withTimeout(5_000) { library.state.first { it!!.listed && it.paths().size == 2 }!! } }
            assertEquals(listOf("/a.jpg", "/slow.jpg"), state.paths())
            assertTrue(state.running && state.checking > 0)
        } finally {
            answer.countDown()
        }
    }

    @Test
    fun saysWhenThereIsMoreThanItCanShow() {
        repeat(5) { folder -> repeat(10) { server.file("/f$folder/$it.jpg", JpegHead) } }
        val state = library(limits = quick(files = 25)).result()
        assertTrue(state.full)
        assertEquals(25, state.media.size)
    }

    @Test
    fun aWrongPasswordIsNotTriedAgain() {
        server.failConnect = RemoteFailure.AUTHENTICATION
        assertEquals(RemoteProblem.Password, library().result().problem)
    }

    @Test
    fun audioIsAListOfItsOwn() {
        val photos = RemoteLibraryView().toggled(PhotosFilter.Photos).toggled(PhotosFilter.Videos)
        assertEquals(setOf(PhotosFilter.Photos, PhotosFilter.Videos), photos.filters)
        assertEquals(setOf(PhotosFilter.Audio), photos.toggled(PhotosFilter.Audio).filters)
        assertEquals(setOf(PhotosFilter.Photos), photos.toggled(PhotosFilter.Audio).toggled(PhotosFilter.Photos).filters)
        assertEquals(emptySet<PhotosFilter>(), photos.toggled(PhotosFilter.All).filters)
    }

    @Test
    fun whatGoesOnByItselfSaysNothingWhileTheServerIsAwayForAMoment() {
        repeat(20) { server.file("/f$it/a.jpg", JpegHead) }
        val requests = AtomicInteger()
        server.before = { if (requests.incrementAndGet() > 8) throw RemoteStorageException(RemoteFailure.CONNECTION) }
        val library = library(limits = RemoteLibrary.Limits(retryMillis = 20, publishMillis = 10, quietMillis = 60_000))
        val told = java.util.concurrent.CopyOnWriteArrayList<RemoteProblem>()
        val watch = scope.launch { library.state.collect { it?.problem?.let(told::add) } }
        library.open("s", RemotePath.Root)
        Thread.sleep(500)
        assertTrue(library.state.value!!.running)
        server.before = {}
        val whole = runBlocking { withTimeout(20_000) { library.state.first { it!!.complete }!! } }
        assertEquals(20, whole.media.size)
        watch.cancel()
        assertEquals(emptyList<RemoteProblem>(), told.toList())
    }

    @Test
    fun theMessageGoesAwayByItselfWhenTheServerIsBack() {
        server.file("/a/1.jpg", JpegHead)
        server.failConnect = RemoteFailure.CONNECTION
        val library = library()
        assertEquals("the person opened it", RemoteProblem.Connection, library.result().problem)
        server.failConnect = null
        val whole = runBlocking { withTimeout(20_000) { library.state.first { it!!.complete }!! } }
        assertEquals(1, whole.media.size)
        assertEquals(null, whole.problem)
    }
}
