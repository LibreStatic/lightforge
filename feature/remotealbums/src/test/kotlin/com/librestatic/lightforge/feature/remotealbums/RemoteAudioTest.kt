package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaHeader
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.feature.photos.PhotosFilter
import java.io.DataOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteAudioTest {
    @get:Rule val temporary = TemporaryFolder()

    private val path = RemotePath.parse("/a")

    private fun file(name: String, size: Long = 10) = RemoteItem(name, directory = false, size = size, modifiedMillis = 5)

    private fun folder(items: List<RemoteItem>, types: Map<String, RemoteFileType>? = emptyMap()) =
        remoteFolder("c", path, items, truncated = false, readAtMillis = 0, types = types)

    private fun RemoteFolder.heard() = sounds.map { it.name to it.mimeType }

    @Test
    fun theContentTellsAudioApart() {
        fun sound(head: ByteArray, name: String) = MediaHeader.sound(head, name)
        assertEquals("audio/mpeg", sound("ID3".toByteArray() + ByteArray(20), "x"))
        assertEquals("audio/flac", sound("fLaC".toByteArray() + ByteArray(20), "x.mp3"))
        assertEquals("audio/aac", sound("ID3".toByteArray() + ByteArray(20), "x.aac"))
        assertEquals("audio/mp4", sound(container("M4A "), "x"))
        assertEquals("audio/mp4", sound(container("isom"), "x.m4a"))
        assertNull(sound("just some words".toByteArray(), "x.mp3"))
        assertNull(sound(ByteArray(40), "x.bin"))
    }

    /** The picture of a song costs what the one of a video does, and the song itself never comes for it. */
    @Test
    fun theCoverOfASongFollowsTheRulesOfVideosAndNeverLoadsTheWholeFile() {
        val song = folder(listOf(file("song.mp3"))).sounds.single()
        val settings = RemoteAlbumSettings(playVideos = RemoteNetworkUse(wifi = true, mobile = true))
        assertTrue(settings.thumbnailEffort(song, RemoteNetwork.Wifi).full)
        assertTrue(settings.thumbnailEffort(song, RemoteNetwork.Mobile).full)
        assertFalse(settings.copy(playVideos = RemoteNetworkUse(wifi = true, mobile = false)).thumbnailEffort(song, RemoteNetwork.Mobile).full)
        assertFalse(settings.thumbnailEffort(song, null).full)

        val everything = RemoteAutoLoad(photos = true, small = true, videos = true, maxMb = 100)
        assertFalse(everything.loads(song))
        assertFalse(everything.isSmall(song))
        assertTrue(everything.loads(folder(listOf(file("photo.jpg"))).media.single()))
    }

    @Test
    fun audioIsListedByNameAndNeverAmongPhotos() {
        val found = folder(listOf(file("song 10.mp3"), file("photo.jpg"), file("song 2.mp3"), file("notes.txt")))

        assertEquals(listOf("song 2.mp3" to "audio/mpeg", "song 10.mp3" to "audio/mpeg"), found.heard())
        assertEquals(listOf("photo.jpg"), found.media.map { it.name })
        assertTrue(found.sounds.all { it.isAudio })
    }

    /** Even where the files that are something else stay in sight. */
    @Test
    fun aSoundIsNeverAlsoAnOtherFile() {
        val items = listOf(file("song.mp3"), file("notes.txt"))
        for (types in listOf(null, emptyMap<String, RemoteFileType>())) {
            val found = folder(items, types)
            val places = found.places("c", path, looking = true, keep = true)

            assertEquals(listOf("notes.txt"), places.map { it.name })
            assertEquals(listOf("song.mp3", "notes.txt"), found.filesToShow(places, emptySet()).map { it.name })
        }
        val looked = folder(items, types = null).corrected("c", path, items, mapOf("song.mp3" to RemoteFileType(10, 5, null, "audio/mpeg")))
        assertEquals(emptyList<String>(), looked.others.map { it.name }.filter { it == "song.mp3" })
    }

    @Test
    fun audioShowsWithEverythingAndIsNoPhotoNorVideo() {
        val found = folder(listOf(file("song.mp3"), file("photo.jpg"), file("clip.mp4")))
        fun shown(filters: Set<PhotosFilter>) =
            visibleMedia(found.filesToShow(emptyList(), filters), filters, RemoteMediaSort.Name, sorted = null).map { it.name }

        assertEquals(listOf("clip.mp4", "photo.jpg", "song.mp3"), shown(emptySet()))
        assertEquals(listOf("photo.jpg"), shown(setOf(PhotosFilter.Photos)))
        assertEquals(listOf("clip.mp4"), shown(setOf(PhotosFilter.Videos)))
        assertTrue(found.filesToShow(emptyList(), emptySet()).last().isAudio)
    }

    @Test
    fun aFolderCountsItsAudio() {
        assertEquals(1, folder(listOf(file("song.mp3"))).facts().count)
        assertEquals(2, folder(listOf(file("song.mp3"), file("photo.jpg"), file("notes.txt"))).facts().count)
    }

    /** Also when it is told again after a wait, which is how it comes out of the connections. */
    @Test
    fun aMissingPasswordIsNotARefusedOne() {
        val missing = secretMissing()
        val again = RemoteStorageException(missing.failure, null, missing)

        assertEquals(RemoteProblem.PasswordMissing, RemoteProblem.of(missing))
        assertEquals(RemoteProblem.PasswordMissing, RemoteProblem.of(again))
        assertEquals(RemoteProblem.Password, RemoteProblem.of(RemoteStorageException(RemoteFailure.AUTHENTICATION)))
        assertEquals(R.string.remote_albums_problem_no_password, remoteProblemText(RemoteProblem.PasswordMissing))
        assertEquals(R.string.remote_albums_problem_password, remoteProblemText(RemoteProblem.Password))
        assertEquals(R.string.remote_restore_check_password, retryText(RemoteProblem.PasswordMissing))
        assertEquals(R.string.remote_albums_retry, retryText(RemoteProblem.Password))
    }

    @Test
    fun aServerThatSignsInWithAKeyFileAsksForTheKeyFile() {
        val problem = RemoteProblem.of(secretMissing(keyFile = true))

        assertEquals(RemoteProblem.KeyMissing, problem)
        assertEquals(R.string.remote_restore_choose_key, retryText(problem))
        assertEquals(R.string.remote_restore_choose_key, secretNeededText(keyFile = true))
        assertEquals(R.string.remote_restore_check_password, secretNeededText(keyFile = false))
    }

    @Test
    fun lookingAtFilesFindsAudioAndTakesOutWhatIsNot() {
        val items = listOf(file("a.mp3"), file("b"), file("c.mp3"))
        val before = folder(items)

        val after = before.corrected(
            "c", path, items,
            mapOf(
                "a.mp3" to RemoteFileType(10, 5, null, ""),
                "b" to RemoteFileType(10, 5, null, "audio/flac"),
                "c.mp3" to RemoteFileType(10, 5, null, "audio/mpeg"),
            ),
        )

        assertEquals(listOf("b" to "audio/flac", "c.mp3" to "audio/mpeg"), after.heard())
        assertEquals(emptyList<RemoteMediaRef>(), after.media)
        assertEquals(listOf("a.mp3"), after.others.map { it.name })
    }

    @Test
    fun selectedAudioStaysSelectedWhileItIsTheSameFile() {
        val before = folder(listOf(file("a.mp3"), file("b.mp3"), file("photo.jpg")))
        val selected = (before.sounds + before.media).toSet()

        assertEquals(selected, selected.stillIn(before.files))
        // One is gone and a new one came.
        val after = folder(listOf(file("a.mp3"), file("photo.jpg"), file("c.mp3")))
        assertEquals(listOf("a.mp3", "photo.jpg"), selected.stillIn(after.files).map { it.name }.sorted())
        // Another file with the same name is not the one that was chosen, and must not be deleted for it.
        val replaced = before.sounds.map { if (it.name == "a.mp3") it.copy(size = it.size + 1) else it }
        assertEquals(listOf("b.mp3"), selected.stillIn(listOf(replaced)).map { it.name })
    }

    @Test
    fun aFolderWithoutAudioCostsNothingMore() {
        val items = List(1_000) { file("p$it.jpg") } + file("notes")
        val before = folder(items)

        val after = before.corrected("c", path, items, mapOf("notes" to RemoteFileType(10, 5, null, "")))

        assertSame(before.sounds, after.sounds)
    }

    @Test
    fun whatWasSavedBeforeAudioIsStillGoodAndIsNotLookedAtAgain() {
        val server = FakeServer()
        val types = RemoteFileTypes(temporary.root, RemoteSessions { _, _ -> server.connect() })
        val saved = File(File(temporary.root, remoteKey("c")), remoteKey("c", path.toString()))
        saved.parentFile!!.mkdirs()
        DataOutputStream(GZIPOutputStream(saved.outputStream())).use {
            it.writeByte(2)
            it.writeInt(2)
            for ((name, type) in listOf("song.mp3" to "", "photo" to "image/jpeg")) {
                it.writeUTF(name)
                it.writeLong(10)
                it.writeLong(5)
                it.writeUTF(type)
            }
        }

        val read = types.saved("c", path)

        assertEquals(RemoteFileType(10, 5, "image/jpeg"), read["photo"])
        val found = folder(listOf(file("song.mp3"), file("photo")), read)
        assertEquals(listOf("song.mp3" to "audio/mpeg"), found.heard())
        assertEquals(0, found.unchecked.size)
    }
}
