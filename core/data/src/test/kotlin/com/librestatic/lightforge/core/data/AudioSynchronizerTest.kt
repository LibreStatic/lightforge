package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.mediastore.AudioStoreRecord
import com.librestatic.lightforge.core.mediastore.AudioStoreSource
import com.librestatic.lightforge.core.mediastore.VolumeGeneration
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Runs against the real tables; only MediaStore is a fake. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AudioSynchronizerTest {
    private val main = "external_primary"
    private val card = "1234-5678"

    /** Answers like MediaStore: without the permission it lists this app's own files instead of failing. */
    private inner class FakeStore : AudioStoreSource {
        val rows = sortedMapOf<Pair<String, Long>, AudioStoreRecord>(compareBy({ it.first }, { it.second }))
        val connected = linkedMapOf(main to 1L)
        var version = "v1"
        var granted = true
        var broken = emptySet<String>()
        var fullReads = 0

        /** Called after each page with the number of pages read so far. */
        var afterPage: (Int) -> Unit = {}
        private var pages = 0

        fun put(id: Long, volume: String = main, path: String = "Music/", kind: AudioKind = AudioKind.Music, name: String = "Song $id.mp3") {
            val generation = connected.getValue(volume) + 1
            connected[volume] = generation
            rows[volume to id] = AudioStoreRecord(
                MediaKey(volume, id), kind, "audio/mpeg", name, "Song $id", null, null, null, null, 10, 1_000, null,
                id, id, generation, generation, 7, "Music", path, false, false, null,
            )
        }

        private fun visible(volume: String): List<AudioStoreRecord> {
            if (volume in broken) error("cannot read $volume")
            return if (granted) rows.values.filter { it.key.volumeName == volume } else emptyList()
        }

        private fun <T> page(value: T): T = value.also { afterPage(++pages) }

        override fun readIdPage(volumeName: String, afterId: Long, limit: Int): List<AudioStoreRecord> {
            if (afterId < 0) fullReads++
            return page(visible(volumeName).filter { it.key.mediaStoreId > afterId }.take(limit))
        }

        override fun readGenerationPage(volumeName: String, afterGeneration: Long, afterId: Long, limit: Int) = page(
            visible(volumeName)
                .sortedWith(compareBy({ it.generationModified }, { it.key.mediaStoreId }))
                .filter { it.generationModified > afterGeneration || it.generationModified == afterGeneration && it.key.mediaStoreId > afterId }
                .take(limit),
        )

        override fun readIdsOnly(volumeName: String, afterId: Long, limit: Int): LongArray =
            page(visible(volumeName).map { it.key.mediaStoreId }.filter { it > afterId }.take(limit).toLongArray())

        fun snapshot() = connected.map { (name, generation) -> VolumeGeneration(name, version, generation) }
    }

    private val everyKind = AudioKind.entries.map { it.key }

    private fun run(block: suspend (GalleryDatabase, FakeStore, AudioSynchronizer) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        val store = FakeStore()
        var clock = 1_000L
        val sync = AudioSynchronizer(store, database.audioDao(), { store.granted }, store::snapshot, { ++clock }, pageSize = 2)
        try {
            block(database, store, sync)
        } finally {
            database.close()
        }
    }

    private suspend fun GalleryDatabase.shown() = audioDao().observeCount(everyKind).first()

    @Test
    fun theFirstSyncReadsEverythingAndTheNextOnesOnlyWhatChanged() = run { database, store, sync ->
        (1L..5L).forEach { store.put(it) }
        assertEquals(AudioSyncResult.Complete(5), sync.sync())
        assertEquals(5L, database.shown())
        assertEquals(AudioSyncResult.Complete(0), sync.sync())

        store.put(6)
        store.put(2, name = "Renamed.mp3")
        store.rows.remove(main to 4L)
        assertEquals(AudioSyncResult.Complete(3), sync.sync())
        assertEquals(listOf(1L, 2L, 3L, 5L, 6L), database.audioDao().ids(main))
        assertEquals("Renamed.mp3", database.audioDao().item(main, 2)!!.displayName)
        assertEquals("one full read", 1, store.fullReads)
    }

    @Test
    fun aDeletionIsNoticedEvenWhenNothingElseChanged() = run { database, store, sync ->
        (1L..3L).forEach { store.put(it) }
        sync.sync()
        store.rows.remove(main to 2L)
        assertEquals(AudioSyncResult.Complete(1), sync.sync())
        assertEquals(listOf(1L, 3L), database.audioDao().ids(main))
    }

    @Test
    fun takingThePermissionAwayHidesTheAudioAndDeletesNothing() = run { database, store, sync ->
        (1L..3L).forEach { store.put(it) }
        sync.sync()
        store.granted = false
        assertEquals(AudioSyncResult.NoAccess, sync.sync())
        assertEquals(0L, database.shown())
        assertNull(database.audioDao().item(main, 1))
        assertEquals(listOf(1L, 2L, 3L), database.audioDao().ids(main))

        // Given back: what was deleted meanwhile does not return.
        store.rows.remove(main to 3L)
        store.granted = true
        sync.sync()
        assertEquals(2L, database.shown())
        assertEquals(listOf(1L, 2L), database.audioDao().ids(main))
    }

    @Test
    fun losingThePermissionInTheMiddleOfAReadDeletesNothing() {
        // Whichever read it happens in, the empty answer after it must not be taken for an empty library.
        for (lostAfter in 1..8) run { database, store, sync ->
            (1L..5L).forEach { store.put(it) }
            sync.sync()
            store.put(6)
            var seen = 0
            store.afterPage = { if (++seen == lostAfter) store.granted = false }
            val result = sync.sync()
            assertTrue(database.audioDao().ids(main).containsAll((1L..5L).toList()))
            if (!store.granted) assertEquals(AudioSyncResult.NoAccess, result)
        }
    }

    @Test
    fun withoutPermissionNothingIsRead() = run { database, store, sync ->
        store.put(1)
        store.granted = false
        store.afterPage = { error("read without permission") }
        assertEquals(AudioSyncResult.NoAccess, sync.sync())
        assertEquals(emptyList<Any>(), database.audioDao().checkpoints())
    }

    @Test
    fun anInterruptedFirstReadGoesOnWhereItStopped() = run { database, store, sync ->
        (1L..6L).forEach { store.put(it) }
        store.afterPage = { if (it == 2) store.broken = setOf(main) }
        val first = sync.sync() as AudioSyncResult.Complete
        assertEquals(setOf(main), first.failures.keys)
        assertEquals(4L, database.shown())

        store.broken = emptySet()
        assertEquals(AudioSyncResult.Complete(2), sync.sync())
        assertEquals(6L, database.shown())
        assertEquals(1, store.fullReads)
    }

    @Test
    fun aCardThatIsTakenOutIsHiddenAndComesBackAndTheRestIsUntouched() = run { database, store, sync ->
        store.put(1)
        store.connected[card] = 1
        store.put(1, card)
        store.put(2, card)
        sync.sync()
        assertEquals(3L, database.shown())

        val generation = store.connected.remove(card)!!
        assertEquals(AudioSyncResult.Complete(2), sync.sync())
        assertEquals(1L, database.shown())
        assertEquals(AudioSyncResult.Complete(0), sync.sync())

        store.connected[card] = generation
        sync.sync()
        assertEquals(3L, database.shown())
    }

    @Test
    fun aVolumeThatFailsDoesNotStopTheOthers() = run { database, store, sync ->
        store.connected[card] = 1
        store.put(1, card)
        store.put(1)
        store.broken = setOf(main)
        val result = sync.sync() as AudioSyncResult.Complete
        assertEquals(setOf(main), result.failures.keys)
        assertEquals(listOf(1L), database.audioDao().ids(card))
    }

    @Test
    fun aRebuiltMediaStoreIsReadWholeAgain() = run { database, store, sync ->
        (1L..3L).forEach { store.put(it) }
        sync.sync()
        store.version = "v2"
        store.rows.clear()
        store.connected[main] = 1
        store.put(9)
        sync.sync()
        assertEquals(listOf(9L), database.audioDao().ids(main))
        assertEquals(2, store.fullReads)
    }

    @Test
    fun aFolderIsQueuedByNameWithTheChosenKindsOnly() = run { database, store, sync ->
        store.put(1, name = "Track 10.mp3")
        store.put(2, name = "Track 2.mp3")
        store.put(3, name = "Ring.mp3", kind = AudioKind.Ringtone)
        store.put(4, path = "Music/Album/")
        sync.sync()
        val usual = AudioKind.Default.map { it.key }
        assertEquals(listOf(2L, 1L), database.audioDao().folderItems(main, "Music/", usual).map { it.mediaStoreId })
        // Showing more kinds needs no new read.
        assertEquals(listOf(3L, 2L, 1L), database.audioDao().folderItems(main, "Music/", everyKind).map { it.mediaStoreId })
        assertEquals(3L, database.audioDao().observeCount(usual).first())
    }
}
