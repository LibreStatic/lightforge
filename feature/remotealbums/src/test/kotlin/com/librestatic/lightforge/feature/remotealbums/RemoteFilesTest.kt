package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteFilesTest {
    private val pass = kotlinx.coroutines.runBlocking { RemoteDestructiveLock { false }.pass()!! }
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private val sessions = RemoteSessions { _, _ -> server.connect() }
    private val photos = RemotePath.parse("/photos")
    private var allowed = true
    private val changes = RemoteFileChanges(sessions) { allowed }

    private fun upload(name: String, bytes: ByteArray, size: Long = bytes.size.toLong()) =
        RemoteUpload(name, size, 77) { bytes.inputStream() }

    @Test
    fun anUploadTakesAFreeNameAndNeverReplaces() {
        server.file("/photos/IMG.jpg", byteArrayOf(1))
        server.file("/photos/img (1).JPG", byteArrayOf(2))
        assertEquals("IMG (2).jpg", changes.upload("s", photos, upload("IMG.jpg", byteArrayOf(3))) {})
        assertArrayEquals(byteArrayOf(1), server.entries["/photos/IMG.jpg"])
        assertArrayEquals(byteArrayOf(3), server.entries["/photos/IMG (2).jpg"])
        assertEquals(77L, server.dates["/photos/IMG (2).jpg"])
        assertEquals(4, server.entries.size)
    }

    @Test
    fun aStoppedOrShortUploadLeavesNothing() {
        server.file("/photos/a.jpg")
        assertThrows(IOException::class.java) {
            changes.upload("s", photos, upload("b.jpg", ByteArray(600_000))) { if (it > 0) throw IOException("stop") }
        }
        assertThrows(IOException::class.java) { changes.upload("s", photos, upload("b.jpg", ByteArray(5), size = 9)) {} }
        assertEquals(setOf("/photos", "/photos/a.jpg"), server.entries.keys.toSet())
    }

    @Test
    fun changesNeedTheSettingButUploadsDoNot() {
        allowed = false
        server.file("/photos/a.jpg")
        val path = photos.child("a.jpg")
        listOf<() -> Unit>(
                { changes.delete(pass, "s", path, false) },
                { changes.rename("s", path, "b.jpg") },
                { changes.move(pass, "s", path, RemotePath.Root) },
                { changes.createFolder("s", photos, "new") },
            )
            .forEach {
                val error = assertThrows(RemoteStorageException::class.java) { it() }
                assertEquals(RemoteFailure.PERMISSION, error.failure)
            }
        assertTrue(server.entries.containsKey("/photos/a.jpg"))
        changes.upload("s", photos, upload("c.jpg", ByteArray(1))) {}
    }

    @Test
    fun aFailedItemDoesNotStopTheRest() = runBlocking {
        server.file("/photos/a.jpg")
        server.file("/photos/b.jpg")
        server.file("/other/a.jpg", byteArrayOf(9))
        val transfers = RemoteTransfers(this, Dispatchers.IO)
        var moved = emptyList<String>()
        val started =
            transfers.start(RemoteTransferKind.Move, listOf("a.jpg", "b.jpg"), { it }, { 0 }, { moved = it }) { name, _ ->
                changes.move(pass, "s", photos.child(name), RemotePath.parse("/other"))
            }
        assertTrue(started)
        val end = withTimeout(5_000) { transfers.state.first { it?.finished == true } }!!
        assertEquals(1, end.succeeded)
        assertEquals(listOf("a.jpg" to RemoteProblem.AlreadyExists), end.problems)
        assertArrayEquals(byteArrayOf(9), server.entries["/other/a.jpg"])
        withTimeout(5_000) { while (moved.isEmpty()) yield() }
        assertEquals(listOf("b.jpg"), moved)
    }

    @Test
    fun aFolderCannotGoInsideItself() {
        server.file("/photos/sub/a.jpg")
        val error =
            assertThrows(RemoteStorageException::class.java) { changes.move(pass, "s", photos, RemotePath.parse("/photos/sub")) }
        assertEquals(RemoteFailure.INVALID_PATH, error.failure)
    }

    @Test
    fun cancellingATransferStopsItAndSaysSo() = runBlocking {
        val transfers = RemoteTransfers(this, Dispatchers.IO)
        val inside = CompletableDeferred<Unit>()
        transfers.start(RemoteTransferKind.Download, listOf("a", "b"), { it }, { 5 }) { _, item ->
            inside.complete(Unit)
            while (true) item.progress(1)
        }
        inside.await()
        assertTrue(!transfers.start(RemoteTransferKind.Download, listOf("c"), { it }, { 5 }) { _, _ -> })
        transfers.cancel()
        val end = withTimeout(5_000) { transfers.state.first { it?.finished == true } }!!
        assertTrue(end.cancelled)
        assertEquals(0, end.succeeded)
    }

    @Test
    fun namesOtherSystemsRefuseAreCleaned() {
        assertEquals("a_b_.jpg", RemoteFileChanges.safeName("a:b?.jpg"))
        assertEquals("file", RemoteFileChanges.safeName(" .. "))
        val long = RemoteFileChanges.safeName("x".repeat(300) + ".jpeg")
        assertTrue(long.endsWith(".jpeg") && long.length <= 200)
    }

    @Test
    fun anOriginalIsDownloadedOnceAndCompletely() {
        val bytes = Random(1).nextBytes(700_000)
        server.file("/photos/a.jpg", bytes)
        val originals = RemoteOriginals(folder.root, sessions, freeBytes = { Long.MAX_VALUE })
        val ref = RemoteMediaRef("s", photos.child("a.jpg"), bytes.size.toLong(), 0, MediaKind.Image)
        val progress = mutableListOf<Long>()
        assertArrayEquals(bytes, originals.fetch(ref, onProgress = progress::add).readBytes())
        assertEquals(bytes.size.toLong(), progress.last())
        server.entries.clear()
        assertArrayEquals(bytes, originals.fetch(ref) {}.readBytes())
        assertArrayEquals(bytes, ByteArrayOutputStream().also { originals.copy(ref, it) {} }.toByteArray())
    }

    @Test
    fun aStoppedDownloadLeavesNoHalfFile() {
        server.file("/photos/a.jpg", ByteArray(700_000))
        val originals = RemoteOriginals(folder.root, sessions, freeBytes = { Long.MAX_VALUE })
        val ref = RemoteMediaRef("s", photos.child("a.jpg"), 700_000, 0, MediaKind.Image)
        assertThrows(IOException::class.java) { originals.fetch(ref) { if (it > 0) throw IOException("stop") } }
        assertNull(originals.cached(ref))
        assertEquals(0, folder.root.walk().count { it.isFile })
        val full = RemoteOriginals(folder.root, sessions, freeBytes = { 1_000 })
        assertThrows(RemoteNoSpaceException::class.java) { full.fetch(ref) {} }
    }

    @Test
    fun smallReadsBecomeFewTripsAndGiveTheSameBytes() {
        val bytes = Random(2).nextBytes(10_000)
        var trips = 0
        val source =
            object : RemoteReadable {
                override val size = bytes.size.toLong()

                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    trips++
                    val count = minOf(length, 700, bytes.size - position.toInt())
                    bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                    return count
                }

                override fun close() = Unit
            }
        val blocks = RemoteBlocks(source, blockBytes = 4_096, maxBlocks = 3)
        val result = ByteArray(bytes.size)
        var position = 0
        while (position < bytes.size) position += blocks.read(position.toLong(), result, position, minOf(37, bytes.size - position))
        assertArrayEquals(bytes, result)
        assertTrue("$trips", trips <= 16)
        assertEquals(-1, blocks.read(10_000, ByteArray(1), 0, 1))
        val across = ByteArray(5_000)
        assertEquals(5_000, blocks.read(3_000, across, 0, 5_000))
        assertArrayEquals(bytes.copyOfRange(3_000, 8_000), across)
    }

    @Test
    fun aServerNeverConfirmedIsNotReportedAsAnotherServer() {
        assertEquals(RemoteProblem.ServerUnconfirmed, RemoteProblem.of(RemoteStorageException(RemoteFailure.IDENTITY_REQUIRED)))
        assertEquals(RemoteProblem.ServerChanged, RemoteProblem.of(RemoteStorageException(RemoteFailure.IDENTITY_CHANGED)))
    }
}
