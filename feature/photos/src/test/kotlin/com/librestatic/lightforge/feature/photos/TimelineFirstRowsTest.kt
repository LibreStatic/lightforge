package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineFirstRowsTest {
    private fun media(id: Long) = TimelineMedia(MediaKey("external_primary", id), MediaKind.Image, 1, id, 10, 10, 0)
    private fun request(size: Int) = { _: Int, media: TimelineMedia -> ThumbnailRequest(media.key, 1, size, size) }

    @Test
    fun hiddenItemsAndCopiesBeingSavedLeaveNoTrace() {
        val items = listOf(
            TimelineEntry.DayHeader(1), TimelineEntry.Media(media(1)), TimelineEntry.Media(media(2).copy(isHiddenOverlay = true)),
            TimelineEntry.Media(media(3).copy(pendingSaveId = 9)), TimelineEntry.Media(media(4)), TimelineEntry.DayHeader(0),
        )
        val (rows, pictures) = firstScreen(items, request(100))
        assertEquals(items.take(2) + items[4], rows)
        assertEquals(listOf(1L, 4L), pictures.map { it.mediaKey.mediaStoreId })
    }

    @Test
    fun picturesStopOnceTheyFillTheLargestScreen() {
        val items = List(1_000) { TimelineEntry.Media(media(it.toLong())) }
        val (large, largePictures) = firstScreen(items, request(1_000))
        assertEquals(7, largePictures.size)
        assertTrue(large.size in 8..60)
        assertEquals(120, firstScreen(items, request(50)).second.size)
    }
}
