package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteAutoLoaderTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val server = FakeServer()
    private val sessions = RemoteSessions { _, _ -> server.connect() }
    @Volatile private var free = 100_000_000_000L
    private var cache = RemoteCache(100_000_000)
    private val network = MutableStateFlow<RemoteNetwork?>(RemoteNetwork.Wifi)
    private val data =
        RemoteAlbumsData(
            albums = listOf(RemoteAlbum(connectionId = "s", path = RemotePath.parse("/a"), name = "a", excluded = setOf(RemotePath.parse("/a/out"))))
        )
    @Volatile private var time = 0L
    private lateinit var originals: RemoteOriginals
    private lateinit var starts: RemoteVideoStarts

    private fun loader(sessions: RemoteSessions = this.sessions): RemoteAutoLoader {
        originals = RemoteOriginals(folder.newFolder(), sessions, cache, freeBytes = { free })
        val reader =
            object : RemoteVideoReader {
                override fun read(source: RemoteReadable, millis: Long) {
                    source.read(0, ByteArray(100), 0, 100)
                    if (source.size > 300_000) source.read(300_000, ByteArray(100), 0, 100)
                }
            }
        starts = RemoteVideoStarts(folder.newFolder(), sessions, cache, reader)
        cache.measure()
        return RemoteAutoLoader(
            scope, Dispatchers.IO, originals, starts, cache,
            rules = { RemoteAlbumSettings().autoLoad(network.value) },
            inAlbum = { data.shows(it.connectionId, it.path) },
            concurrent = { false },
            networkChanges = network,
            now = { time },
        )
    }

    @After fun stop() = scope.cancel()

    private fun ref(path: String, bytes: Int = 200_000): RemoteMediaRef {
        server.file(path, ByteArray(bytes))
        val kind = if (path.endsWith(".mp4")) MediaKind.Video else MediaKind.Image
        return RemoteMediaRef("s", RemotePath.parse(path), bytes.toLong(), 0, kind)
    }

    private fun until(what: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!what()) {
            assertTrue("timed out; opened ${server.opened}", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun settle() = Thread.sleep(200)

    @Test
    fun whatIsOnScreenComesFirstThenWhatIsNearThenTheSmallOnesThenTheVideos() {
        val loader = loader()
        val seen = List(2) { ref("/a/seen$it.jpg") }
        val near = List(2) { ref("/a/near$it.jpg") }
        val small = List(2) { ref("/a/small$it.jpg", 1_000) }
        val video = ref("/a/v.mp4", 2_000_000)
        loader.giveWay("test", true)
        loader.open("s", RemotePath.parse("/a"), seen + near + small + video)
        loader.look(RemoteInView(seen, near, listOf(video)))
        loader.giveWay("test", false)
        until { starts.has(video) }
        assertEquals((seen + near + small + video).map { it.path.toString() }, server.opened.toList())
        until { loader.smallPhotos.value?.done == 2 }
    }

    @Test
    fun onlyTheSmallOnesOfTheOpenFolderAndLeavingItDropsTheRest() {
        val loader = loader()
        val first = List(5) { ref("/a/one/$it.jpg", 1_000) }
        val second = List(3) { ref("/a/two/$it.jpg", 1_000) }
        ref("/a/three/never.jpg", 1_000)
        val reached = CountDownLatch(1)
        val leave = CountDownLatch(1)
        server.before = { if (it == "/a/one/1.jpg") { reached.countDown(); leave.await(5, TimeUnit.SECONDS) } }
        loader.open("s", RemotePath.parse("/a/one"), first)
        assertTrue(reached.await(5, TimeUnit.SECONDS))
        loader.open("s", RemotePath.parse("/a/two"), second)
        leave.countDown()
        until { second.all(originals::has) }
        settle()
        assertTrue(originals.has(first[0]))
        assertFalse(first.drop(2).any(originals::has))
        assertEquals(RemoteSmallPhotos("s", RemotePath.parse("/a/two"), 3, 3, false), loader.smallPhotos.value)

        // Coming back goes on with what was missing.
        val before = server.opened.size
        loader.open("s", RemotePath.parse("/a/one"), first)
        until { first.all(originals::has) }
        assertFalse("/a/one/0.jpg" in server.opened.drop(before))
        assertFalse("/a/three/never.jpg" in server.asked)
        loader.close()
        assertEquals(null, loader.smallPhotos.value)
    }

    @Test
    fun inAllFilesTheWholeAlbumAsItIsFound() {
        val loader = loader()
        val all = listOf(ref("/a/1.jpg", 1_000), ref("/a/b/2.jpg", 1_000), ref("/a/b/c/3.jpg", 1_000), ref("/a/big.jpg"))
        loader.open("s", RemotePath.parse("/a"), all.take(1))
        until { originals.has(all[0]) }
        loader.open("s", RemotePath.parse("/a"), all)
        until { originals.has(all[2]) }
        settle()
        assertFalse("only the small ones", originals.has(all[3]))
    }

    @Test
    fun neverFromOutsideTheAlbumNorFromWhatWasLeftOut() {
        val loader = loader()
        val out = listOf(ref("/a/out/x.jpg", 1_000), ref("/z/y.jpg", 1_000))
        val inside = ref("/a/in.jpg", 1_000)
        loader.open("s", RemotePath.parse("/a"), out + inside)
        loader.look(RemoteInView(visible = out + inside, videos = listOf(ref("/a/out/v.mp4"))))
        until { originals.has(inside) }
        settle()
        assertEquals(listOf("/a/in.jpg"), server.asked.distinct())
        assertEquals("nothing is listed", emptyList<String>(), server.lists.toList())
        assertTrue(out.all { loader.wants(it, RemoteTurn.Normal) == null })
    }

    @Test
    fun theNetworkDecidesAlsoHalfway() {
        network.value = RemoteNetwork.Roaming
        val loader = loader()
        val photo = ref("/a/p.jpg", 6_000_000)
        val medium = ref("/a/m.jpg", 1_000_000)
        val video = ref("/a/v.mp4", 2_000_000)
        val small = ref("/a/s.jpg", 1_000)
        loader.open("s", RemotePath.parse("/a"), listOf(small))
        loader.look(RemoteInView(listOf(photo, medium), videos = listOf(video)))
        settle()
        assertEquals(emptyList<String>(), server.asked.toList())

        network.value = RemoteNetwork.Mobile
        until { originals.has(medium) && originals.has(small) }
        settle()
        assertFalse("over 5 MB", originals.has(photo))
        assertFalse(starts.has(video))

        // It stops when Wi-Fi is lost while it comes.
        server.before = { if (it == "/a/p.jpg") network.value = RemoteNetwork.Mobile }
        network.value = RemoteNetwork.Wifi
        until { "/a/p.jpg" in server.opened }
        settle()
        assertFalse(originals.has(photo))
        server.before = {}
        network.value = RemoteNetwork.Wifi
        until { originals.has(photo) && starts.has(video) }
    }

    @Test
    fun whatThePersonOpensGoesBeforeAndNothingComesWithTheAppClosed() {
        val loader = loader()
        val photo = ref("/a/p.jpg")
        loader.giveWay("viewer", true)
        loader.look(RemoteInView(listOf(photo)))
        settle()
        assertFalse(originals.has(photo))
        loader.setActive(false)
        loader.giveWay("viewer", false)
        settle()
        assertFalse(originals.has(photo))
        loader.setActive(true)
        until { originals.has(photo) }
    }

    @Test
    fun aRefusedPasswordIsNotTriedAgainByItself() {
        var tries = 0
        val loader = loader(RemoteSessions { _, _ -> tries++; throw RemoteStorageException(RemoteFailure.AUTHENTICATION) })
        val photos = List(3) { ref("/a/$it.jpg") }
        repeat(5) {
            loader.look(RemoteInView(photos))
            loader.open("s", RemotePath.parse("/a"), photos + ref("/a/small$it.jpg", 1_000))
            time += 3_600_000
            network.value = if (it % 2 == 0) RemoteNetwork.Mobile else RemoteNetwork.Wifi
            Thread.sleep(50)
        }
        assertEquals(1, tries)
    }

    @Test
    fun aServerThatDoesNotAnswerIsLeftAloneForAWhile() {
        val loader = loader()
        val photo = ref("/a/p.jpg")
        server.failConnect = RemoteFailure.CONNECTION
        loader.look(RemoteInView(listOf(photo)))
        settle()
        server.failConnect = null
        time += 5_000
        loader.look(RemoteInView(listOf(photo)))
        settle()
        assertFalse(originals.has(photo))
    }

    @Test
    fun aSmallPhotoTakesNobodysPlace() {
        cache = RemoteCache(5_000)
        val loader = loader()
        val kept = List(4) { ref("/a/kept$it.jpg", 1_000) }
        kept.forEach { originals.fetch(it) {} }
        loader.open("s", RemotePath.parse("/a"), List(5) { ref("/a/small$it.jpg", 900) })
        settle()
        assertTrue(kept.all(originals::has))
        assertEquals(1, loader.smallPhotos.value!!.done)
        assertFalse(loader.smallPhotos.value!!.running)
    }

    @Test
    fun nothingComesByItselfWhileThePhoneIsAlmostFull() {
        free = 900_000_000
        cache = RemoteCache(null, { free })
        val loader = loader()
        val photo = ref("/a/p.jpg")
        val small = ref("/a/s.jpg", 1_000)
        loader.open("s", RemotePath.parse("/a"), listOf(small))
        loader.look(RemoteInView(listOf(photo)))
        settle()
        assertEquals(emptyList<String>(), server.opened.toList())
        free = 2_000_000_000
        cache.check()
        loader.changed()
        until { originals.has(photo) && originals.has(small) }
    }

    @Test
    fun halfAScreenAroundForPhotosAndAQuarterForVideos() {
        val media = List(60) { RemoteMediaRef("s", RemotePath.parse("/a/$it"), 1, 0, if (it % 2 == 0) MediaKind.Image else MediaKind.Video) }
        // 8 rows of 3, from the 5th.
        val view = RemoteInView.of(media, 12, 35, 3)
        assertEquals(media.subList(12, 36), view.visible)
        assertEquals((media.subList(36, 48) + media.subList(0, 12)).toSet(), view.near.toSet())
        assertEquals("the nearest first", media[36], view.near.first())
        assertEquals(media.subList(6, 42).filter { it.kind == MediaKind.Video }.toSet(), view.videos.toSet())
        assertEquals(RemoteInView(), RemoteInView.of(media, -1, 3, 3))
    }

    @Test
    fun onlyAVideoThatIsBeingDownloadedIsArriving() {
        val video = ref("/a/v.mp4", 400_000)
        val other = ref("/a/w.mp4", 400_000)
        fun check(end: (RemoteAutoLoader) -> Unit, prepare: () -> Unit = {}) {
            val loader = loader()
            val gate = java.util.concurrent.CountDownLatch(1)
            server.onSent = { path, _ -> if (path == "/a/v.mp4") gate.await() }
            assertEquals(emptySet<RemoteMediaRef>(), loader.videosArriving.value)
            loader.look(RemoteInView(listOf(video), videos = listOf(video)))
            until { loader.videosArriving.value == setOf(video) }
            prepare()
            end(loader)
            gate.countDown()
            until { loader.videosArriving.value.isEmpty() }
            server.onSent = { _, _ -> }
            server.before = {}
        }
        check({})
        until { starts.has(video) }
        check({ it.look(RemoteInView()) })
        settle()
        assertFalse("it was not wanted any more", starts.has(video))
        check({}, prepare = { server.entries.remove("/a/v.mp4"); server.generation++ })
        settle()
        assertFalse(starts.has(video))
        assertFalse(other in loader().videosArriving.value)
    }
}
