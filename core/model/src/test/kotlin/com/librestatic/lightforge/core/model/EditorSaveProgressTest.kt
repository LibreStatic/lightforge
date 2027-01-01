package com.librestatic.lightforge.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSaveProgressTest {
    private fun media(id: Long, stack: TimelineStack? = null) = TimelineMedia(
        key = MediaKey("external_primary", id), kind = MediaKind.Image, generationModified = 1,
        timelineSortMillis = 1_000, width = 10, height = 10, durationMillis = 0, stack = stack,
    )

    @Test
    fun `fraction is exact only when the total is known`() {
        assertNull(exactSaveFraction(10, 0))
        assertNull(exactSaveFraction(10, -1))
        assertEquals(0.5f, exactSaveFraction(50, 100)!!, 0f)
        assertEquals(1f, exactSaveFraction(200, 100)!!, 0f)
        assertEquals(0f, exactSaveFraction(-5, 100)!!, 0f)
    }

    @Test
    fun `percent is whole and null while unknown`() {
        assertNull(EditorSaveProgress(EditorSaveStage.Preparing).percent)
        assertEquals(42, EditorSaveProgress(EditorSaveStage.Saving, 0.426f).percent)
        assertEquals(100, EditorSaveProgress(EditorSaveStage.Saving, 1f).percent)
    }

    @Test
    fun `throttle lets through only a changed percent, stage or unknown`() {
        val throttle = SaveProgressThrottle()
        assertTrue(throttle.accept(EditorSaveProgress(EditorSaveStage.Saving, 0.001f)))
        assertFalse(throttle.accept(EditorSaveProgress(EditorSaveStage.Saving, 0.004f)))
        assertTrue(throttle.accept(EditorSaveProgress(EditorSaveStage.Saving, 0.011f)))
        assertFalse(throttle.accept(EditorSaveProgress(EditorSaveStage.Saving, 0.014f)))
        assertTrue(throttle.accept(EditorSaveProgress(EditorSaveStage.AddingToLibrary, 0.014f)))
        assertTrue(throttle.accept(EditorSaveProgress(EditorSaveStage.AddingToLibrary, null)))
        assertFalse(throttle.accept(EditorSaveProgress(EditorSaveStage.AddingToLibrary, null)))
    }

    @Test
    fun `placeholder goes right before its source and never collides with a real key`() {
        val source = TimelineEntry.Media(media(7))
        val slot = PendingSaveSlot(id = 1, sourceKey = source.value.key)
        val result = withPendingSaveTiles(source, listOf(slot))
        assertEquals(2, result.size)
        val placeholder = (result[0] as TimelineEntry.Media).value
        assertEquals(1L, placeholder.pendingSaveId)
        assertEquals(source.value.timelineSortMillis, placeholder.timelineSortMillis)
        assertNotEquals(source.stableKey, result[0].stableKey)
        assertEquals(Long.MAX_VALUE - 1, placeholder.key.mediaStoreId)
        assertEquals(source, result[1])
    }

    @Test
    fun `several saves of one photo show the newest first and other entries are untouched`() {
        val source = TimelineEntry.Media(media(7))
        val slots = listOf(PendingSaveSlot(1, source.value.key), PendingSaveSlot(2, source.value.key))
        val result = withPendingSaveTiles(source, slots)
        assertEquals(listOf(2L, 1L), result.dropLast(1).map { (it as TimelineEntry.Media).value.pendingSaveId })
        val other = TimelineEntry.Media(media(8))
        assertEquals(listOf<TimelineEntry>(other), withPendingSaveTiles(other, slots))
        val header = TimelineEntry.DayHeader(1)
        assertEquals(listOf<TimelineEntry>(header), withPendingSaveTiles(header, slots))
    }

    @Test
    fun `no tile when the source is not loaded or hides inside a stack`() {
        val slots = listOf(PendingSaveSlot(1, MediaKey("external_primary", 99)))
        assertEquals(1, withPendingSaveTiles(TimelineEntry.Media(media(7)), slots).size)
        val stacked = TimelineEntry.Media(media(99, TimelineStack("s", "r", 2)))
        assertEquals(1, withPendingSaveTiles(stacked, slots).size)
        assertEquals(1, withPendingSaveTiles(TimelineEntry.Media(media(99)), emptyList()).size)
    }

    @Test
    fun `placeholder steps aside once the finished copy is in the data`() {
        val source = TimelineEntry.Media(media(7))
        val copy = TimelineEntry.Media(media(20))
        val slot = PendingSaveSlot(1, source.value.key, completedKey = copy.value.key)
        val seen = HashSet<MediaKey>()
        val forgotten = mutableListOf<PendingSaveSlot>()
        // The copy sorts before its source: it is met first.
        assertEquals(listOf<TimelineEntry>(copy), withPendingSaveTiles(copy, listOf(slot), seen) { forgotten += it })
        assertEquals(listOf<TimelineEntry>(source), withPendingSaveTiles(source, listOf(slot), seen) { forgotten += it })
        assertEquals(listOf(slot), forgotten)
        // A pass that never meets the copy still shows the placeholder.
        assertEquals(2, withPendingSaveTiles(source, listOf(slot), HashSet()).size)
    }

    @Test
    fun `a copy listed on another day waits behind its placeholder until it is next to its source`() {
        val source = TimelineEntry.Media(media(7))
        val place = source.value.timelineSortMillis
        val slot = PendingSaveSlot(1, source.value.key, completedKey = media(20).key, completedSortMillis = place)
        val forgotten = mutableListOf<PendingSaveSlot>()
        val today = TimelineEntry.Media(media(20).copy(timelineSortMillis = place + 86_400_000L))
        val first = HashSet<MediaKey>()
        assertEquals(emptyList<TimelineEntry>(), withPendingSaveTiles(today, listOf(slot), first) { forgotten += it })
        assertEquals(2, withPendingSaveTiles(source, listOf(slot), first) { forgotten += it }.size)
        assertEquals(emptyList<PendingSaveSlot>(), forgotten)

        val moved = TimelineEntry.Media(media(20).copy(timelineSortMillis = place))
        val second = HashSet<MediaKey>()
        assertEquals(listOf<TimelineEntry>(moved), withPendingSaveTiles(moved, listOf(slot), second) { forgotten += it })
        assertEquals(listOf<TimelineEntry>(source), withPendingSaveTiles(source, listOf(slot), second) { forgotten += it })
        assertEquals(listOf(slot), forgotten)
    }
}
