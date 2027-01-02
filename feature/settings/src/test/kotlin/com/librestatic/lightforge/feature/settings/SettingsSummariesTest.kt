package com.librestatic.lightforge.feature.settings

import com.librestatic.lightforge.core.preferences.GestureSettings
import com.librestatic.lightforge.core.preferences.OperationSettings
import com.librestatic.lightforge.core.preferences.PlaybackSettings
import com.librestatic.lightforge.core.preferences.StartScreen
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
            listOf(R.string.settings_summary_loop, R.string.settings_summary_max_brightness, R.string.settings_summary_autoplay),
            s.labels(),
        )
        assertFalse(s.isDefault)
    }

    @Test fun `automatic picture in picture alone appears in the playback summary`() {
        val s = playbackSummary(PlaybackSettings(false, false, false, false, false, viewerHdrPhotos = false, autoPictureInPicture = true))
        assertEquals(listOf(R.string.settings_auto_pip), s.labels())
    }

    @Test fun `playback with nothing enabled says so`() {
        val s = playbackSummary(PlaybackSettings(false, false, false, false, false, viewerHdrPhotos = false, autoPictureInPicture = false))
        assertEquals(listOf(R.string.settings_summary_none), s.labels())
        assertFalse(s.isDefault)
    }

    @Test fun `HDR photos are listed when on and count as a change when off`() {
        val only = playbackSummary(PlaybackSettings(false, false, false, false, false, autoPictureInPicture = false))
        assertEquals(listOf(R.string.settings_summary_hdr_photos), only.labels())
        val off = playbackSummary(PlaybackSettings(viewerHdrPhotos = false))
        assertFalse(off.labels().contains(R.string.settings_summary_hdr_photos))
        assertFalse(off.isDefault)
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
        val s = thumbnailsSummary(ThumbnailSettings(false, false, false, false, false))
        assertEquals(listOf(R.string.settings_summary_columns_auto), s.labels())
    }

    @Test fun `operations default and changed`() {
        assertEquals(listOf(R.string.settings_summary_keep_dates), operationsSummary(OperationSettings()).labels())
        assertTrue(operationsSummary(OperationSettings()).isDefault)
        val s = operationsSummary(OperationSettings(shareWithoutLocationByDefault = true))
        assertEquals(listOf(R.string.settings_summary_no_location, R.string.settings_summary_keep_dates), s.labels())
        assertFalse(s.isDefault)
    }

    @Test fun `folder navigation keeps operations at default but changing the start screen does not`() {
        val visited = OperationSettings(lastFolder = "external_primary|Example/")
        assertEquals(operationsSummary(OperationSettings()), operationsSummary(visited))
        assertFalse(operationsSummary(visited.copy(startScreen = StartScreen.Folders)).isDefault)
    }

    @Test fun `video gesture summaries use the same instructions as the settings page`() {
        val gestures = GestureSettings(
            swipeDownToClose = false, doubleTapZoom = false, pinchZoom = false,
            swipeUpForDetails = false, photoBrightness = false, videoBrightness = false,
            videoVolume = false, rotatePhotos = false,
        )
        assertEquals(
            listOf(R.string.settings_video_hold_live_speed, R.string.settings_video_two_finger_play_pause),
            gesturesSummary(gestures).labels(),
        )
    }

    @Test fun `warnings show all or the hidden count`() {
        assertEquals(SettingsSummary(listOf(SummaryPart(R.string.settings_summary_all_shown)), true), warningsSummary(0))
        assertEquals(SettingsSummary(listOf(SummaryPart(R.string.settings_summary_warning_hidden, 1)), false), warningsSummary(1))
        assertEquals(SettingsSummary(listOf(SummaryPart(R.string.settings_summary_warnings_hidden, 2)), false), warningsSummary(2))
    }
}
