package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoBarVisibilityTest {
    @Test
    fun playingVideoHidesStripAndSaveFrame() {
        val v = VideoBarVisibility.of(isVideo = true, isPlaying = true, hasSaveFrame = true, videoReady = true)
        assertEquals(VideoBarVisibility(showFilmstrip = false, showSaveFrame = false), v)
    }

    @Test
    fun playingVideoKeepsTheStripWhenItIsTheOnlyWayToSeek() {
        val v = VideoBarVisibility.of(isVideo = true, isPlaying = true, hasSaveFrame = true, videoReady = true, stripSeeks = true)
        assertEquals(VideoBarVisibility(showFilmstrip = true, showSaveFrame = false), v)
    }

    @Test
    fun pausedVideoShowsStripAndSaveFrame() {
        val v = VideoBarVisibility.of(isVideo = true, isPlaying = false, hasSaveFrame = true, videoReady = true)
        assertEquals(VideoBarVisibility(showFilmstrip = true, showSaveFrame = true), v)
    }

    @Test
    fun saveFrameNeedsActionAndReadyVideo() {
        assertEquals(false, VideoBarVisibility.of(true, false, hasSaveFrame = false, videoReady = true).showSaveFrame)
        assertEquals(false, VideoBarVisibility.of(true, false, hasSaveFrame = true, videoReady = false).showSaveFrame)
    }

    @Test
    fun photosAlwaysKeepTheStrip() {
        val v = VideoBarVisibility.of(isVideo = false, isPlaying = true, hasSaveFrame = true, videoReady = true)
        assertEquals(true, v.showFilmstrip)
        assertEquals(false, v.showSaveFrame)
    }
}
