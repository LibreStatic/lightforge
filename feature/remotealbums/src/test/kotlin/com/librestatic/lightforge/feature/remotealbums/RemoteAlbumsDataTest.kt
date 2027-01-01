package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteAlbumsDataTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun everythingSurvivesARestart() {
        val file = File(folder.root, "albums.json")
        val path = RemotePath(listOf("fotos", "a \"b\" ñ"))
        val album = RemoteAlbum(connectionId = "c", path = path, name = "Viaje", excluded = setOf(path.child("x"), path.child("y").child("ñ z")), grouping = PhotosGrouping.Month)
        val ftp =
            RemoteProfile(name = "Router", protocol = RemoteProtocol.FTP, host = "h", port = 2121, username = "u", root = "/", tls = false)
        RemoteAlbumsStore(file).update {
            it.copy(
                albums = listOf(album),
                settings = RemoteAlbumSettings(levels = 3, allowChanges = true, readTypes = false, showHidden = true),
                overrides = mapOf("d" to RemoteServerOverrides(showHidden = false), "c" to RemoteServerOverrides(levels = 1, playVideos = RemoteNetworkUse(true, false))),
                cacheLimitMb = 1_000,
                ownConnections = listOf(ftp),
            )
        }
        val data = RemoteAlbumsStore(file).data.value
        assertEquals(listOf(album), data.albums)
        assertEquals(listOf(ftp), data.ownConnections)
        assertEquals(1_000, data.cacheLimitMb)
        val server = data.settingsFor("c")
        assertEquals(1, server.levels)
        assertFalse(server.playVideos.mobile)
        assertTrue(server.allowChanges)
        assertFalse(server.readTypes)
        assertTrue(server.showHidden)
        assertFalse(data.settingsFor("d").showHidden)
        assertEquals(3, data.settingsFor("other").levels)
    }

    @Test
    fun theOldDefaultOfTheSpaceBecomesTheNewOneOnceAndAChoiceIsKept() {
        val file = File(folder.root, "space.json")
        fun saved(limit: Int) =
            file.apply { writeText("""{"version":1,"albums":[],"settings":{},"overrides":{},"thumbnailLimitMb":$limit}""") }
        assertEquals(2_000, RemoteAlbumsStore(File(folder.root, "none.json")).data.value.cacheLimitMb)
        assertEquals(2_000, RemoteAlbumsStore(saved(500)).data.value.cacheLimitMb)
        assertEquals(250, RemoteAlbumsStore(saved(250)).data.value.cacheLimitMb)
        assertEquals(10_000, RemoteAlbumsStore(saved(10_000)).data.value.cacheLimitMb)
        // Chosen after the change: it stays, also after other things are saved.
        RemoteAlbumsStore(saved(500)).update { it.copy(cacheLimitMb = 500) }
        assertEquals(500, RemoteAlbumsStore(file).data.value.cacheLimitMb)
        RemoteAlbumsStore(file).update { it.copy(inPhotos = false) }
        assertEquals(500, RemoteAlbumsStore(file).data.value.cacheLimitMb)
    }

    @Test
    fun eachPlaceKeepsItsListOrGridAndTheOthersTakeTheLastOne() {
        val file = File(folder.root, "lists.json")
        val start = RemoteAlbumsStore(file).data.value.folderView
        assertEquals(RemoteListChoice(), start.choiceAt("folder|c|a"))
        val chosen = start.choose("folder|c|a", RemoteListChoice(files = true)).choose("files|c|b", RemoteListChoice(folders = true))
        RemoteAlbumsStore(file).update { it.copy(folderView = chosen) }
        val read = RemoteAlbumsStore(file).data.value.folderView
        assertEquals(RemoteListChoice(files = true), read.choiceAt("folder|c|a"))
        assertEquals(RemoteListChoice(folders = true), read.choiceAt("files|c|b"))
        assertEquals(RemoteListChoice(folders = true), read.choiceAt("folder|c|never"))
        val many = (0 until 300).fold(read) { view, at -> view.choose("p$at", RemoteListChoice(files = true)) }
        assertEquals(200, many.places.size)
    }

    /** As written before backups could use FTP. */
    private fun fileWithFtpServers() =
        File(folder.root, "albums.json").apply {
            writeText(
                """
                {"version":1,
                 "albums":[{"id":"a1","connection":"11111111-1111-1111-1111-111111111111","path":["DCIM"],"name":"Router"}],
                 "settings":{},"overrides":{},"thumbnailLimitMb":500,"libraryView":{"sort":"Newest","grouping":"Day"},
                 "connections":[
                  {"id":"11111111-1111-1111-1111-111111111111","name":"Router","protocol":"FTP","host":"192.168.1.1","port":2121,
                   "username":"ana","root":"/","tls":false},
                  {"id":"22222222-2222-2222-2222-222222222222","name":"NAS","protocol":"FTP","host":"nas.home","port":21,
                   "username":"ana","root":"/","tls":true,"trusted":"SHA256:3q2+7wAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"}]}
                """
            )
        }

    @Test
    fun serversKeptWithTheAlbumsMoveWhole() {
        val file = fileWithFtpServers()
        val moved = mutableListOf<RemoteProfile>()
        RemoteAlbumsStore(file).moveConnections(moved::add)
        val (router, nas) = moved
        assertEquals("11111111-1111-1111-1111-111111111111", router.id)
        assertEquals(listOf("Router", "192.168.1.1", 2121, "ana", false), router.run { listOf(name, host, port, username, tls) })
        assertEquals(listOf(true, "SHA256:3q2+7wAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"), nas.run { listOf(tls, trustedHostKey) })
        val after = RemoteAlbumsStore(file)
        assertTrue(after.data.value.ownConnections.isEmpty())
        // The album still finds its server, by the same id.
        assertEquals(router.id, after.data.value.albums.single().connectionId)
        after.moveConnections { throw AssertionError("moved twice") }
    }

    @Test
    fun albumsSavedBeforeFoldersCouldBeLeftOutStillLoad() {
        val album = RemoteAlbumsStore(fileWithFtpServers()).data.value.albums.single()
        assertEquals(RemoteAlbum("a1", "11111111-1111-1111-1111-111111111111", RemotePath(listOf("DCIM")), "Router"), album)
        assertEquals(emptySet<RemotePath>(), album.excluded)
    }

    @Test
    fun aServerThatCouldNotMoveStaysAndIsTriedAgain() {
        val file = fileWithFtpServers()
        val moved = mutableListOf<String>()
        RemoteAlbumsStore(file).moveConnections { if (it.name == "Router") throw IOException("no space") else moved += it.name }
        assertEquals(listOf("NAS"), moved)
        val next = RemoteAlbumsStore(file)
        assertEquals(listOf("Router"), next.data.value.ownConnections.map { it.name })
        next.moveConnections { moved += it.name }
        assertEquals(listOf("NAS", "Router"), moved)
        assertTrue(RemoteAlbumsStore(file).data.value.ownConnections.isEmpty())
    }

    @Test
    fun aDamagedFileIsKeptAside() {
        val file = File(folder.root, "albums.json").apply { writeText("{") }
        assertEquals(RemoteAlbumsData(), RemoteAlbumsStore(file).data.value)
        assertEquals("{", File(folder.root, "albums.json.unreadable").readText())
    }

    @Test
    fun theDefaultsLoadOneLevelBelowAndOnlyOnWifi() {
        val settings = RemoteAlbumsData().settingsFor("any")
        assertEquals(2, settings.levels)
        assertTrue(settings.loadAhead.allowed(RemoteNetwork.Wifi))
        assertFalse(settings.loadAhead.allowed(RemoteNetwork.Mobile))
        assertFalse(settings.allowChanges)
        assertTrue(settings.readTypes)
        assertFalse(settings.showHidden)
        assertFalse(settings.openPhotos.allowed(null))
    }

    @Test
    fun aFolderShowsMediaNewestFirstAndHidesWhatTheServerMakes() {
        val names = listOf("a.JPG" to 5L, "b.mp4" to 9L, "notes.txt" to 1L, ".hidden.jpg" to 1L, "c.heic" to 7L)
        val folders = listOf("Trip 10", "trip 2", "@eaDir", ".thumbs")
        val result =
            remoteFolder(
                "c",
                RemotePath(listOf("x")),
                names.map { RemoteItem(it.first, false, 1, it.second) } + folders.map { RemoteItem(it, true, 0, 0) },
                false,
                0,
            )
        assertEquals(listOf("b.mp4", "c.heic", "a.JPG"), result.media.map { it.name })
        assertEquals(MediaKind.Video, result.media.first().kind)
        assertEquals(listOf("trip 2", "Trip 10"), result.folders.map { it.name })
    }

    @Test
    fun aChangedFileHasAnotherKey() {
        val ref = RemoteMediaRef("c", RemotePath(listOf("a.jpg")), 1, 1, MediaKind.Image)
        assertNotEquals(ref.key, ref.copy(size = 2).key)
        assertNotEquals(ref.key, ref.copy(modifiedMillis = 2).key)
        assertNotEquals(ref.key, ref.copy(connectionId = "d").key)
        assertEquals(ref.key, ref.copy().key)
    }

    @Test
    fun savedFoldersComeBackWithTheirDate() {
        val cache = RemoteFolderCache(folder.root)
        val listing = RemoteListing(listOf(RemoteItem("ñandú 🐦.jpg", false, 3, 4), RemoteItem("d", true, 0, 0), RemoteItem("h", true, 0, 0, hidden = true)), true)
        cache.write("c", RemotePath.Root, listing, 99)
        val saved = cache.read("c", RemotePath.Root)!!
        assertEquals(listing, saved.listing)
        assertEquals(99, saved.readAtMillis)
        assertNull(cache.read("other", RemotePath.Root))
        cache.forgetConnection("c")
        assertNull(cache.read("c", RemotePath.Root))
    }

    @Test
    fun theOldestThumbnailsLeaveWhenTheSpaceEnds() {
        var time = 1_000_000_000L
        val cache = RemoteCache(10_000, now = { time })
        val store = RemoteThumbnailStore(folder.root, cache, now = { time })
        cache.measure()
        fun ref(index: Int) = RemoteMediaRef("c", RemotePath(listOf("$index.jpg")), 1, 1, MediaKind.Image)
        repeat(9) {
            time += 10_000
            store.write(ref(it), RemoteThumbnail(ByteArray(1_000), full = true, width = 4, height = 3, durationMillis = 7))
        }
        time += 7 * 60 * 60 * 1000L
        assertEquals(7, store.read(ref(0))!!.durationMillis)
        time += 10_000
        store.write(ref(9), RemoteThumbnail(ByteArray(1_000), full = true))
        assertTrue(cache.use.value!!.total <= 9_000)
        assertTrue("seen a moment ago", store.has(ref(0)))
        assertFalse(store.has(ref(1)))
        assertTrue(store.has(ref(9)))
        cache.clear()
        assertEquals(0L, cache.use.value!!.total)
    }

    @Test
    fun aFileSavedByVersion251KeepsWhatItSaid() {
        val file = folder.newFile()
        file.writeText(
            """{"version":1,"albums":[{"id":"a","connection":"c","path":["al"],"name":"Al"}],
                "settings":{"levels":4,"openPhotos":{"wifi":true,"mobile":false},"playVideos":{"wifi":true,"mobile":true},
                "loadAhead":{"wifi":true,"mobile":true},"allowChanges":false,"readTypes":true,"showHidden":true},
                "overrides":{"c":{"levels":5}},"thumbnailLimitMb":1000,"libraryView":{"sort":"Newest","grouping":"Day"}}"""
        )
        val data = RemoteAlbumsStore(file).data.value
        assertEquals("/al", data.albums.single().path.toString())
        assertEquals(1_000, data.cacheLimitMb)
        assertEquals("the number of levels stays the same one", 4, data.settings.levels)
        assertEquals(5, data.settingsFor("c").levels)
        val settings = data.settingsFor("c")
        assertFalse(settings.mayOpen(MediaKind.Image, RemoteNetwork.Mobile))
        assertFalse("roaming was mobile data", settings.mayOpen(MediaKind.Image, RemoteNetwork.Roaming))
        assertTrue(settings.mayOpen(MediaKind.Video, RemoteNetwork.Roaming))
        // Who did not want full files with mobile data does not get them by themselves either.
        assertFalse(settings.autoLoad.mobile.photos)
        assertFalse(settings.autoLoad(RemoteNetwork.Mobile).small)
        assertEquals(RemoteAutoLoad(photos = true, small = true, videos = true, maxMb = 50), settings.autoLoad(RemoteNetwork.Wifi))
        assertTrue(settings.showHidden)
    }

    @Test
    fun noLimitAndTheChoicesOfEachNetworkAreRemembered() {
        val file = folder.newFile().also { it.delete() }
        val loads = RemoteAutoLoads().with(RemoteNetwork.Roaming, RemoteAutoLoad(photos = true, small = false, videos = true, maxMb = 10))
        val settings = RemoteAlbumSettings(levels = RemoteAlbumSettings.NoLevelLimit, autoLoad = loads, openPhotos = RemoteNetworkUse(true, false, true))
        RemoteAlbumsStore(file).update {
            it.copy(settings = settings, cacheLimitMb = RemoteAlbumsData.NoLimitMb, overrides = mapOf("c" to RemoteServerOverrides(levels = RemoteAlbumSettings.NoLevelLimit)))
        }
        val data = RemoteAlbumsStore(file).data.value
        assertEquals(settings, data.settings)
        assertEquals(RemoteAlbumSettings.NoLevelLimit, data.settingsFor("c").levels)
        assertEquals(null, data.cacheLimitBytes)
    }

    /** Word for word what version 252 writes. */
    private val savedBy252 =
        """{"version":1,"albums":[{"id":"a","connection":"c","path":["al"],"name":"Al","sort":"Largest","foldersSort":"Newest",
            "excluded":[["al","x"]]}],
            "settings":{"levels":4,"openPhotos":{"wifi":true,"mobile":true,"roaming":false},
            "playVideos":{"wifi":true,"mobile":false,"roaming":false},"loadAhead":{"wifi":true,"mobile":false,"roaming":false},
            "autoLoad":{"wifi":{"photos":true,"small":true,"videos":true,"maxMb":25},
            "mobile":{"photos":false,"small":true,"videos":false,"maxMb":5},"roaming":{"photos":false,"small":false,"videos":false,"maxMb":5}},
            "allowChanges":true,"readTypes":true,"showHidden":false},
            "overrides":{"c":{"allowChanges":false}},"thumbnailLimitMb":25000,"noLimit":true,
            "libraryView":{"sort":"Oldest","grouping":"Month"},"folderView":{"list":"Compact","separate":true},"connections":[]}"""

    @Test
    fun aFileSavedByVersion252KeepsWhatItSaidAndGetsTheNewDefaults() {
        val data = RemoteAlbumsStore(folder.newFile().apply { writeText(savedBy252) }).data.value
        val album = data.albums.single()
        val path = RemotePath(listOf("al"))
        assertEquals(RemoteAlbum("a", "c", path, "Al", setOf(path.child("x")), RemoteMediaSort.Largest, RemoteMediaSort.Newest), album)
        assertEquals(4, data.settings.levels)
        assertEquals(25, data.settings.autoLoad.wifi.maxMb)
        assertTrue(data.settings.allowChanges)
        assertFalse(data.settingsFor("c").allowChanges)
        assertNull(data.cacheLimitBytes)
        assertEquals(RemoteFolderView(RemoteFolderList.Compact, separate = true), data.folderView)
        assertEquals("Oldest Month", data.libraryView.run { "$sort $grouping" })
        assertEquals(RemoteAlbumMode.Folders, album.mode)
        assertNull(album.inPhotos)
        assertTrue(data.isInPhotos(album))
        assertFalse(data.settingsFor("c").keepOtherFiles)
    }

    @Test
    fun whatIsInPhotosAndHowEachAlbumIsSeenAreRemembered() {
        val file = File(folder.root, "albums.json")
        fun album(id: String, inPhotos: Boolean?) = RemoteAlbum(id, "c", RemotePath(listOf(id)), id, mode = RemoteAlbumMode.AllFolders, inPhotos = inPhotos)
        val albums = listOf(album("follows", null), album("yes", true), album("no", false))
        RemoteAlbumsStore(file).update {
            it.copy(albums = albums, inPhotos = false, settings = RemoteAlbumSettings(keepOtherFiles = true), overrides = mapOf("c" to RemoteServerOverrides(keepOtherFiles = false)))
        }
        val data = RemoteAlbumsStore(file).data.value
        assertEquals(albums, data.albums)
        assertEquals(listOf("yes"), data.albums.filter(data::isInPhotos).map { it.id })
        assertEquals(listOf("follows", "yes"), data.copy(inPhotos = true).run { albums.filter(::isInPhotos).map { it.id } })
        assertTrue(data.settings.keepOtherFiles)
        assertFalse(data.settingsFor("c").keepOtherFiles)
    }

    @Test
    fun emptyFoldersAreHiddenUnlessThePersonSaysOtherwise() {
        assertTrue(RemoteAlbumsData().settingsFor("c").hideEmptyFolders)
        // The file of version 252 does not say it, and has something of its own for this server.
        val old = RemoteAlbumsStore(folder.newFile().apply { writeText(savedBy252) }).data.value
        assertTrue(old.settings.hideEmptyFolders && old.settingsFor("c").hideEmptyFolders)
        assertNull(old.overrides.getValue("c").hideEmptyFolders)

        val file = File(folder.root, "empty.json")
        for (general in listOf(true, false)) {
            RemoteAlbumsStore(file).update {
                it.copy(settings = RemoteAlbumSettings(hideEmptyFolders = general), overrides = mapOf("c" to RemoteServerOverrides(hideEmptyFolders = !general)))
            }
            val data = RemoteAlbumsStore(file).data.value
            assertEquals(!general, data.settingsFor("c").hideEmptyFolders)
            assertEquals(general, data.settingsFor("another").hideEmptyFolders)
        }
    }

    @Test
    fun picturesSavedByVersion252AreStillUsed() {
        val store = RemoteThumbnailStore(folder.root, RemoteCache(10_000).also { it.measure() })
        val ref = RemoteMediaRef("c", RemotePath(listOf("a.jpg")), 1, 1, MediaKind.Image)
        val file = store.file(ref).apply { parentFile!!.mkdirs() }
        DataOutputStream(file.outputStream()).use {
            it.writeInt(1)
            it.writeBoolean(true)
            it.writeInt(40)
            it.writeInt(30)
            it.writeLong(7)
            it.writeInt(3)
            it.write(byteArrayOf(1, 2, 3))
        }
        val old = store.read(ref)!!
        assertEquals(listOf<Any?>(true, 40, 30, 7L, null, false), old.run { listOf(full, width, height, durationMillis, takenMillis, dateRead) })
        assertArrayEquals(byteArrayOf(1, 2, 3), old.image)
        assertTrue(file.isFile)
        for (taken in listOf(1_700_000_000_000L, null)) {
            store.write(ref, RemoteThumbnail(byteArrayOf(4, 5), full = false, takenMillis = taken, dateRead = true))
            val now = store.read(ref)!!
            assertEquals(taken to true, now.takenMillis to now.dateRead)
            assertArrayEquals(byteArrayOf(4, 5), now.image)
        }
    }

    @Test
    fun theDateTakenIsTheOneTheFileSays() {
        val zone = ZoneId.of("America/Buenos_Aires")
        val now = Instant.parse("2026-12-30T00:00:00Z").toEpochMilli()
        fun photo(text: String?, offset: String? = null) = RemoteTakenDates.photo(text, offset, zone, now)?.let { Instant.ofEpochMilli(it).toString() }
        assertEquals("2024-05-12T13:15:30Z", photo("2024:05:12 10:15:30"))
        assertEquals("2024-05-12T08:15:30Z", photo("2024:05:12 10:15:30", "+02:00"))
        assertEquals("a wrong offset is ignored", "2024-05-12T13:15:30Z", photo("2024:05:12 10:15:30", "??"))
        for (nothing in listOf(null, "", "0000:00:00 00:00:00", "    :  :     :  :  ", "1904:01:01 00:00:00", "2030:01:01 00:00:00", "2024:02:31 10:00:00")) {
            assertNull(nothing, photo(nothing))
        }
        assertEquals(Instant.parse("2024-05-12T10:15:30Z").toEpochMilli(), RemoteTakenDates.video("20240512T101530.000Z", now))
        assertNull(RemoteTakenDates.video("19040101T000000.000Z", now))
    }

    @Test
    fun theNamesOfWhatIsSavedDoNotChange() {
        // Another name would leave everything saved by earlier versions without use.
        assertEquals("94c66d7c9f1823685ee8e7a6299500bd", remoteKey("nas", "/Fotos/ñ.jpg"))
    }
}
