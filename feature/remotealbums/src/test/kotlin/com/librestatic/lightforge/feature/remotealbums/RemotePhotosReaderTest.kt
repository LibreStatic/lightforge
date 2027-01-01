package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemotePhotosReaderTest {
    @get:Rule val temporary = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob())
    private val server = FakeServer()
    private val profile =
        RemoteProfile(name = "NAS", protocol = RemoteProtocol.SFTP, host = "nas.lan", port = 22, username = "me", root = "/")
    private val album = RemoteAlbum(connectionId = profile.id, path = RemotePath.parse("/photos"), name = "Photos")
    private val data = MutableStateFlow(RemoteAlbumsData(albums = listOf(album)))
    private val network = MutableStateFlow<RemoteNetwork?>(RemoteNetwork.Wifi)
    private val index = FakeIndex()
    @Volatile private var room = true
    private val sessions = RemoteSessions(waits = listOf(0L), patience = emptyList()) { _, _ -> server.connect() }
    private val directory by lazy { temporary.newFolder() }

    @After fun end() = scope.cancel()

    /** Hides and deletes as little as the real one: it only tells what it was asked. */
    private class FakeIndex : RemotePhotosIndex {
        val saved = java.util.Collections.synchronizedMap(sortedMapOf<String, List<String>>())
        val sounds = java.util.Collections.synchronizedMap(sortedMapOf<String, List<String>>())
        val cuts = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        val changes = java.util.concurrent.CopyOnWriteArrayList<String>()
        val finished = java.util.concurrent.CopyOnWriteArrayList<Pair<Set<String>, Set<String>>>()
        @Volatile var completed: Pair<String, Long>? = null
        @Volatile var addresses = emptyList<String>()

        override suspend fun begin(connectionId: String, root: RemotePath, address: String) { addresses = addresses + address }
        override suspend fun completedAt(connectionId: String, root: RemotePath, rules: String) =
            completed?.takeIf { it.first == rules }?.second ?: 0
        override suspend fun save(connectionId: String, folder: RemotePath, photos: List<RemoteIndexedPhoto>, whole: Boolean) {
            saved[folder.toString()] = photos.map { it.ref.name }.sorted()
        }
        override suspend fun saveSounds(connectionId: String, folder: RemotePath, sounds: List<RemoteIndexedPhoto>, whole: Boolean) {
            this.sounds[folder.toString()] = sounds.map { it.ref.name }
        }
        override suspend fun finish(connectionId: String, root: RemotePath, rules: String, seen: Set<RemotePath>, unread: Set<RemotePath>, cut: Boolean) {
            cuts += cut
            finished += seen.map { it.toString() }.toSet() to unread.map { it.toString() }.toSet()
            completed = rules to System.currentTimeMillis()
            saved.keys.retainAll { it in finished.last().first || finished.last().second.any { out -> it.startsWith(out) } }
        }
        override suspend fun show(servers: Set<String>?, collections: Set<Pair<String, RemotePath>>, shown: (String, RemotePath) -> Boolean) {
            synchronized(saved) { saved.keys.toList().forEach { if (!shown("", RemotePath.parse(it))) saved.remove(it) } }
        }
        override suspend fun learn(photo: RemoteIndexedPhoto, width: Int, height: Int, durationMillis: Long, takenMillis: Long?) = Unit
        override suspend fun moved(connectionId: String, from: RemotePath, to: RemotePath) { changes += "moved $from $to" }
        override suspend fun deleted(connectionId: String, path: RemotePath) { changes += "deleted $path" }
    }

    private fun reader(limits: RemoteLibrary.Limits = RemoteLibrary.Limits(), types: RemoteFileTypes? = null): RemotePhotosReader {
        val folders =
            RemoteFolders(
                sessions, RemoteFolderCache(directory.resolve("f")), types,
                showHidden = { data.value.settingsFor(it).showHidden }, leftOut = { data.value.leftOut(it) },
            )
        val index =
            object : RemotePhotosIndex by index {
                override suspend fun show(servers: Set<String>?, collections: Set<Pair<String, RemotePath>>, shown: (String, RemotePath) -> Boolean) =
                    this@RemotePhotosReaderTest.index.show(servers, collections) { _, folder -> shown(profile.id, folder) }
            }
        return RemotePhotosReader(
            folders, index, data, { listOf(profile) }, { network.value }, network, { room }, Dispatchers.IO, limits, retryMillis = 50,
        )
    }

    private fun photos() {
        server.file("/photos/a.jpg")
        server.file("/photos/2024/b.jpg")
        server.file("/photos/2024/notes.txt")
        server.file("/photos/2024/deep/c.mp4")
        server.file("/photos/private/d.jpg")
        server.file("/photos/.hidden/e.jpg")
        server.file("/other/f.jpg")
    }

    private suspend fun until(what: () -> Boolean) = withTimeout(10_000) { while (!what()) delay(10) }

    @Test fun readsItsFoldersAndNothingElseWithoutOpeningAFile() = runBlocking {
        photos()
        data.value = data.value.copy(albums = listOf(album.copy(excluded = setOf(RemotePath.parse("/photos/private")))))
        assertTrue(reader().readAll())
        assertEquals(mapOf("/photos" to listOf("a.jpg"), "/photos/2024" to listOf("b.jpg"), "/photos/2024/deep" to listOf("c.mp4")), index.saved.toMap())
        assertTrue(server.opened.isEmpty())
        assertTrue(server.asked.all { it.startsWith("/photos") && "private" !in it && "hidden" !in it })
        val requests = server.lists.size
        assertTrue(reader().readAll())
        assertEquals("read not long ago", requests, server.lists.size)
        data.value = data.value.showingHidden(profile.id, true)
        assertTrue(reader().readAll())
        assertEquals(listOf("e.jpg"), index.saved["/photos/.hidden"])
    }

    @Test fun aPhotoWithoutAnEndingIsOneOfThePhotos() = runBlocking {
        server.file("/photos/IMG_1", JpegHead, date = 5)
        server.file("/photos/a.jpg", JpegHead, date = 5)
        assertTrue(reader(types = RemoteFileTypes(temporary.newFolder(), sessions)).readAll())
        assertEquals(listOf("IMG_1", "a.jpg"), index.saved["/photos"])
        assertEquals("the ones with a known ending are not opened", listOf("/photos/IMG_1"), server.opened.toList())
    }

    @Test fun theAudioOfACollectionIsSavedApartFromItsPhotos() = runBlocking {
        photos()
        server.file("/photos/2024/song.mp3")
        assertTrue(reader().readAll())
        assertEquals(listOf("b.jpg"), index.saved["/photos/2024"])
        assertEquals(listOf("song.mp3"), index.sounds["/photos/2024"])
        assertEquals("a folder without any says so, to clear what it had", emptyList<String>(), index.sounds["/photos"])
        assertTrue(server.opened.isEmpty())
    }

    @Test fun neverOnRoamingAndOnMobileDataOnlyWhenAllowed() = runBlocking {
        photos()
        val everything = RemoteNetworkUse(wifi = true, mobile = true, roaming = true)
        data.value = data.value.copy(settings = RemoteAlbumSettings(loadAhead = everything))
        for (off in listOf(RemoteNetwork.Roaming, null)) {
            network.value = off
            reader().readAll()
        }
        network.value = RemoteNetwork.Mobile
        data.value = data.value.copy(settings = RemoteAlbumSettings())
        reader().readAll()
        network.value = RemoteNetwork.Wifi
        room = false
        assertFalse(reader().readAll())
        room = true
        data.value = data.value.copy(inPhotos = false)
        reader().readAll()
        assertEquals(0, server.connections.get())
        data.value = RemoteAlbumsData(albums = listOf(album), settings = RemoteAlbumSettings(loadAhead = everything))
        network.value = RemoteNetwork.Mobile
        assertTrue(reader().readAll())
        assertEquals(1, index.finished.size)
    }

    @Test fun stopsInTheMiddleWhenTheNetworkIsNoLongerAllowed() = runBlocking {
        photos()
        server.before = { if (it == "/photos/2024") network.value = RemoteNetwork.Roaming }
        assertFalse(reader().readAll())
        assertTrue(server.lists.none { it == "/photos/2024/deep" || it == "/photos/private" })
        assertTrue(index.finished.isEmpty())
    }

    @Test fun aServerThatCannotBeReachedLeavesEverythingAsItWas() = runBlocking {
        photos()
        assertTrue(reader().readAll())
        val before = index.saved.toMap()
        index.completed = null
        directory.resolve("f").deleteRecursively()
        server.generation++
        for (failure in listOf(RemoteFailure.CONNECTION, RemoteFailure.AUTHENTICATION)) {
            server.failConnect = failure
            assertFalse(reader().readAll())
        }
        server.failConnect = null
        // It goes away half way.
        server.before = { if (it == "/photos/2024/deep") throw RemoteStorageException(RemoteFailure.CONNECTION) }
        assertFalse(reader().readAll())
        // A disk that is not connected: the collection itself is missing.
        server.before = {}
        directory.resolve("f").deleteRecursively()
        server.entries.keys.removeAll { it.startsWith("/photos") }
        assertFalse(reader().readAll())
        assertEquals(before, index.saved.toMap())
        assertEquals(1, index.finished.size)
    }

    @Test fun aFolderWithoutPermissionAndWhatIsBeyondTheLimitAreNotTakenForGone() = runBlocking {
        photos()
        server.forbidden += "/photos/2024"
        assertTrue(reader().readAll())
        assertEquals(setOf("/photos/2024"), index.finished.last().second)
        server.forbidden.clear()
        index.completed = null
        assertTrue(reader(RemoteLibrary.Limits(files = 1)).readAll())
        assertEquals(setOf("/photos") to setOf("/photos/2024", "/photos/private"), index.finished.last())
    }

    @Test fun turningItOffHidesItAtOnceAndStopsReading() = runBlocking {
        photos()
        val gate = java.util.concurrent.CountDownLatch(1)
        server.before = { if (it == "/photos/2024/deep") gate.await() }
        val job = scope.launch(Dispatchers.IO) { reader().run() }
        until { "/photos/2024" in index.saved && "/photos/2024/deep" in server.asked }
        data.value = data.value.copy(albums = listOf(album.copy(inPhotos = false)))
        until { index.saved.isEmpty() }
        gate.countDown()
        delay(200)
        assertTrue(index.saved.isEmpty() && index.finished.isEmpty())
        data.value = data.value.copy(albums = listOf(album))
        until { index.finished.size == 1 }
        assertEquals(4, index.saved.size)
        job.cancel()
    }

    @Test fun beginsWhenTheNetworkIsBackAndTriesAgainAfterAFailure() = runBlocking {
        photos()
        network.value = null
        server.failConnect = RemoteFailure.CONNECTION
        val job = scope.launch(Dispatchers.IO) { reader().run() }
        delay(150)
        assertEquals(0, index.addresses.size)
        network.value = RemoteNetwork.Wifi
        until { index.addresses.isNotEmpty() }
        server.failConnect = null
        until { index.finished.size == 1 }
        job.cancel()
    }

    @Test fun theAddressIsOfTheServerAndNotOfTheInstall() {
        val other = profile.copy(id = java.util.UUID.randomUUID().toString(), name = "Home", host = "NAS.lan", root = "/photos", trustedHostKey = "x")
        assertEquals(profile.photosAddress, other.photosAddress)
        assertNotEquals(profile.photosAddress, profile.copy(username = "you").photosAddress)
        assertFalse("nas" in profile.photosAddress)
    }

    @Test fun saysWhenACollectionDoesNotFitInPhotos() = runBlocking {
        photos()
        assertTrue(reader().readAll())
        index.completed = null
        assertTrue(reader(RemoteLibrary.Limits(files = 1)).readAll())
        assertEquals(listOf(false, true), index.cuts.toList())
    }

    @Test fun whatTheAppMovesOrDeletesOnTheServerIsToldAndLeavesPhotosWithItsCollection() = runBlocking {
        val reader = reader()
        fun path(text: String) = RemotePath.parse(text)
        reader.moved(profile.id, path("/photos/a.jpg"), path("/photos/2024/a.jpg"))
        reader.moved(profile.id, path("/photos/b.jpg"), path("/other/b.jpg"))
        reader.moved(profile.id, path("/other/c.jpg"), path("/photos/c.jpg"))
        reader.deleted(profile.id, path("/photos/d.jpg"))
        assertEquals(
            listOf(
                "moved /photos/a.jpg /photos/2024/a.jpg", "moved /photos/b.jpg /other/b.jpg", "deleted /other/b.jpg",
                "moved /other/c.jpg /photos/c.jpg", "deleted /photos/d.jpg",
            ),
            index.changes.toList(),
        )
    }

    @Test fun aFolderThatTheAppChangedIsReadAgainOnlyWhenPhotosShowsIt() = runBlocking {
        photos()
        reader().changed(profile.id, listOf(RemotePath.parse("/photos/2024"), RemotePath.parse("/other")))
        assertEquals(mapOf("/photos/2024" to listOf("b.jpg")), index.saved.toMap())
    }
}
