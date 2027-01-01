package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** While the viewer brings the tapped file, thumbnails let it go first. */
class RemotePersonFirstTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = FakeServer()
    private val sessions = RemoteSessions { _, _ -> server.connect() }

    private val maker =
        object : RemoteThumbnailMaker {
            override fun fromFile(file: java.io.File, ref: RemoteMediaRef, turn: RemoteTurn) = RemoteThumbnail(ByteArray(1), full = true)

            override fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail? = null

            override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                browser.open(ref.path).use { it.read(0, ByteArray(4), 0, 4) }
                return RemoteThumbnail(ByteArray(10), full = true)
            }
        }

    private val thumbnails by lazy { RemoteThumbnails(sessions, RemoteThumbnailStore(folder.newFolder(), RemoteCache(1_000_000)), maker) }

    private val full = RemoteThumbnailEffort(embedded = false, full = true)

    private fun ref(name: String): RemoteMediaRef {
        server.file("/a/$name")
        return RemoteMediaRef("s", RemotePath.parse("/a/$name"), 100, 0, MediaKind.Image)
    }

    private fun inBackground(ref: RemoteMediaRef, turn: RemoteTurn): CountDownLatch {
        val done = CountDownLatch(1)
        thread(isDaemon = true) {
            thumbnails.obtain(ref, needFull = false, full, turn)
            done.countDown()
        }
        return done
    }

    @Test
    fun whatNobodyTappedWaitsForTheTappedOne() {
        val tapped = ref("tapped.jpg")
        for (turn in listOf(RemoteTurn.Last, RemoteTurn.Normal)) {
            thumbnails.personWaits(tapped.key)
            val done = inBackground(ref("$turn.jpg"), turn)
            assertFalse("$turn goes on beside the person", done.await(500, TimeUnit.MILLISECONDS))
            thumbnails.personWaits(null)
            assertTrue(done.await(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun aFileThatPlaysHoldsThumbnailsOnlyWhileItsPiecesCome() {
        val playing = ref("playing.jpg")
        thumbnails.personWaits(playing.key)
        thumbnails.personReads(playing.key, reading = true)
        val done = inBackground(ref("other.jpg"), RemoteTurn.Normal)
        assertFalse(done.await(2_500, TimeUnit.MILLISECONDS))
        // The last piece is here, and it still plays.
        thumbnails.personReads(playing.key, reading = false)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertTrue(inBackground(ref("next.jpg"), RemoteTurn.Last).await(1, TimeUnit.SECONDS))
    }

    @Test
    fun aTileThatIsGoneAsksTheServerForNothing() {
        val gone = ref("gone.jpg")
        val result = runCatching {
            thumbnails.obtain(gone, needFull = false, full, stillWanted = { throw java.util.concurrent.CancellationException() })
        }
        assertTrue(result.exceptionOrNull() is java.util.concurrent.CancellationException)
        assertTrue(server.opened.isEmpty())
        // And the next one who wants it gets it.
        assertEquals(10, thumbnails.obtain(gone, needFull = false, full)!!.image.size)
    }

    @Test
    fun theTappedFileIsNotDownloadedForItsThumbnailToo() {
        val tapped = ref("tapped.jpg")
        thumbnails.personWaits(tapped.key)
        assertEquals(null, thumbnails.obtain(tapped, needFull = false, full))
        assertTrue(server.opened.isEmpty())
        thumbnails.personWaits(null)
        assertEquals(10, thumbnails.obtain(tapped, needFull = false, full)!!.image.size)
    }
}
