package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSessionsTest {
    private var time = 0L
    private val threads = Executors.newCachedThreadPool()

    @After fun stop() = threads.shutdownNow().let {}

    private fun sessions(server: FakeServer) =
        RemoteSessions(maxExclusive = 3, idleMillis = 1_000, now = { time }) { _, _ -> server.connect() }

    @Test
    fun oneConnectionServesEveryoneWhenTheProtocolAllowsIt() {
        val server = FakeServer()
        val sessions = sessions(server)
        val inside = CountDownLatch(5)
        List(5) {
                threads.submit(Callable {
                    sessions.use("a") {
                        inside.countDown()
                        inside.await(5, TimeUnit.SECONDS)
                    }
                })
            }
            .forEach { assertTrue(it.get(10, TimeUnit.SECONDS)) }
        assertEquals(1, server.connections.get())
    }

    @Test
    fun otherProtocolsGetAFewConnectionsAndTheRestWait() {
        val server = FakeServer(concurrent = false)
        val sessions = sessions(server)
        val leases = List(3) { sessions.lease("a") }
        val waiting = threads.submit(Callable { sessions.lease("a").close() })
        Thread.sleep(50)
        assertTrue(!waiting.isDone)
        leases.forEach { it.close() }
        waiting.get(5, TimeUnit.SECONDS)
        assertEquals(3, server.connections.get())
    }

    @Test
    fun aConnectionLostWhileIdleIsReplacedOnce() {
        val server = FakeServer()
        val sessions = sessions(server)
        sessions.use("a") { it.list(RemotePath.Root) }
        val lease = sessions.lease("a")
        server.generation++
        lease.close()
        sessions.use("a") { it.list(RemotePath.Root) }
        assertEquals(2, server.connections.get())
    }

    @Test
    fun aWrongPasswordIsNotTriedAgainUntilAsked() {
        val server = FakeServer().apply { failConnect = RemoteFailure.AUTHENTICATION }
        var attempts = 0
        val sessions = RemoteSessions(now = { time }) { _, _ -> attempts++; server.connect() }
        repeat(3) {
            time += 60_000
            val error = assertThrows(RemoteStorageException::class.java) { sessions.lease("a") }
            assertEquals(RemoteFailure.AUTHENTICATION, error.failure)
        }
        assertEquals(1, attempts)
        server.failConnect = null
        sessions.retry("a")
        sessions.lease("a").close()
        assertEquals(2, attempts)
    }

    @Test
    fun aServerThatDidNotAnswerIsTriedAgainAfterAWhile() {
        val server = FakeServer().apply { failConnect = RemoteFailure.CONNECTION }
        val sessions = sessions(server)
        assertThrows(RemoteStorageException::class.java) { sessions.lease("a") }
        server.failConnect = null
        assertThrows(RemoteStorageException::class.java) { sessions.lease("a") }
        time += 6_000
        sessions.lease("a").close()
    }

    @Test
    fun idleConnectionsAreClosedAndBusyOnesAreNot() {
        val server = FakeServer(concurrent = false)
        val sessions = sessions(server)
        val busy = sessions.lease("a")
        sessions.lease("a").close()
        time += 1_500
        sessions.closeIdle()
        assertEquals(1, server.open.get())
        busy.close()
        sessions.disconnect("a")
        assertEquals(0, server.open.get())
    }

    @Test
    fun aWholeFileHasItsOwnConnectionAndThumbnailsNeverWaitForIt() {
        val server = FakeServer()
        val sessions = sessions(server)
        sessions.use("a") { it.list(RemotePath.Root) }
        val file = sessions.lease("a", RemoteTurn.Last, large = true)
        val small = List(6) { sessions.lease("a", if (it == 0) RemoteTurn.First else RemoteTurn.Normal) }
        assertTrue("none shares the one of the file", small.none { it.browser === file.browser })
        val another = sessions.lease("a", RemoteTurn.Last, large = true)
        assertTrue("files go together", another.browser === file.browser)
        assertEquals("never more than two", 2, server.connections.get())
        (small + file + another).forEach { it.close() }
        time += 1_500
        sessions.closeIdle()
        assertEquals(0, server.open.get())
    }

    @Test
    fun whenTheFirstOneIsAWholeFileTheRestOpenAnother() {
        val server = FakeServer()
        val sessions = sessions(server)
        val file = sessions.lease("a", RemoteTurn.Last, large = true)
        val thumbnail = sessions.lease("a")
        assertTrue(thumbnail.browser !== file.browser)
        assertEquals(2, server.connections.get())
    }

    @Test
    fun aServerThatRefusesTheSecondOneGivesEverythingThroughTheFirst() {
        for (refusal in listOf(RemoteFailure.CONNECTION, RemoteFailure.AUTHENTICATION)) {
            val server = FakeServer()
            var attempts = 0
            val sessions = RemoteSessions(now = { time }) { _, _ -> attempts++; server.connect() }
            val first = sessions.lease("a")
            server.failConnect = refusal
            repeat(3) {
                time += 60_000
                sessions.lease("a", RemoteTurn.Last, large = true).use { assertTrue(it.browser === first.browser) }
            }
            assertEquals("it is not tried again by itself", 2, attempts)
            server.failConnect = null
            sessions.retry("a")
            sessions.lease("a", large = true).use { assertTrue(it.browser !== first.browser) }
            assertEquals(3, attempts)
        }
    }

    @Test
    fun aConnectionThatIsCutTheFirstTimeItIsUsedIsReplacedToo() {
        val server = FakeServer().apply { file("/a.jpg") }
        val sessions = sessions(server)
        var times = 0
        sessions.use("a") {
            if (times++ < 2) server.generation++
            it.list(RemotePath.Root)
        }
        assertEquals(3, server.connections.get())
        // What cannot be done twice is not.
        times = 0
        assertThrows(RemoteStorageException::class.java) {
            sessions.use("a", repeatable = false) {
                times++
                server.generation++
                it.list(RemotePath.Root)
            }
        }
        assertEquals(1, times)
    }

    @Test
    fun aConnectionThatSaysNothingIsNotGivenToAnybodyElse() {
        val server = FakeServer().apply { file("/a.jpg") }
        val sessions = sessions(server)
        var silent = true
        server.before = { if (silent) { silent = false; throw RemoteStorageException(RemoteFailure.CONNECTION) } }
        assertEquals(1, sessions.use("a") { it.list(RemotePath.Root) }.items.size)
        assertEquals("the first one is still there, and it is not used", 2, server.connections.get())
    }

    @Test
    fun whatTheServerAnswersAboutOneFileIsNotTheConnection() {
        val server = FakeServer().apply { file("/a.jpg") }
        val sessions = sessions(server)
        var times = 0
        assertThrows(RemoteStorageException::class.java) {
            sessions.use("a") { times++; throw RemoteStorageException(RemoteFailure.CONNECTION, answered = true) }
        }
        assertEquals(1, times)
        sessions.use("a") { it.list(RemotePath.Root) }
        assertEquals(1, server.connections.get())
    }

    @Test
    fun theServerIsLeftAloneEachTimeLongerAndThePersonGoesBefore() {
        val server = FakeServer().apply { failConnect = RemoteFailure.CONNECTION }
        var attempts = 0
        val sessions = RemoteSessions(now = { time }, patience = emptyList()) { _, _ -> attempts++; server.connect() }
        fun ask(turn: RemoteTurn = RemoteTurn.Last) { runCatching { sessions.use("a", turn = turn) {} } }
        for (wait in listOf(1_000L, 3_000, 10_000, 30_000, 30_000)) {
            val before = attempts
            ask()
            assertEquals(before + 1, attempts)
            time += wait - 1
            ask()
            assertEquals("not before $wait", before + 1, attempts)
            time += 1
        }
        val before = attempts
        ask()
        ask(RemoteTurn.First)
        assertEquals("the person does not wait", before + 2, attempts)
        sessions.networkChanged(gone = true)
        ask()
        assertEquals("nor another network", before + 3, attempts)
        assertTrue(sessions.isGone("a"))
        val returns = sessions.returns.value
        server.failConnect = null
        ask(RemoteTurn.First)
        assertTrue(!sessions.isGone("a") && sessions.returns.value == returns + 1)
    }

    @Test
    fun whatWaitsForAServerThatRefusesIsStillSeenAsWanted() {
        val server = FakeServer().apply { failConnect = RemoteFailure.CONNECTION }
        val book = RemoteTrafficBook(null, { RemoteNetworkKind.Wifi })
        val sessions = RemoteSessions(traffic = book, now = { time }) { _, _ -> server.connect() }
        book.progress =
            object : RemoteProgress {
                override fun connections(connectionId: String?) = 0

                override fun isGone(connectionId: String) = sessions.isGone(connectionId)

                override fun work() = emptyList<RemoteWork>()

                override fun transfer(): RemoteTransferState? = null

                override val slowed: RemoteSlowed? = null
            }
        val task = RemoteTask(RemoteActivity.Folders, RemotePath.parse("/a"))
        assertThrows(RemoteStorageException::class.java) { sessions.use("a", task = task) {} }
        assertTrue("nothing is wanted any more", book.work(RemoteScope()).isEmpty())
        runBlocking {
            val waiting = launch(Dispatchers.Default) { sessions.awaitAnswer("a", task) }
            withTimeout(5_000) { while (book.work(RemoteScope()).isEmpty()) delay(10) }
            val row = book.work(RemoteScope()).single()
            assertEquals(RemoteActivity.Folders, row.activity)
            assertEquals(RemoteWaiting.NotAnswering, row.waiting)
            assertEquals(0, row.now)
            waiting.cancelAndJoin()
        }
        assertTrue(book.work(RemoteScope()).isEmpty())
    }

    @Test
    fun anotherNetworkEndsTheConnectionsOfTheOneBeforeAndTheWorkGoesOn() {
        val server = FakeServer().apply { file("/a.jpg") }
        val sessions = RemoteSessions { _, _ -> server.connect() }
        val inside = CountDownLatch(1)
        val gone = CountDownLatch(1)
        var times = 0
        val work =
            threads.submit(Callable {
                sessions.use("a", ownWork = true) {
                    if (times++ == 0) {
                        inside.countDown()
                        gone.await(5, TimeUnit.SECONDS)
                        while (it.connected) Thread.sleep(1)
                    }
                    it.list(RemotePath.Root).items.size
                }
            })
        inside.await(5, TimeUnit.SECONDS)
        sessions.networkChanged(gone = false)
        gone.countDown()
        assertEquals(1, work.get(5, TimeUnit.SECONDS))
        assertEquals(2, server.connections.get())

        // Something that cannot be repeated ends where it is while its network lasts.
        val upload = sessions.lease("a")
        sessions.networkChanged(gone = false)
        Thread.sleep(50)
        assertTrue(upload.browser.connected)
        sessions.lease("a").use { assertTrue(it.browser !== upload.browser) }
        upload.close()
        val stop = System.nanoTime() + 5_000_000_000
        while (upload.browser.connected) assertTrue(System.nanoTime() < stop)
    }

    @Test
    fun aConnectionThatSleptWithThePhoneIsNotUsed() {
        val server = FakeServer().apply { file("/a.jpg") }
        var awake = 0L
        val sessions = RemoteSessions(now = { time }, awake = { awake }) { _, _ -> server.connect() }
        sessions.use("a") {}
        awake += 30_000
        sessions.use("a") {}
        assertEquals(1, server.connections.get())
        awake += 600_000
        sessions.use("a") {}
        assertEquals(2, server.connections.get())
    }

    @Test
    fun theLogSaysWhatFailedAndNoNames() {
        val server = FakeServer().apply { file("/secret.jpg") }
        val said = java.util.concurrent.CopyOnWriteArrayList<String>()
        var first = true
        val sessions = RemoteSessions(log = { said += it }) { _, _ -> server.connect() }
        sessions.use("a") {
            if (first) {
                first = false
                throw RemoteStorageException(RemoteFailure.CONNECTION, detail = "SocketException Connection reset")
            }
        }
        assertEquals(1, said.size)
        assertTrue(said.single(), "Connection reset" in said.single() && "1 in it" in said.single() && "secret" !in said.single())
    }
}
