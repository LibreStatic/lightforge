package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is played goes on after the connection was cut. */
class RemoteSteadyFileTest {
    private val server = FakeServer()
    private val tries = AtomicInteger()
    private val sessions =
        RemoteSessions { _, _ ->
            tries.incrementAndGet()
            server.connect()
        }
    private val bytes = ByteArray(3_000_000) { (it * 31 / 7).toByte() }
    private val path = RemotePath.parse("/a/v.mp4")
    private val stop = RemoteStop(sessions)

    init {
        server.file("/a/v.mp4", bytes)
    }

    @After fun close() = sessions.close()

    private fun file(limit: Long = 20_000) = RemoteSteadyFile(sessions, "s", path, stop, limit, waits = listOf(10, 30))

    private fun cut() {
        server.generation++
    }

    private fun until(what: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!what()) {
            assertTrue("it never happened", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun aCutInEveryPieceLosesNothing() {
        val file = RemoteBlocks(file())
        val read = ByteArray(bytes.size)
        var at = 0
        while (at < read.size) {
            if (at % 300_000 == 0) cut()
            at += file.read(at.toLong(), read, at, minOf(100_000, read.size - at))
        }
        assertArrayEquals(bytes, read)
        // Only blocks that were not there yet are asked for: nothing starts over.
        assertEquals(bytes.size.toLong(), server.sent.get())
        file.close()
        until { server.open.get() <= server.connections.get() }
    }

    @Test
    fun withoutTheServerItWaitsAndGoesOnFromTheSameByte() {
        val file = file()
        val piece = ByteArray(1_000)
        assertEquals(1_000, file.read(500_000, piece, 0, 1_000))
        server.failConnect = RemoteFailure.CONNECTION
        cut()
        var count = 0
        val before = tries.get()
        val player = thread { count = file.read(501_000, piece, 0, 1_000) }
        until { tries.get() > before + 3 }
        assertTrue("still waiting", player.isAlive)
        server.failConnect = null
        player.join(5_000)
        assertEquals(1_000, count)
        assertArrayEquals(bytes.copyOfRange(501_000, 502_000), piece)
    }

    @Test
    fun itEndsAfterAWhileAndTheNextReadTriesAgain() {
        val file = file(limit = 200)
        server.failConnect = RemoteFailure.CONNECTION
        cut()
        assertEquals(RemoteFailure.CONNECTION, assertThrows(RemoteStorageException::class.java) { file.read(0, ByteArray(10), 0, 10) }.failure)
        server.failConnect = null
        assertEquals(10, file.read(0, ByteArray(10), 0, 10))
    }

    @Test
    fun openingItWaitsToo() {
        server.failConnect = RemoteFailure.CONNECTION
        var size = 0L
        val player = thread { size = file().size }
        until { tries.get() > 2 }
        server.failConnect = null
        player.join(5_000)
        assertEquals(bytes.size.toLong(), size)
    }

    @Test
    fun closingItEndsTheWaitAtOnce() {
        val slow = RemoteSteadyFile(sessions, "s", path, stop, 60_000, waits = listOf(60_000))
        val source = RemoteVideoSource(stop::stop) { slow }
        server.failConnect = RemoteFailure.CONNECTION
        cut()
        var failure: Throwable? = null
        val before = tries.get()
        val player = thread { failure = runCatching { source.read(0, ByteArray(10), 0, 10) }.exceptionOrNull() }
        until { tries.get() > before }
        Thread.sleep(50)
        assertTrue(player.isAlive)
        val from = System.nanoTime()
        source.close()
        assertTrue("close does not wait", System.nanoTime() - from < 500_000_000)
        player.join(1_000)
        assertFalse("and the read ends", player.isAlive)
        assertTrue(failure is IOException)
        val then = tries.get()
        Thread.sleep(200)
        assertEquals("nothing else is tried", then, tries.get())
    }

    @Test
    fun whatWaitingDoesNotHelpFailsAtOnce() {
        val file = file(limit = 60_000)
        cut()
        server.failConnect = RemoteFailure.AUTHENTICATION
        val before = tries.get()
        assertEquals(RemoteFailure.AUTHENTICATION, assertThrows(RemoteStorageException::class.java) { file.read(0, ByteArray(10), 0, 10) }.failure)
        assertEquals(before + 1, tries.get())
        server.failConnect = null
        sessions.retry("s")
        // Another file with the same name: the rest of it does not belong to what was played.
        server.file("/a/v.mp4", ByteArray(100))
        assertEquals("The file changed", assertThrows(IOException::class.java) { file.read(0, ByteArray(10), 0, 10) }.message)
        server.entries.remove("/a/v.mp4")
        assertEquals(RemoteFailure.NOT_FOUND, assertThrows(RemoteStorageException::class.java) { file.read(0, ByteArray(10), 0, 10) }.failure)
    }

    @Test
    fun aFileThatAlwaysCutsTheConnectionEnds() {
        val file = file(limit = 60_000)
        server.onSent = { _, _ ->
            cut()
            throw RemoteStorageException(RemoteFailure.CONNECTION)
        }
        assertThrows(RemoteStorageException::class.java) { file.read(0, ByteArray(10), 0, 10) }
        assertTrue("${tries.get()}", tries.get() in 2..8)
    }

    @Test
    fun theWaitIsNotCountedAsASlowServer() {
        val reads = CountedReads()
        val file = RemoteSteadyFile(sessions, "s", path, stop, 20_000, waits = listOf(300), around = reads::of)
        server.failConnect = RemoteFailure.CONNECTION
        cut()
        val player = thread { file.read(0, ByteArray(10), 0, 10) }
        Thread.sleep(200)
        server.failConnect = null
        player.join(5_000)
        assertEquals(10, reads.serverBytes)
        assertTrue("${reads.serverNanos}", reads.serverNanos < 100_000_000)
    }
}
