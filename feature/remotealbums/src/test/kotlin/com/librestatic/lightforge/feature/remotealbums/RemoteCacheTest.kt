package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private var time = 2_000_000_000_000L
    private var free = 100_000_000_000L

    private fun cache(limit: Long?) = RemoteCache(limit, { free }, { time })

    private fun originals(cache: RemoteCache) =
        RemoteOriginals(File(folder.root, "originals"), RemoteSessions { _, _ -> server.connect() }, cache, freeBytes = { free })
            .also { cache.measure() }

    private fun photo(name: String, bytes: Int = 1_000): RemoteMediaRef {
        server.file("/a/$name", ByteArray(bytes) { (it + name.hashCode()).toByte() })
        return RemoteMediaRef("s", RemotePath.parse("/a/$name"), bytes.toLong(), 0, MediaKind.Image)
    }

    private fun RemoteOriginals.get(ref: RemoteMediaRef, wish: RemoteWish = RemoteWish.Asked): File {
        time += 120_000
        return fetch(ref, wish) {}
    }

    private fun onDisk() = folder.root.walk().filter { it.isFile }.sumOf { it.length() }

    @Test
    fun theOnesSeenLongestAgoLeaveFirstAndTheLimitHoldsAfterEachFile() {
        val cache = cache(10_000)
        val originals = originals(cache)
        val photos = List(20) { photo("$it.jpg") }
        photos.forEach {
            originals.get(it).setLastModified(time)
            cache.seen(listOfNotNull(originals.saved(photos[0])))
            assertTrue("never more than the one being written over it", onDisk() <= 11_000)
        }
        assertTrue("seen all the time", originals.has(photos[0]))
        assertTrue(originals.has(photos[19]))
        assertFalse(originals.has(photos[1]))
        assertEquals(onDisk(), cache.use.value!!.total)
    }

    /** The analysis of photos takes them from here, and must never make the app read from a server. */
    @Test
    fun askingForWhatIsSavedNeverConnects() {
        originals(cache(null)).get(photo("a.jpg"))
        var connections = 0
        val later = RemoteOriginals(File(folder.root, "originals"), RemoteSessions { _, _ -> connections++; throw IOException("off") }, cache(null))
        assertEquals(1_000L, later.saved(photo("a.jpg"))!!.length())
        assertNull(later.saved(photo("b.jpg")))
        assertNull("another version of it", later.saved(photo("a.jpg", bytes = 999)))
        assertEquals(0, connections)
    }

    @Test
    fun thumbnailsPhotosAndVideosShareOneLimit() {
        val cache = cache(10_000)
        val thumbnails = RemoteThumbnailStore(File(folder.root, "thumbnails"), cache) { time }
        val originals = originals(cache)
        repeat(6) {
            time += 120_000
            thumbnails.write(photo("t$it.jpg"), RemoteThumbnail(ByteArray(1_000), full = true))
            folder.root.walk().filter { file -> file.isFile && file.lastModified() < 1_999_000_000_000L }.forEach { file -> file.setLastModified(time) }
        }
        repeat(6) { originals.get(photo("o$it.jpg")).setLastModified(time) }
        assertTrue(onDisk() <= 10_000)
        assertFalse(thumbnails.has(photo("t0.jpg")))
        val use = cache.use.value!!
        assertEquals(6_000L, use.bytes[RemoteSaved.Originals])
        assertEquals(6, use.smallPhotos)
        assertEquals(onDisk(), use.total)
    }

    @Test
    fun whatIsInUseNeverLeaves() {
        val cache = cache(5_000)
        val originals = originals(cache)
        val seen = List(3) { photo("seen$it.jpg") }
        seen.forEach { originals.get(it) }
        cache.hold("screen", seen.mapTo(HashSet()) { it.key })
        repeat(10) { originals.get(photo("other$it.jpg")) }
        assertTrue(seen.all(originals::has))
        cache.clear()
        assertTrue("not even when freeing space", seen.all(originals::has))
        cache.hold("screen", emptySet())
        cache.clear()
        assertFalse(seen.any(originals::has))
        assertEquals(0L, cache.use.value!!.total)
    }

    @Test
    fun aSmallPhotoNobodySawLeavesBeforeAnythingElse() {
        val cache = cache(5_000)
        val originals = originals(cache)
        originals.get(photo("old.jpg"))
        val small = photo("small.jpg")
        originals.get(small, RemoteWish.Small)
        repeat(4) { originals.get(photo("n$it.jpg")) }
        assertFalse(originals.has(small))
        assertTrue(originals.has(photo("n3.jpg")))
    }

    @Test
    fun withoutALimitNothingLeavesAndSavingStopsBeforeThePhoneIsFull() {
        val cache = cache(null)
        val originals = originals(cache)
        val saved = List(5) { photo("$it.jpg") }
        saved.forEach { originals.get(it) }
        assertFalse(cache.paused.value)

        // One more would leave less than about 1 GB.
        free = RemoteCache.FloorBytes + 500
        val more = photo("more.jpg")
        assertThrows(RemoteNoSpaceException::class.java) { originals.get(more, RemoteWish.InView) }
        assertTrue(cache.paused.value)
        assertTrue("nothing is removed", saved.all(originals::has))

        // It does not go on for a little more room.
        free = 1_300_000_000
        assertFalse(cache.check())
        free = 1_500_000_000
        assertTrue(cache.check())
        assertFalse(cache.paused.value)
        originals.get(more, RemoteWish.InView)
        assertTrue(originals.has(more))
        assertTrue(saved.all(originals::has))
    }

    @Test
    fun withALimitToSavingAlsoStopsBeforeThePhoneIsFull() {
        val cache = cache(2_000_000)
        val originals = originals(cache)
        val saved = photo("a.jpg")
        originals.get(saved)
        assertTrue(cache.takes(1_000))

        free = RemoteCache.FloorBytes + 500
        assertFalse(cache.takes(1_000))
        assertFalse(cache.hasRoom(1_000))
        assertTrue(cache.paused.value)
        assertThrows(RemoteNoSpaceException::class.java) { originals.get(photo("b.jpg"), RemoteWish.InView) }
        assertTrue("nothing is removed", originals.has(saved))
        val byHand = photo("c.jpg", 5_000)
        cache.hold("viewer", setOf(byHand.key))
        assertEquals(5_000L, originals.get(byHand).length())

        free = RemoteCache.ResumeBytes
        assertTrue(cache.takes(1_000))
        assertTrue(cache.hasRoom(1_000))
        assertFalse(cache.paused.value)
    }

    @Test
    fun openingByHandWhilePausedShowsThePhotoAndKeepsNothing() {
        val cache = cache(null)
        val originals = originals(cache)
        free = 900_000_000
        cache.check()
        val ref = photo("one.jpg", 5_000)
        cache.hold("viewer", setOf(ref.key))
        val file = originals.fetch(ref) {}
        assertArrayEquals(server.entries["/a/one.jpg"], file.readBytes())
        assertEquals("it can be read while it is seen", file, originals.cached(ref))
        assertEquals("only for the time it is seen", RemoteCache.Viewing, file.extension)
        assertEquals(0L, cache.use.value!!.total)
        cache.hold("viewer", emptySet())
        assertNull(originals.cached(ref))
        assertEquals(0L, onDisk())
    }

    @Test
    fun aDownloadThatStoppedIsNeverTakenForThePhotoAndGoesOnLater() {
        val cache = cache(1_000_000)
        val originals = originals(cache)
        val ref = photo("big.jpg", 300_000)
        assertThrows(IOException::class.java) { originals.fetch(ref, RemoteWish.InView, resume = true) { if (it > 100_000) throw IOException("stop") } }
        assertFalse(originals.has(ref))
        assertNull(originals.cached(ref))
        assertNull(originals.cached(ref.key))
        val progress = mutableListOf<Long>()
        val file = originals.fetch(ref, RemoteWish.InView, resume = true) { progress += it }
        assertTrue("it did not start over", progress.first() > 0)
        assertArrayEquals(server.entries["/a/big.jpg"], file.readBytes())
        assertEquals(onDisk(), cache.use.value!!.total)
    }

    @Test
    fun forgettingAServerRemovesOnlyItsFiles() {
        val cache = cache(null)
        val originals = originals(cache)
        val one = photo("1.jpg")
        val other = one.copy(connectionId = "t")
        originals.get(one)
        originals.get(other)
        originals.forgetConnection("s")
        assertFalse(originals.has(one))
        assertTrue(originals.has(other))
        assertEquals(1_000L, cache.use.value!!.total)
    }
}
