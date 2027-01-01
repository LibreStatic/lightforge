package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How many connections thumbnails get, and the one that stays for what the person opens. */
class RemoteConnectionsTest {
    private var most = 0
    private val held = mutableListOf<CountDownLatch>()
    private val thumbnailTask = RemoteTask(RemoteActivity.Thumbnails, RemotePath.parse("/a"))

    private fun sessions(server: FakeServer, allowed: Int = Int.MAX_VALUE, refusal: RemoteFailure = RemoteFailure.AUTHENTICATION) =
        RemoteSessions(limit = { most }, patience = emptyList()) { _, _ ->
            if (server.open.get() >= allowed) throw RemoteStorageException(refusal)
            server.connect()
        }

    @After fun release() = held.forEach { it.countDown() }

    /** Holds a lease from another thread until [end] is counted down. */
    private class Held(val got: CountDownLatch = CountDownLatch(1), val end: CountDownLatch = CountDownLatch(1)) {
        @Volatile var browser: Any? = null
        @Volatile var error: Throwable? = null

        fun has(millis: Long = 5_000) = got.await(millis, TimeUnit.MILLISECONDS)
    }

    private fun RemoteSessions.hold(turn: RemoteTurn = RemoteTurn.Normal, task: RemoteTask? = thumbnailTask): Held {
        val held = Held()
        this@RemoteConnectionsTest.held += held.end
        thread(isDaemon = true) {
            try {
                lease("s", turn, task = task).use {
                    held.browser = it.slot
                    held.got.countDown()
                    held.end.await()
                }
            } catch (error: Throwable) {
                held.error = error
                held.got.countDown()
            }
        }
        return held
    }

    private fun RemoteSessions.person() = hold(RemoteTurn.First, RemoteTask(RemoteActivity.Photos, RemotePath.parse("/a")))

    @Test
    fun aSharedServerGetsAsManyAsChosenAndOneMoreForThePerson() {
        for (chosen in listOf(1, 4, 8)) {
            most = chosen
            val server = FakeServer()
            val sessions = sessions(server)
            val thumbnails = List(12) { sessions.hold().also { assertTrue(it.has()) } }
            assertEquals("thumbnails with $chosen", chosen, thumbnails.map { it.browser }.distinct().size)
            val person = sessions.person()
            assertTrue(person.has())
            assertFalse("apart with $chosen", person.browser in thumbnails.map { it.browser })
            assertEquals(chosen + 1, server.open.get())
            sessions.close()
        }
    }

    @Test
    fun loweringTheNumberClosesWhatIsOverAtOnceWhereIdleAndElseWhenItEnds() {
        for (concurrent in listOf(false, true)) {
            most = 8
            val server = FakeServer(concurrent = concurrent)
            val sessions = sessions(server)
            val thumbnails = List(8) { sessions.hold().also { assertTrue(it.has()) } }
            val person = sessions.person().also { assertTrue(it.has()) }
            person.end.countDown()
            assertTrue(until { sessions.open("s") == 9 && server.open.get() == 9 })
            // Half of the files are done when the person chooses Automatic.
            thumbnails.take(4).forEach { it.end.countDown() }
            Thread.sleep(200)
            most = 0
            sessions.limitsChanged()
            // Several share a connection: two with automatic. Else three: two for thumbnails and one for the person.
            val allowed = if (concurrent) 2 else 3
            assertTrue("${server.open.get()} open, concurrent $concurrent", until { server.open.get() <= 4 + 1 })
            thumbnails.drop(4).forEach { it.end.countDown() }
            assertTrue("${server.open.get()} open after, concurrent $concurrent", until { server.open.get() == allowed })
            // The person still has one at hand.
            assertTrue(sessions.person().has(2_000))
            assertEquals(allowed, server.open.get())
            sessions.close()
        }
    }

    private fun until(what: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + 5_000
        while (!what()) {
            if (System.currentTimeMillis() > end) return false
            Thread.sleep(5)
        }
        return true
    }

    @Test
    fun automaticIsAsBefore() {
        val server = FakeServer()
        val sessions = sessions(server)
        repeat(12) { assertTrue(sessions.hold().has()) }
        // Small things share one; only a whole file opens the second.
        assertEquals(1, server.open.get())
    }

