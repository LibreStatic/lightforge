package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Nothing goes on by itself with a server while no screen of the app is there. */
class RemoteInUseTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inUse = RemoteInUse()
    private val server = FakeServer()
    private val sessions = RemoteSessions(inUse = inUse) { _, _ -> server.connect() }
    private val album = RemotePath.parse("/a")
    private val folders by lazy { RemoteFolders(sessions, RemoteFolderCache(folder.newFolder())) }
    private val cache = RemoteCache(100_000_000)
    private val originals by lazy { RemoteOriginals(folder.newFolder(), sessions, cache, freeBytes = { 100_000_000_000 }) }
    private val decoded = CopyOnWriteArrayList<String>()
    private val decodes = RemoteDecodes(2, inUse)

    /** Reads all of the file, as for a photo without a small one inside. */
    private val maker =
        object : RemoteThumbnailMaker {
            override fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail? = null

            override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                browser.open(ref.path).use { file ->
                    val buffer = ByteArray(10_000)
                    var at = 0L
                    while (at < file.size) at += file.read(at, buffer, 0, buffer.size).also { Thread.sleep(1) }
                }
                return made(ref, turn)
            }

            override fun fromFile(file: File, ref: RemoteMediaRef, turn: RemoteTurn) = made(ref, turn)

            private fun made(ref: RemoteMediaRef, turn: RemoteTurn) =
                decodes.run(turn) {
                    decoded += ref.name
                    RemoteThumbnail(ByteArray(10), full = true)
                }
        }

    private val auto by lazy {
        RemoteAutoLoader(
            scope, Dispatchers.IO, originals, null, cache, { RemoteAlbumSettings().autoLoad(RemoteNetwork.Wifi) }, { true }, { false }, inUse = inUse,
        )
    }

    private val store by lazy { RemoteThumbnailStore(folder.newFolder(), cache).also { originals; cache.measure() } }

    private fun ahead(keep: Boolean = false): RemoteLoadAhead {
        val thumbnails = RemoteThumbnails(sessions, store, maker, originals, wanted = { ref, turn -> if (keep) auto.wants(ref, turn) else null })
        return RemoteLoadAhead(scope, Dispatchers.IO, folders, thumbnails, { true }, cache = cache)
    }

    @After
    fun stop() {
        inUse.set(true)
        scope.cancel()
    }

    private fun until(what: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!what()) {
            assertTrue("timed out", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    /** What reached the server or was decoded, until now. */
    private fun work() = listOf<Any>(server.asked.size, server.sent.get(), server.connections.get(), decoded.size)

    private fun leaveAndCheck() {
        inUse.set(false)
        Thread.sleep(1_000)
        val then = work()
        assertEquals("every connection is closed", 0, server.open.get())
        Thread.sleep(1_000)
        assertEquals("nothing else happens", then, work())
    }

    @Test
    fun loadingAheadStopsAndGoesOnWhereItWas() {
        repeat(200) { server.file("/a/%03d.jpg".format(it), ByteArray(50_000)) }
        val ahead = ahead()
        ahead.enter("s", album, levels = 1)
        until { decoded.size > 20 }
        repeat(2) {
            leaveAndCheck()
            val before = decoded.size
            inUse.set(true)
            until { decoded.size > before + 10 }
        }
        until { ahead.state.value?.status == RemoteLoadAheadState.Status.Done }
        assertEquals(200, ahead.state.value!!.done)
        assertEquals("each one once", 200, decoded.toSet().size)
        assertEquals(200, decoded.size)
        assertEquals("the folder is not read again", 1, server.lists.size)
        assertTrue("only what was halfway is read again: ${server.opened.size}", server.opened.size <= 204)
    }

    /** The app can be started without a screen, for example by another app that opens a shared photo. */
    @Test
    fun whatWasLeftWaitsForAScreen() {
        repeat(20) { server.file("/a/%03d.jpg".format(it), ByteArray(50_000)) }
        val left = folder.newFolder().resolve("ahead")
        val before = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        fun ahead(on: CoroutineScope) =
            RemoteLoadAhead(on, Dispatchers.IO, folders, RemoteThumbnails(sessions, store, maker, originals), { true }, cache = cache, pendingFile = left)
        ahead(before).enter("s", album, levels = 1)
        until { decoded.size >= 5 }
        inUse.set(false)
        before.cancel()
        Thread.sleep(500)

        val again = ahead(scope)
        again.resume()
        again.changed()
        leaveAndCheck()
        assertTrue("${decoded.size}", decoded.size < 20)
        inUse.set(true)
        until { again.state.value?.status == RemoteLoadAheadState.Status.Done }
        assertEquals(20, decoded.toSet().size)
    }

    @Test
    fun goingThroughAnAlbumStopsAndGoesOn() {
        repeat(120) { server.file("/a/f%03d/1.jpg".format(it)) }
        server.before = { Thread.sleep(10) }
        val library = RemoteLibrary(scope, Dispatchers.IO, folders, sessions, { false })
        library.open("s", album)
        until { server.lists.size > 20 }
        leaveAndCheck()
        assertEquals("nothing is told as a problem", null, library.state.value!!.problem)
        inUse.set(true)
        until { library.state.value!!.complete }
        assertEquals(120, library.state.value!!.media.size)
        assertTrue("it does not start over: ${server.lists.size}", server.lists.size <= 121 + 6)
    }

    @Test
    fun aDownloadGoesOnFromWhereItWas() {
        val ref = RemoteMediaRef("s", RemotePath.parse("/a/big.jpg"), 3_000_000, 0, MediaKind.Image)
        server.file("/a/big.jpg", ByteArray(3_000_000))
        server.onSent = { _, _ -> Thread.sleep(50) }
        store
        auto.look(RemoteInView(listOf(ref)))
        until { server.sent.get() > 1_000_000 }
        leaveAndCheck()
        inUse.set(true)
        until { originals.has(ref) }
        assertTrue("${server.sent.get()}", server.sent.get() <= 3_000_000 + 512 * 1024)
    }

    @Test
    fun whatThePersonAskedForGoesOn() {
        val ref = RemoteMediaRef("s", RemotePath.parse("/a/big.jpg"), 3_000_000, 0, MediaKind.Image)
        server.file("/a/big.jpg", ByteArray(3_000_000))
        server.onSent = { _, _ -> Thread.sleep(50) }
        store
        val download = thread { originals.fetch(ref) {} }
        until { server.sent.get() > 0 }
        inUse.set(false)
        download.join(10_000)
        assertTrue(originals.has(ref))
        assertEquals(1, server.connections.get())
        // Also one that begins then.
        sessions.lease("s").use { it.browser.stat(album) }
    }

    @Test
    fun whatBeginsWithoutAScreenWaitsForOne() = runBlocking {
        server.file("/a/1.jpg")
        inUse.set(false)
        val read = async(Dispatchers.IO) { folders.loadLast("s", album) }
        val other = async(Dispatchers.IO) { folders.load("s", RemotePath.parse("/")) }
        Thread.sleep(300)
        assertEquals(0, server.connections.get())
        inUse.set(true)
        assertEquals(1, withTimeout(5_000) { read.await() }.media.size)
        withTimeout(5_000) { other.await() }
        Unit
    }

    @Test
    fun realProblemsAreStillTold() {
        server.failConnect = RemoteFailure.AUTHENTICATION
        assertEquals(RemoteFailure.AUTHENTICATION, assertThrows(RemoteStorageException::class.java) { folders.load("s", album) }.failure)
        assertThrows(IOException::class.java) { inUse.whileInUse<Unit> { throw IOException("the file") } }
    }

    @Test
    fun turningThePhoneOrOpeningAnotherScreenOfTheAppIsNotLeaving() {
        val later = mutableListOf<() -> Unit>()
        val app = RemoteInUse(false)
        val screens = RemoteInUse.Screens(app) { _, what -> later += what }
        screens.started()
        assertTrue(app.now)
        screens.started()
        screens.stopped(turning = false)
        assertEquals("another one is over it", 0, app.leaves)
        screens.stopped(turning = true)
        screens.started()
        later.forEach { it() }
        assertEquals(0, app.leaves)
        assertTrue(app.now)
        screens.stopped(turning = false)
        assertFalse(app.now)
        screens.started()
        screens.stopped(turning = true)
        later.last()()
        assertFalse("it did not come back", app.now)
    }

    /** What the server sent against what stayed, for a folder that is loaded ahead and then looked at. */
    @Test
    fun aPhotoIsAskedForOnlyOnce() {
        val refs = List(40) { RemoteMediaRef("s", RemotePath.parse("/a/%02d.jpg".format(it)), 300_000, 0, MediaKind.Image) }
        refs.forEach { server.file(it.path.toString(), ByteArray(300_000)) }
        fun seeAll(keep: Boolean): Long {
            server.sent.set(0)
            cache.clear()
            val ahead = ahead(keep)
            ahead.enter("s", album, levels = 1)
            until { ahead.state.value?.status == RemoteLoadAheadState.Status.Done }
            refs.chunked(10).forEach { group ->
                auto.look(RemoteInView(group))
                until { group.all(originals::has) }
            }
            auto.close()
            return server.sent.get()
        }
        store
        assertEquals("as it was", 2 * 40 * 300_000L, seeAll(keep = false))
        assertEquals(40 * 300_000L, seeAll(keep = true))
    }
}
