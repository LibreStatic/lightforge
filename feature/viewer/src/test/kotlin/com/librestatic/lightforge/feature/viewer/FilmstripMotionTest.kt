package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class FilmstripMotionTest {
    private val sizes = FilmstripSizes(thumbnailWidth = 48f, selectedWidth = 60f, frameWidth = 60f)

    @Test
    fun frameCountGrowsWithTheVideoWithinLimits() {
        assertEquals(3, filmstripFrameCount(0))
        assertEquals(3, filmstripFrameCount(2_000))
        assertEquals(8, filmstripFrameCount(14_000))
        assertEquals(40, filmstripFrameCount(3_600_000))
    }

    @Test
    fun aClosedThumbnailIsCentredAndItsLineMovesInside() {
        val item = FilmstripItemMotion(selected = true, open = false, playhead = 0f, frameCount = 8)
        assertEquals(30f, item.anchor(sizes), 0f)
        assertEquals(5f, item.line(sizes, inset = 5f), 0f)
        item.playhead = 1f
        assertEquals(30f, item.anchor(sizes), 0f)
        assertEquals(55f, item.line(sizes, inset = 5f), 0f)
    }

    @Test
    fun openFramesKeepTheLineAtTheCentre() {
        listOf(0f, 0.25f, 1f).forEach { playhead ->
            val item = FilmstripItemMotion(selected = true, open = true, playhead = playhead, frameCount = 8)
            assertEquals(480f, item.width(sizes), 0f)
            assertEquals(480f * playhead, item.anchor(sizes), 0f)
            assertEquals(item.anchor(sizes), item.line(sizes, inset = 5f), 0f)
        }
    }
}
