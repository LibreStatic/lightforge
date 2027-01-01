package com.librestatic.lightforge.core.data

import androidx.paging.PagingSource
import androidx.room.Room
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.model.AudioKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerAudioRepositoryTest {
    private val database =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java).allowMainThreadQueries().build()
    private val servers = ServerAudioRepository(database)
    private val lists = AudioListRepository(database)
    private val kinds = AudioKind.entries.toSet()

    @After fun close() = database.close()

    private fun sound(name: String, size: Long = 10, modified: Long = 1_600_000_000_123) = ServerSound(name, "audio/mpeg", size, modified)

    private fun device(id: Long, name: String, folder: String = "Music/", bucket: Long = 7, date: Long = id, kind: AudioKind = AudioKind.Music) =
        AudioItemEntity(
            "external_primary", id, kind.key, "audio/mpeg", name, null, null, null, null, null, 1, 1, null, 1, 1, date, 1, 1,
            bucket, "Music", folder, false, false, null, true, 1,
        )

    private suspend fun shown(scope: AudioScope = AudioScope.Everything, sort: AlbumSort = AlbumSort.NameAscending) =
        lists.all(AudioListRequest(scope, kinds, sort)).map { "${it.relativePath}${it.displayName}" }

    @Test fun aFolderIsKeptAsItsLastListing() = runBlocking {
        servers.saveFolder("nas", "/a", listOf(sound("1.mp3"), sound("2.mp3")), whole = true)
        servers.learnDuration("nas", "/a/1.mp3", 5_000)
        servers.learnDuration("nas", "/a/2.mp3", 6_000)
        servers.saveFolder("nas", "/a", listOf(sound("1.mp3"), sound("2.mp3", size = 11)), whole = true)
        val rows = lists.all(AudioListRequest(AudioScope.Everything, kinds, AlbumSort.NameAscending))
        assertEquals("a new version has to be looked at again", listOf(5_000L, 0L), rows.map { it.durationMillis })
        assertEquals("needed to ask for the file", 1_600_000_000_123, rows.first().generationModified)

        servers.saveFolder("nas", "/a", listOf(sound("3.mp3")), whole = false)
        assertEquals(listOf("a/1.mp3", "a/2.mp3", "a/3.mp3"), shown())
        servers.saveFolder("nas", "/a", listOf(sound("3.mp3")), whole = true)
        assertEquals(listOf("a/3.mp3"), shown())
    }

    @Test fun whatIsGoneOrNoLongerShownLeaves() = runBlocking {
        for (folder in listOf("/a", "/a/b", "/ab", "/c")) servers.saveFolder("nas", folder, listOf(sound("x.mp3")), whole = true)
        servers.saveFolder("other", "/a", listOf(sound("y.mp3")), whole = true)
        servers.finish("nas", "/a", seen = setOf("/a"), unread = emptySet())
        assertEquals(setOf("a/x.mp3", "ab/x.mp3", "c/x.mp3", "a/y.mp3"), shown().toSet())
        servers.show(setOf("nas")) { _, folder -> folder != "/c" }
        assertEquals(setOf("a/x.mp3", "ab/x.mp3"), shown().toSet())
        servers.moved("nas", "/a", "/z/a")
        assertEquals(setOf("z/a/x.mp3", "ab/x.mp3"), shown().toSet())
        servers.moved("nas", "/ab/x.mp3", "/ab/w.mp3")
        assertEquals(setOf("z/a/x.mp3", "ab/w.mp3"), shown().toSet())
        servers.deleted("nas", "/z")
        servers.deleted("nas", "/ab/w.mp3")
        assertEquals(emptyList<String>(), shown())
    }

    @Test fun theAudioOfTheDeviceIsLeftAloneAndABackupTakesOnlyThat() = runBlocking {
        database.audioDao().upsertItems(listOf(device(1, "own.mp3")))
        servers.saveFolder("nas", "/Music", listOf(sound("far.mp3")), whole = true)
        assertEquals(listOf("own.mp3"), database.audioDao().backupItems(kinds.map { it.key }).map { it.displayName })
        assertEquals(1L, database.audioDao().observeCount(kinds.map { it.key }).first())
        servers.show(emptySet()) { _, _ -> false }
        servers.finish("nas", "/", emptySet(), emptySet())
        assertEquals(listOf("Music/own.mp3"), shown())
    }

    @Test fun listsFollowTheirPlaceTheKindsAndTheOrder() = runBlocking {
        database.audioDao().upsertItems(
            listOf(
                device(1, "song 10.mp3", date = 30), device(2, "song 2.mp3", date = 20), device(3, "in.mp3", "Music/Sub/", 8, 10),
                device(4, "ring.mp3", "Ringtones/", 9, 40, AudioKind.Ringtone),
            ),
        )
        assertEquals(listOf("Music/song 2.mp3", "Music/song 10.mp3"), shown(AudioScope.Album("external_primary", 7)))
        assertEquals(listOf("Music/song 10.mp3", "Music/song 2.mp3"), shown(AudioScope.Folder("external_primary", "Music/", false), AlbumSort.NewestFirst))
        assertEquals(3, shown(AudioScope.Folder("external_primary", "Music/", true)).size)
        val music = AudioListRequest(AudioScope.Everything, setOf(AudioKind.Music))
        assertEquals(3L, lists.count(music).first())
        assertEquals(0L, lists.count(music.copy(kinds = emptySet())).first())
        val page = lists.pages(music).load(PagingSource.LoadParams.Refresh(null, 2, true)) as PagingSource.LoadResult.Page
        assertEquals(listOf(1L, 2L), page.data.map { it.mediaStoreId })
        assertEquals(listOf("song 2.mp3", "song 10.mp3"), lists.folderOf(page.data.first(), kinds).map { it.displayName })
    }
}
