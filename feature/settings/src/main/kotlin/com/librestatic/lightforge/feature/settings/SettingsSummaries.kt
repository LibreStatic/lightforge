package com.librestatic.lightforge.feature.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.preferences.AutoGridColumns
import com.librestatic.lightforge.core.preferences.GridScreen
import com.librestatic.lightforge.core.preferences.columnsOn
import com.librestatic.lightforge.core.preferences.GallerySettings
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
            SummaryFlag(R.string.settings_summary_background_audio, playback.backgroundAudio, d.backgroundAudio),
            SummaryFlag(R.string.settings_summary_remembers_position, playback.rememberVideoPosition, d.rememberVideoPosition),
        ),
        // Maximum brightness and HDR photos are shown and summarised on the Viewer page.
        playback.copy(maximumBrightness = d.maximumBrightness, viewerHdrPhotos = d.viewerHdrPhotos) == d,
        max = 3,
    )
}

fun gesturesSummary(gestures: GestureSettings, playback: PlaybackSettings = PlaybackSettings()): SettingsSummary {
    val d = GestureSettings()
    val dp = PlaybackSettings()
    return flagSummary(
        listOf(
            SummaryFlag(R.string.settings_summary_max_brightness, playback.maximumBrightness, dp.maximumBrightness),
            SummaryFlag(R.string.settings_summary_swipe_close, gestures.swipeDownToClose, d.swipeDownToClose),
            SummaryFlag(R.string.settings_summary_double_tap_zoom, gestures.doubleTapZoom, d.doubleTapZoom),
            SummaryFlag(R.string.settings_summary_tap_sides, gestures.tapSidesToChange, d.tapSidesToChange),
            SummaryFlag(R.string.settings_summary_pinch_zoom, gestures.pinchZoom, d.pinchZoom),
            SummaryFlag(R.string.settings_summary_swipe_details, gestures.swipeUpForDetails, d.swipeUpForDetails),
            SummaryFlag(R.string.settings_summary_brightness, gestures.photoBrightness || gestures.videoBrightness, d.photoBrightness || d.videoBrightness),
            SummaryFlag(R.string.settings_summary_volume, gestures.videoVolume, d.videoVolume),
            SummaryFlag(R.string.settings_summary_rotate, gestures.rotatePhotos, d.rotatePhotos),
            SummaryFlag(R.string.settings_summary_panoramas_fill, gestures.panoramasFillScreen, d.panoramasFillScreen),
            SummaryFlag(R.string.settings_summary_hold_speed, gestures.videoHoldLiveSpeed, d.videoHoldLiveSpeed),
            SummaryFlag(R.string.settings_summary_two_finger, gestures.videoTwoFingerPlayPause, d.videoTwoFingerPlayPause),
        ),
        gestures == d && playback.maximumBrightness == dp.maximumBrightness && playback.viewerHdrPhotos == dp.viewerHdrPhotos,
        max = 2,
    )
}

/** The column count of [screen] always leads; [max] flags follow. */
fun thumbnailsSummary(stored: ThumbnailSettings, screen: GridScreen? = null): SettingsSummary {
    val d = ThumbnailSettings()
    // Having been shown on a screen is not a changed setting.
    val thumbnails = stored.copy(gridColumns = stored.columnsOn(screen), gridScreens = emptyList())
    val columns = if (thumbnails.gridColumns == AutoGridColumns) {
        SummaryPart(R.string.settings_summary_columns_auto)
    } else {
        SummaryPart(R.string.settings_summary_columns, thumbnails.gridColumns)
    }
    val flags = flagSummary(
        listOf(
            SummaryFlag(R.string.settings_summary_featured, thumbnails.featurePhotos, d.featurePhotos),
            SummaryFlag(R.string.settings_summary_whole_photos, !thumbnails.cropToFill, !d.cropToFill),
            SummaryFlag(R.string.settings_summary_animated, thumbnails.animateMedia, d.animateMedia),
            SummaryFlag(R.string.settings_summary_duration, thumbnails.showVideoDuration, d.showVideoDuration),
            SummaryFlag(R.string.settings_summary_file_type, thumbnails.showFileType, d.showFileType),
            SummaryFlag(R.string.settings_summary_favorites, thumbnails.markFavorites, d.markFavorites),
            SummaryFlag(R.string.settings_summary_tile_details, thumbnails.showTileDetails, d.showTileDetails),
        ),
        thumbnails == d,
        max = 2,
    )
    val parts = listOf(columns) + flags.parts.filterNot { it.label == R.string.settings_summary_none }
    return SettingsSummary(parts, flags.isDefault)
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
        operations.copy(dismissedWarnings = d.dismissedWarnings) == d,
        max = 3,
    )
}

fun warningsSummary(hidden: Int): SettingsSummary =
    if (hidden == 0) SettingsSummary(listOf(SummaryPart(R.string.settings_summary_all_shown)), true)
    else SettingsSummary(listOf(SummaryPart(R.string.settings_summary_warnings_hidden, hidden)), false)

/** Resolves the parts, joined by " · ", with " (default)" appended when the page is untouched. */
@Composable
fun SettingsSummary.text(): String {
    val joined = parts.map { part -> part.arg?.let { stringResource(part.label, it) } ?: stringResource(part.label) }.joinToString(" · ")
    return if (isDefault) stringResource(R.string.settings_summary_with_default, joined) else joined
}