    @Test
    fun oneByOneServersGetAsManyAsChosenAndThePersonNeverWaits() {
        for ((chosen, atOnce) in listOf(0 to 2, 1 to 1, 4 to 4, 8 to 8)) {
            most = chosen
            val server = FakeServer(concurrent = false)
            val sessions = sessions(server)
            val thumbnails = List(atOnce) { sessions.hold().also { assertTrue("$chosen", it.has()) } }
            assertFalse("no more than $atOnce with $chosen", sessions.hold().has(300))
            assertTrue("the person with $chosen", sessions.person().has(2_000))
            assertEquals(atOnce, thumbnails.map { it.browser }.distinct().size)
            sessions.close()
        }
    }

    @Test
    fun aRefusedConnectionIsNoErrorAndIsNotAskedForAgain() {
        for (concurrent in listOf(true, false)) {
            most = 4
            val server = FakeServer(concurrent)
            val asked = AtomicInteger()
            val sessions = RemoteSessions(limit = { most }) { _, _ ->
                asked.incrementAndGet()
                if (server.open.get() >= 2) throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
                server.connect()
            }
            val first = List(2) { sessions.hold().also { assertTrue(it.has()) } }
            val third = sessions.hold()
            if (concurrent) assertTrue(third.has()) else assertFalse(third.has(300))
            first.forEach { it.end.countDown() }
            assertTrue(third.has())
            assertEquals(null, third.error)
            repeat(3) { assertTrue(sessions.hold().also { it.end.countDown() }.has()) }
            assertEquals("asked for one more only once", 3, asked.get())
            sessions.close()
        }
    }

    @Test
    fun onTheOnlyConnectionARunningThumbnailGivesWayAndIsDoneAgain() {
        val server = FakeServer(concurrent = false)
        server.file("/a/thumb", ByteArray(1000))
        server.file("/a/tapped", ByteArray(10))
        val sessions = sessions(server, allowed = 1)
        val reading = CountDownLatch(1)
        val tapped = CountDownLatch(1)
        val done = CountDownLatch(1)
        val tries = AtomicInteger()
        val order = java.util.concurrent.CopyOnWriteArrayList<String>()
        thread(isDaemon = true) {
            sessions.use("s", task = thumbnailTask) { browser ->
                tries.incrementAndGet()
                browser.open(RemotePath.parse("/a/thumb")).use { file ->
                    var at = 0L
                    while (at < 1000) {
                        // As a reader of pictures does, which takes a failed read for the end of the file.
                        val count = try { file.read(at, ByteArray(1), 0, 1) } catch (_: java.io.IOException) { -1 }
                        if (count < 0) break
                        at += count
                        reading.countDown()
                        Thread.sleep(2)
                    }
                }
            }
            order += "thumbnail"
            done.countDown()
        }
        assertTrue(reading.await(5, TimeUnit.SECONDS))
        thread(isDaemon = true) {
            sessions.use("s", turn = RemoteTurn.First) { order += "tapped" }
            tapped.countDown()
        }
        assertTrue(tapped.await(1, TimeUnit.SECONDS))
        assertTrue(done.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("tapped", "thumbnail"), order)
        assertEquals(2, tries.get())
    }

    @Test
    fun whatIsOnScreenGetsTheNextConnectionBeforeWhatIsSavedAhead() {
        most = 1
        val server = FakeServer(concurrent = false)
        val sessions = sessions(server)
        val running = sessions.hold().also { assertTrue(it.has()) }
        val ahead = sessions.hold(RemoteTurn.Last).also { assertFalse(it.has(200)) }
        val onScreen = sessions.hold(RemoteTurn.Normal).also { assertFalse(it.has(200)) }
        running.end.countDown()
        assertTrue(onScreen.has())
        assertFalse(ahead.has(200))
        onScreen.end.countDown()
        assertTrue(ahead.has())
    }

    @Test
    fun asManyTilesAtOnceAsTheLargestNumberChosen() {
        assertEquals(3, threadsFor(listOf(0)))
        assertEquals(3, threadsFor(listOf(1, 0)))
        assertEquals(6, threadsFor(listOf(0, 6, 4)))
        assertEquals(8, threadsFor(listOf(8)))
    }

    @Test
    fun aServerOfItsOwnNumberKeepsIt() {
        val data = RemoteAlbumsData(
            settings = RemoteAlbumSettings(connections = 6),
            overrides = mapOf("own" to RemoteServerOverrides(connections = 1), "auto" to RemoteServerOverrides(connections = 0)),
        )
        assertEquals(6, data.settingsFor("s").connections)
        assertEquals(1, data.settingsFor("own").connections)
        assertEquals(0, data.settingsFor("auto").connections)
    }
}
