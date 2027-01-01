package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class RemoteVideoSourceTest {
    private val bytes = ByteArray(1000) { it.toByte() }

    private open inner class Video : RemoteReadable {
        val closes = AtomicInteger()
        val closed = CountDownLatch(1)

        override val size = bytes.size.toLong()

        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            val count = minOf(length, bytes.size - position.toInt())
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }

        override fun close() {
            closes.incrementAndGet()
            closed.countDown()
        }
    }

    @Test
    fun readsWhereAskedAndClosesOnce() {
        val video = Video()
        val source = RemoteVideoSource { video }
        val buffer = ByteArray(12)

        assertEquals(10, source.read(300, buffer, 1, 10))
        assertArrayEquals(bytes.copyOfRange(300, 310), buffer.copyOfRange(1, 11))
        assertEquals(-1, source.read(1000, buffer, 0, 10))
        source.close()
        source.close()

        assertTrue(video.closed.await(5, TimeUnit.SECONDS))
        assertEquals(1, video.closes.get())
    }

    @Test
    fun movingToAnotherMomentDoesNotInterruptTheConnection() {
        val reading = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val done = CountDownLatch(1)
        var broken = false
        val video =
            object : Video() {
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    reading.countDown()
                    try {
                        answer.await()
                    } catch (_: InterruptedException) {
                        broken = true
                    }
                    return super.read(position, buffer, offset, length).also { done.countDown() }
                }
            }
        val source = RemoteVideoSource { video }
        val buffer = ByteArray(10)
        var failure: Throwable? = null
        val player = thread { failure = runCatching { source.read(100, buffer, 0, 10) }.exceptionOrNull() }
        assertTrue(reading.await(5, TimeUnit.SECONDS))

        player.interrupt()
        player.join(5000)
        assertFalse("the player does not wait for the server", player.isAlive)
        assertTrue(failure is InterruptedIOException)
        source.close()
        answer.countDown()

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertTrue(video.closed.await(5, TimeUnit.SECONDS))
        assertFalse(broken)
        assertArrayEquals("the player's buffer is already in use for something else", ByteArray(10), buffer)
    }

    @Test
    fun whatTheServerSaysReachesThePlayer() {
        assertThrows(IOException::class.java) { RemoteVideoSource { throw IOException("gone") } }
        val source =
            RemoteVideoSource {
                object : Video() {
                    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int = throw IOException("cut")
                }
            }
        assertEquals("cut", assertThrows(IOException::class.java) { source.read(0, ByteArray(1), 0, 1) }.message)
    }
}
