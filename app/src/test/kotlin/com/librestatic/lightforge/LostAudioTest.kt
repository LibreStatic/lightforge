package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.feature.audioplayer.AudioPlayer
import com.librestatic.lightforge.feature.audioplayer.AudioPlayerState
import com.librestatic.lightforge.feature.audioplayer.AudioPlayerStatus
import com.librestatic.lightforge.feature.audioplayer.AudioQueue
import com.librestatic.lightforge.feature.audioplayer.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LostAudioTest {
    private class Player(vararg names: String) : AudioPlayer {
        override val state = MutableStateFlow<AudioPlayerState?>(
            if (names.isEmpty()) null
            else AudioPlayerState(AudioQueue(names.map { AudioTrack(id = it, uri = it, title = it) }, 0), AudioPlayerStatus.Playing),
        )
        val removed = ArrayList<Set<String>>()

        override fun remove(ids: Set<String>) { removed += ids }
        override fun play(queue: AudioQueue) = error("not asked")
        override fun togglePlayback() = error("not asked")
        override fun next() = error("not asked")
        override fun previous() = error("not asked")
        override fun seekTo(positionMillis: Long) = error("not asked")
        override fun close() = error("not asked")
    }

    private fun item(id: Long, trashed: Boolean = false, accessible: Boolean = true) = AudioItemEntity(
        volumeName = "external_primary", mediaStoreId = id, kind = "music", mimeType = "audio/mpeg", displayName = "$id.mp3",
        title = null, artist = null, album = null, albumId = null, trackNumber = null, sizeBytes = 100, durationMillis = 1_000,
        dateTakenMillis = null, dateAddedSeconds = 1, dateModifiedSeconds = 2, timelineSortMillis = 3, generationAdded = 4,
        generationModified = 5, bucketId = 6, bucketDisplayName = "Music", relativePath = "Music/", isFavorite = false,
        isTrashed = trashed, dateExpiresSeconds = null, isAccessible = accessible, lastSeenScanId = 0,
        nameSortKey = "$id", pathSortKey = "$id",
    )

    private fun lost(player: Player, vararg left: AudioItemEntity) = runBlocking {
        removeLostAudio(player) { volume, id -> left.find { it.volumeName == volume && it.mediaStoreId == id } }
        player.removed
    }

    @Test
    fun whatWasDeletedTrashedOrIsNoLongerAllowedLeavesTheQueue() {
        val player = Player(
            deviceAudioId("external_primary", 1), deviceAudioId("external_primary", 2), deviceAudioId("external_primary", 3),
            deviceAudioId("external_primary", 4), deviceAudioId("1234-abcd", 1),
        )

        val gone = lost(player, item(1), item(3, trashed = true), item(4, accessible = false))

        assertEquals(
            listOf(
                setOf(
                    deviceAudioId("external_primary", 2), deviceAudioId("external_primary", 3),
                    deviceAudioId("external_primary", 4), deviceAudioId("1234-abcd", 1),
                ),
            ),
            gone,
        )
    }

    /** A folder of a server can have any name. */
    @Test
    fun theAudioOfServersStays() {
        assertEquals(emptyList<Set<String>>(), lost(Player("server/c/device/external_primary/9", "server/9/9")))
    }

    @Test
    fun nothingIsAskedWhenAllIsStillThereOrNothingPlays() {
        assertEquals(emptyList<Set<String>>(), lost(Player(deviceAudioId("external_primary", 1)), item(1)))
        assertEquals(emptyList<Set<String>>(), lost(Player()))
    }
}
