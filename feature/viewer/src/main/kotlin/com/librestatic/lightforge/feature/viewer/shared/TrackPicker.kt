package com.librestatic.lightforge.feature.viewer.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveIconButton
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.feature.viewer.R
import com.librestatic.lightforge.feature.viewer.TrackLabels
import com.librestatic.lightforge.feature.viewer.TrackOption
import com.librestatic.lightforge.feature.viewer.VideoTracks
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.VideoViewerState
import java.util.Locale

const val TRACK_PICKER_BUTTON_TEST_TAG = "track_picker_button"
const val TRACK_PICKER_SHEET_TEST_TAG = "track_picker_sheet"
const val TRACK_PICKER_SUBTITLES_OFF_TEST_TAG = "track_picker_subtitles_off"
const val TRACK_PICKER_ADD_SUBTITLE_TEST_TAG = "track_picker_add_subtitle"

/** Player-bar button that opens the track sheet; sits on the dark viewer scrim. */
@Composable
fun TrackPickerButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.viewer_tracks)
    GalleryExpressiveIconButton(onClick = onClick, modifier = modifier.testTag(TRACK_PICKER_BUTTON_TEST_TAG)) {
        Icon(GalleryIcons.Subtitles, contentDescription = label, tint = GalleryOverlayTokens.Content)
    }
}

/**
 * Audio and subtitle choices of the playing video in a modal bottom sheet. Choosing a track keeps the
 * sheet open, so audio and subtitles can both be set in one visit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackPickerSheet(
    tracks: VideoTracks,
    onSelectAudio: (TrackOption) -> Unit,
    onSelectSubtitle: (TrackOption?) -> Unit,
    onAddSubtitleFile: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(TRACK_PICKER_SHEET_TEST_TAG),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            if (tracks.audio.size > 1) {
                SectionTitle(stringResource(R.string.viewer_tracks_audio))
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    tracks.audio.forEachIndexed { index, option ->
                        TrackRow(
                            title = TrackLabels.title(option, locale) ?: stringResource(R.string.viewer_track_numbered, index + 1),
                            detail = TrackLabels.detail(option),
                            selected = option.selected,
                            onClick = { onSelectAudio(option) },
                            tag = "track_audio_${option.id}",
                        )
                    }
                }
            }
            SectionTitle(stringResource(R.string.viewer_tracks_subtitles))
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TrackRow(
                    title = stringResource(R.string.viewer_tracks_subtitles_off),
                    detail = null,
                    selected = tracks.selectedText == null,
                    onClick = { onSelectSubtitle(null) },
                    tag = TRACK_PICKER_SUBTITLES_OFF_TEST_TAG,
                )
                tracks.text.forEachIndexed { index, option ->
                    TrackRow(
                        title = TrackLabels.title(option, locale) ?: stringResource(R.string.viewer_track_numbered, index + 1),
                        detail = if (option.forced) stringResource(R.string.viewer_track_forced) else null,
                        selected = option.selected,
                        onClick = { onSelectSubtitle(option) },
                        tag = "track_text_${option.id}",
                    )
                }
            }
            if (onAddSubtitleFile != null) {
                Row(
                    Modifier.fillMaxWidth()
                        .padding(top = 4.dp)
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .selectable(
                            selected = false,
                            onClick = { onAddSubtitleFile(); onDismiss() },
                            role = Role.Button,
                        )
                        .padding(horizontal = 12.dp)
                        .testTag(TRACK_PICKER_ADD_SUBTITLE_TEST_TAG),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(GalleryIcons.Plus, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        stringResource(R.string.viewer_tracks_add_file),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 16.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
private fun TrackRow(title: String, detail: String?, selected: Boolean, onClick: () -> Unit, tag: String) {
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val content = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val secondary = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = content,
                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = Modifier.padding(end = 12.dp, start = 4.dp),
        )
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = content)
        }
        if (detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.labelLarge,
                color = secondary,
                modifier = Modifier.padding(start = 12.dp, end = 8.dp),
            )
        }
    }
}

/**
 * Button plus sheet for a video controller. Shown once the video is ready and there is a choice to make,
 * or whenever [onAddSubtitleFile] is available, since a subtitle file can be added to any video.
 */
@Composable
internal fun VideoTrackPickerControl(
    controller: VideoViewerController,
    state: VideoViewerState?,
    onInteraction: () -> Unit,
    onAddSubtitleFile: (() -> Unit)?,
) {
    val ready = state as? VideoViewerState.Ready ?: return
    if (!ready.tracks.hasChoice && onAddSubtitleFile == null) return
    var open by remember { mutableStateOf(false) }
    TrackPickerButton(onClick = { onInteraction(); open = true })
    if (open) {
        VideoTrackPickerSheet(controller, ready, onAddSubtitleFile, onDismiss = { open = false; onInteraction() })
    }
}

/** The track sheet working on [controller]. */
@Composable
internal fun VideoTrackPickerSheet(
    controller: VideoViewerController,
    ready: VideoViewerState.Ready,
    onAddSubtitleFile: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    TrackPickerSheet(
        tracks = ready.tracks,
        onSelectAudio = controller::selectAudio,
        onSelectSubtitle = controller::selectSubtitle,
        onAddSubtitleFile = onAddSubtitleFile,
        onDismiss = onDismiss,
    )
}
