package com.librestatic.lightforge.feature.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.preferences.AutoGridColumns
import com.librestatic.lightforge.core.preferences.GestureSettings
import com.librestatic.lightforge.core.preferences.OperationSettings
import com.librestatic.lightforge.core.preferences.PlaybackSettings
import com.librestatic.lightforge.core.preferences.ThumbnailSettings

/** One short phrase of a category summary: a string resource with an optional integer argument. */
data class SummaryPart(@StringRes val label: Int, val arg: Int? = null)

/** What a settings category row shows: its [parts] joined for display, plus whether the page is untouched. */
data class SettingsSummary(val parts: List<SummaryPart>, val isDefault: Boolean)

private class SummaryFlag(@StringRes val label: Int, val value: Boolean, val default: Boolean)

/** Active flags first those changed from their default, at most [max]; "Nothing enabled" when none are on. */
private fun flagSummary(flags: List<SummaryFlag>, isDefault: Boolean, max: Int, leading: List<SummaryPart> = emptyList()): SettingsSummary {
    val active = flags.filter { it.value }.sortedBy { it.value == it.default }
    val parts = leading + active.take(max).map { SummaryPart(it.label) }
    return SettingsSummary(parts.ifEmpty { listOf(SummaryPart(R.string.settings_summary_none)) }, isDefault)
}

fun playbackSummary(playback: PlaybackSettings): SettingsSummary {
    val d = PlaybackSettings()
    return flagSummary(
        listOf(
            SummaryFlag(R.string.settings_summary_autoplay, playback.autoplayVideos, d.autoplayVideos),
            SummaryFlag(R.string.settings_summary_muted, playback.startVideosMuted, d.startVideosMuted),
            SummaryFlag(R.string.settings_summary_loop, playback.loopVideos, d.loopVideos),
            SummaryFlag(R.string.settings_summary_remembers_position, playback.rememberVideoPosition, d.rememberVideoPosition),
            SummaryFlag(R.string.settings_summary_max_brightness, playback.maximumBrightness, d.maximumBrightness),
            SummaryFlag(R.string.settings_auto_pip, playback.autoPictureInPicture, d.autoPictureInPicture),
            SummaryFlag(R.string.settings_summary_hdr_photos, playback.viewerHdrPhotos, d.viewerHdrPhotos),
        ),
        playback == d,
        max = 3,
    )
}

fun gesturesSummary(gestures: GestureSettings): SettingsSummary {
    val d = GestureSettings()
    return flagSummary(
        listOf(
            SummaryFlag(R.string.settings_summary_swipe_close, gestures.swipeDownToClose, d.swipeDownToClose),
            SummaryFlag(R.string.settings_summary_double_tap_zoom, gestures.doubleTapZoom, d.doubleTapZoom),
            SummaryFlag(R.string.settings_summary_pinch_zoom, gestures.pinchZoom, d.pinchZoom),
            SummaryFlag(R.string.settings_summary_swipe_details, gestures.swipeUpForDetails, d.swipeUpForDetails),
            SummaryFlag(R.string.settings_summary_brightness, gestures.photoBrightness || gestures.videoBrightness, d.photoBrightness || d.videoBrightness),
            SummaryFlag(R.string.settings_summary_volume, gestures.videoVolume, d.videoVolume),
            SummaryFlag(R.string.settings_summary_rotate, gestures.rotatePhotos, d.rotatePhotos),
            SummaryFlag(R.string.settings_video_hold_live_speed, gestures.videoHoldLiveSpeed, d.videoHoldLiveSpeed),
            SummaryFlag(R.string.settings_video_two_finger_play_pause, gestures.videoTwoFingerPlayPause, d.videoTwoFingerPlayPause),
        ),
        gestures == d,
        max = 2,
    )
}

/** The column count always leads; [max] flags follow. */
fun thumbnailsSummary(thumbnails: ThumbnailSettings): SettingsSummary {
    val d = ThumbnailSettings()
    val columns = if (thumbnails.gridColumns == AutoGridColumns) {
        SummaryPart(R.string.settings_summary_columns_auto)
    } else {
        SummaryPart(R.string.settings_summary_columns, thumbnails.gridColumns)
    }
    return flagSummary(
        listOf(
            SummaryFlag(R.string.settings_summary_cropped, thumbnails.cropToFill, d.cropToFill),
            SummaryFlag(R.string.settings_summary_animated, thumbnails.animateMedia, d.animateMedia),
            SummaryFlag(R.string.settings_summary_duration, thumbnails.showVideoDuration, d.showVideoDuration),
            SummaryFlag(R.string.settings_summary_file_type, thumbnails.showFileType, d.showFileType),
            SummaryFlag(R.string.settings_summary_favorites, thumbnails.markFavorites, d.markFavorites),
        ),
        thumbnails == d,
        max = 2,
        leading = listOf(columns),
    )
}

fun operationsSummary(operations: OperationSettings): SettingsSummary {
    val d = OperationSettings()
    return flagSummary(
        listOf(
            SummaryFlag(R.string.settings_summary_no_location, operations.shareWithoutLocationByDefault, d.shareWithoutLocationByDefault),
            SummaryFlag(R.string.settings_summary_keep_dates, operations.keepLastModifiedWhenPossible, d.keepLastModifiedWhenPossible),
            SummaryFlag(R.string.settings_summary_no_delete_prompt, operations.skipAppDeleteConfirmation, d.skipAppDeleteConfirmation),
        ),
        // The warnings list has its own page and summary.
        operations.startScreen == d.startScreen &&
            operations.shareWithoutLocationByDefault == d.shareWithoutLocationByDefault &&
            operations.keepLastModifiedWhenPossible == d.keepLastModifiedWhenPossible &&
            operations.skipAppDeleteConfirmation == d.skipAppDeleteConfirmation,
        max = 3,
    )
}

fun warningsSummary(hidden: Int): SettingsSummary =
    if (hidden == 0) SettingsSummary(listOf(SummaryPart(R.string.settings_summary_all_shown)), true)
    else {
        val label = if (hidden == 1) R.string.settings_summary_warning_hidden else R.string.settings_summary_warnings_hidden
        SettingsSummary(listOf(SummaryPart(label, hidden)), false)
    }

/** Resolves the parts, joined by " · ", with " (default)" appended when the page is untouched. */
@Composable
fun SettingsSummary.text(): String {
    val joined = parts.map { part -> part.arg?.let { stringResource(part.label, it) } ?: stringResource(part.label) }.joinToString(" · ")
    return if (isDefault) stringResource(R.string.settings_summary_with_default, joined) else joined
}
