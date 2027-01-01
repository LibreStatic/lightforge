package com.librestatic.lightforge.feature.audioplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioQueueTest {
    private fun track(id: String) = AudioTrack(id, "content://audio/$id", "Track $id", durationMillis = 60_000)

    private val folder = listOf("a", "b", "c", "d").map(::track)

    private fun queue(at: Int) = AudioQueue(folder, at)

    @Test
    fun aTapQueuesTheFolderFromTheTappedFile() {
        val queue = AudioQueue.forTap(folder[2], folder, queueFolder = true)
        assertEquals(folder, queue.tracks)
        assertEquals("c", queue.current.id)
        assertTrue(queue.hasNext && queue.hasPrevious)
    }

    @Test
    fun aTapPlaysOnlyThatFileWhenChosenSo() {
        val queue = AudioQueue.forTap(folder[2], folder, queueFolder = false)
        assertEquals(listOf(folder[2]), queue.tracks)
        assertFalse(queue.hasNext || queue.hasPrevious)
        assertNull(queue.next())
    }

    @Test
    fun aFileThatLeftTheFolderPlaysAloneAndRepeatedFilesCountOnce() {
        assertEquals(listOf("z"), AudioQueue.forTap(track("z"), folder, queueFolder = true).tracks.map { it.id })
        assertEquals(1, AudioQueue.forTap(folder[1], folder + folder[0], queueFolder = true).index)
        assertThrows(IllegalArgumentException::class.java) { AudioQueue(folder + folder[0], 0) }
        assertThrows(IllegalArgumentException::class.java) { AudioQueue(emptyList(), 0) }
    }

    @Test
    fun nextGoesToTheEndAndStopsThere() {
        val played = generateSequence(queue(0)) { it.next() }.map { it.current.id }.toList()
        assertEquals(listOf("a", "b", "c", "d"), played)
        assertFalse(queue(3).hasNext)
        assertNull(queue(3).next())
    }

    @Test
    fun previousStartsTheFileOverOnceItHasPlayedForAMoment() {
        assertEquals("a", queue(1).previous(positionMillis = 3_000).current.id)
        val later = queue(1)
        assertSame(later, later.previous(positionMillis = 3_001))
        val first = queue(0)
        assertSame(first, first.previous(positionMillis = 0))
    }

    @Test
    fun removingOtherFilesLeavesWhatPlaysAlone() {
        val removal = queue(2).without(setOf("a", "d")) as AudioQueueRemoval.Unaffected
        assertEquals(listOf("b", "c"), removal.queue.tracks.map { it.id })
        assertEquals("c", removal.queue.current.id)
        assertEquals(AudioQueueRemoval.Unaffected(queue(2)), queue(2).without(setOf("unknown")))
    }

    @Test
    fun removingWhatPlaysGoesOnWithTheFileAfterIt() {
        val removal = queue(1).without(setOf("b")) as AudioQueueRemoval.Moved
        assertEquals("c", removal.queue.current.id)
        assertEquals(1, removal.queue.index)
        // Several at once, the following one included.
        assertEquals("d", (queue(1).without(setOf("a", "b", "c")) as AudioQueueRemoval.Moved).queue.current.id)
    }

    @Test
    fun removingWhatPlaysAtTheEndStops() {
        assertEquals(AudioQueueRemoval.Ended, queue(3).without(setOf("d")))
        assertEquals(AudioQueueRemoval.Ended, queue(1).without(setOf("b", "c", "d")))
        assertEquals(AudioQueueRemoval.Ended, queue(0).without(folder.mapTo(mutableSetOf()) { it.id }))
    }

    @Test
    fun progressIsOnlyKnownWithALength() {
        val state = AudioPlayerState(queue(0), AudioPlayerStatus.Playing, positionMillis = 15_000)
        assertEquals(0.25f, state.progress)
        assertEquals(1f, state.copy(positionMillis = 70_000).progress)
        assertNull(state.copy(durationMillis = null).progress)
        assertNull(state.copy(durationMillis = 0).progress)
    }

    @Test
    fun aVeryLargeFolderGivesTheFilesAroundTheOneTapped() {
        val folder = List(100_000) { AudioTrack("$it", "content://audio/$it", "$it") }

        val middle = AudioQueue.forTap(folder[50_000], folder, queueFolder = true)
        assertEquals("50000", middle.current.id)
        assertEquals(AudioQueue.MostTracks, middle.tracks.size)
        assertEquals("49900", middle.tracks.first().id)

        val last = AudioQueue.forTap(folder.last(), folder, queueFolder = true)
        assertEquals(folder.last(), last.current)
        assertEquals(AudioQueue.MostTracks, last.tracks.size)
        assertEquals(folder.first(), AudioQueue.forTap(folder.first(), folder, queueFolder = true).current)
    }
}
