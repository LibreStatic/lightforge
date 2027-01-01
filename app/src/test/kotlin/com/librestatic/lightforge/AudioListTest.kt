package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.audioplayer.AudioPlayer
import com.librestatic.lightforge.feature.audioplayer.AudioPlayerState
import com.librestatic.lightforge.feature.audioplayer.AudioPlayerStatus
import com.librestatic.lightforge.feature.audioplayer.AudioQueue
import com.librestatic.lightforge.feature.audioplayer.AudioTrack
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import com.librestatic.lightforge.core.model.DeviceVolumes
import org.junit.After
import org.junit.Before
import org.junit.Test

class AudioListTest {
    private fun item(id: Long, volume: String = "external_primary", mime: String = "audio/mpeg") = AudioItemEntity(
        volume, id, "music", mime, "$id.mp3", null, null, null, null, null, 7, 1_000, null, 1, 2, 3, 4, 1_600_000_000_123, 6, "b",
        "a/b/", false, false, null, true, 0,
    )

    @Before fun connectACard() = DeviceVolumes.install { setOf("external_primary", "1234-abcd") }
    @After fun takeItOut() = DeviceVolumes.install(null)

    @Test fun nothingOfAServerReachesARequestToAndroid() {
        val mixed = listOf(item(1), item(2, "server:nas"), item(3, "1234-abcd"), item(4, "cloud"))
        assertEquals(listOf(listOf(mixed[0], mixed[2])), audioDeletions(mixed))
        assertEquals("what is shared", listOf(mixed[0], mixed[2]), onDevice(mixed))
        assertEquals(emptyList<List<AudioItemEntity>>(), audioDeletions(listOf(item(2, "server:nas"))))
        assertNull(audioShareIntent(listOf(item(2, "server:nas"))))
    }

    @Test fun manyFilesAreDeletedInPartsWithoutLosingAny() {
        val parts = audioDeletions((1L..1_201L).map { item(it) })
        assertEquals(listOf(500, 500, 201), parts.map { it.size })
        assertEquals(1_201, parts.flatten().toSet().size)
    }

    @Test fun aRowOfAServerIsTheSameFileAsInItsFolder() {
        val ref = RemoteMediaRef("nas", RemotePath(listOf("a", "b", "2.mp3")), 7, 1_600_000_000_123, MediaKind.Image, "audio/mpeg")
        assertEquals(ref, item(2, "server:nas").ref())
        assertEquals(ref.key, item(2, "server:nas").ref()!!.key)
        assertNull(item(2).ref())
    }

    @Test fun theListSaysWhyItIsEmpty() {
        assertEquals(AudioListState.NeedsAccess, audioListState(granted = false, count = 0, loading = false))
        assertEquals(AudioListState.Empty, audioListState(granted = true, count = 0, loading = false))
        assertEquals(AudioListState.Loading, audioListState(granted = true, count = 0, loading = true))
        assertEquals("the audio of servers needs no permission", AudioListState.Shown(true), audioListState(granted = false, count = 2, loading = false))
    }

    @Test fun aDeletedOrRenamedFolderOfAServerLeavesTheQueue() {
        fun ref(connection: String, vararg path: String) = RemoteMediaRef(connection, RemotePath(path.toList()), 1, 1, MediaKind.Image, "audio/mpeg")
        val inside = listOf(ref("nas", "m", "a.mp3"), ref("nas", "m", "deep", "b.mp3"))
        val others = listOf(ref("nas", "m2", "a.mp3"), ref("nas", "z.mp3"), ref("other", "m", "a.mp3"))
        val known = (inside + others).associateBy { it.key }
        val removed = ArrayList<Set<String>>()
        val names = (inside + others).map(::serverAudioId) + deviceAudioId("external_primary", 1) + "server/unknown"
        val player = object : AudioPlayer {
            override val state = MutableStateFlow<AudioPlayerState?>(
                AudioPlayerState(AudioQueue(names.map { AudioTrack(id = it, uri = it, title = it) }, 0), AudioPlayerStatus.Playing),
            )

            override fun remove(ids: Set<String>) { removed += ids }
            override fun play(queue: AudioQueue) = error("not asked")
            override fun togglePlayback() = error("not asked")
            override fun next() = error("not asked")
            override fun previous() = error("not asked")
            override fun seekTo(positionMillis: Long) = error("not asked")
            override fun close() = error("not asked")
        }
        removeGoneAudio(player, "nas", RemotePath(listOf("m")), known::get)
        assertEquals(listOf(inside.map(::serverAudioId).toSet()), removed)
        removeGoneAudio(player, "nas", RemotePath(listOf("nothing")), known::get)
        assertEquals(1, removed.size)
    }
}
