package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteVideoStartsTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private val sessions = RemoteSessions { _, _ -> server.connect() }
    private val cache = RemoteCache(1_000_000)
    private val bytes = ByteArray(100_000) { (it * 31 / 7).toByte() }
    private val ref = RemoteMediaRef("s", RemotePath.parse("/a/v.mp4"), 100_000, 0, MediaKind.Video)
    private lateinit var starts: RemoteVideoStarts

    /** The beginning, and the index that many videos have at the end. */
    private val reader =
        object : RemoteVideoReader {
            override fun read(source: com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable, millis: Long) {
                val buffer = ByteArray(3_000)
                var at = 0L
                while (at < 20_000) {
                    val count = source.read(at, buffer, 0, buffer.size)
                    if (count <= 0) return
                    at += count
                }
                source.read(99_000, buffer, 0, 1_000)
            }
        }

    @Before
    fun start() {
        starts = RemoteVideoStarts(folder.root, sessions, cache, reader, blockBytes = 4_096)
        cache.measure()
        server.file("/a/v.mp4", bytes)
    }

    @Test
    fun theStartComesFromTheDeviceAndTheRestFromTheServer() {
        starts.fetch(ref, 50_000) {}
        assertTrue(starts.has(ref))
        var opened = 0
        val video = starts.open(ref) { opened++; sessions.lease("s").browser.open(ref.path) }!!
        val buffer = ByteArray(20_000)
        assertEquals(20_000, video.read(0, buffer, 0, 20_000))
        assertArrayEquals(bytes.copyOf(20_000), buffer)
        assertEquals(1_000, video.read(99_000, buffer, 0, 20_000))
        assertEquals("the server was not needed yet", 0, opened)

        val all = ByteArray(100_000)
        assertEquals(100_000, video.read(0, all, 0, all.size))
        assertArrayEquals("going on is the same video", bytes, all)
        assertEquals(1, opened)
        assertEquals(-1, video.read(100_000, all, 0, 1))
        video.close()
    }

    @Test
    fun oneThatStoppedHalfwayIsNotKept() {
        assertThrows(IOException::class.java) { starts.fetch(ref, 50_000) { if (it > 5_000) throw IOException("stop") } }
        assertFalse(starts.has(ref))
        assertNull(starts.open(ref) { throw IOException() })
        assertEquals(0, folder.root.walk().count { it.isFile })
    }

    @Test
    fun itAsksForNoMoreThanAllowed() {
        starts.fetch(ref, 10_000) {}
        assertTrue(starts.file(ref).length() < 11_000)
    }

    @Test
    fun aDamagedOneIsLeftOut() {
        val file = starts.file(ref).also { it.parentFile!!.mkdirs() }
        file.writeBytes(ByteArray(500))
        assertNull(starts.open(ref) { throw IOException() })
    }
}
