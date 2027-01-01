package com.librestatic.lightforge.feature.settings

import com.librestatic.lightforge.core.preferences.GestureSettings
import com.librestatic.lightforge.core.preferences.OperationSettings
import com.librestatic.lightforge.core.preferences.PlaybackSettings
import com.librestatic.lightforge.core.preferences.ThumbnailSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSummariesTest {
    private fun SettingsSummary.labels() = parts.map { it.label }

    @Test fun `default playback lists active values and is default`() {
        val s = playbackSummary(PlaybackSettings())
        assertEquals(
            listOf(R.string.settings_summary_autoplay, R.string.settings_summary_muted, R.string.settings_summary_remembers_position),
            s.labels(),
        )
        assertTrue(s.isDefault)
    }

    @Test fun `changed playback lists changed values first and drops the default flag`() {
        val s = playbackSummary(PlaybackSettings(loopVideos = true, maximumBrightness = true))
        assertEquals(
            listOf(R.string.settings_summary_loop, R.string.settings_summary_autoplay, R.string.settings_summary_muted),
            s.labels(),
        )
        assertFalse(s.isDefault)
    }

    @Test fun `maximum brightness is summarised with the viewer, not playback`() {
        val playback = PlaybackSettings(maximumBrightness = true)
        assertTrue(playbackSummary(playback).isDefault)
        val s = gesturesSummary(GestureSettings(), playback)
        assertEquals(R.string.settings_summary_max_brightness, s.labels().first())
        assertFalse(s.isDefault)
    }

    @Test fun `playback with nothing enabled says so`() {
        val s = playbackSummary(PlaybackSettings(false, false, false, false, false))
        assertEquals(listOf(R.string.settings_summary_none), s.labels())
        assertFalse(s.isDefault)
    }

    @Test fun `default gestures show two phrases`() {
        val s = gesturesSummary(GestureSettings())
        assertEquals(listOf(R.string.settings_summary_swipe_close, R.string.settings_summary_double_tap_zoom), s.labels())
        assertTrue(s.isDefault)
    }

    @Test fun `thumbnails keep the column summary first`() {
        assertEquals(R.string.settings_summary_columns_auto, thumbnailsSummary(ThumbnailSettings()).parts.first().label)
        val s = thumbnailsSummary(ThumbnailSettings(gridColumns = 5, animateMedia = true))
        assertEquals(SummaryPart(R.string.settings_summary_columns, 5), s.parts.first())
        assertEquals(R.string.settings_summary_animated, s.parts[1].label)
        assertFalse(s.isDefault)
    }

    @Test fun `thumbnails with nothing enabled only show columns`() {
        val s = thumbnailsSummary(ThumbnailSettings(false, false, false, false, false, false).copy(cropToFill = true))
        assertEquals(listOf(R.string.settings_summary_columns_auto), s.labels())
    }

    @Test fun `showing whole photos is what the summary says and not the cut ones`() {
        val s = thumbnailsSummary(ThumbnailSettings(cropToFill = false))
        assertEquals(R.string.settings_summary_whole_photos, s.parts[1].label)
        assertFalse(s.isDefault)
    }

    @Test fun `operations default and changed`() {
        assertEquals(listOf(R.string.settings_summary_keep_dates), operationsSummary(OperationSettings()).labels())
        assertTrue(operationsSummary(OperationSettings()).isDefault)
        val s = operationsSummary(OperationSettings(shareWithoutLocationByDefault = true))
        assertEquals(listOf(R.string.settings_summary_no_location, R.string.settings_summary_keep_dates), s.labels())
        assertFalse(s.isDefault)
    }

    @Test fun `warnings show all or the hidden count`() {
        assertEquals(SettingsSummary(listOf(SummaryPart(R.string.settings_summary_all_shown)), true), warningsSummary(0))
        assertEquals(SettingsSummary(listOf(SummaryPart(R.string.settings_summary_warnings_hidden, 2)), false), warningsSummary(2))
    }
}
