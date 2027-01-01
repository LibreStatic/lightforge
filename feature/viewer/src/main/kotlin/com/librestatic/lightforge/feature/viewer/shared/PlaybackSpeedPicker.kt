package com.librestatic.lightforge.feature.viewer.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.core.preferences.PlaybackSettings
import com.librestatic.lightforge.feature.viewer.AbLoop
import com.librestatic.lightforge.feature.viewer.R
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.VideoViewerState
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Pure formatting and selection rules for the viewer's playback speed picker. */
internal object PlaybackSpeedOptions {
    val Speeds: List<Float> get() = PlaybackSettings.PlaybackSpeeds
    const val Normal = 1f

    /** "1×", "1.5×", "0.25×": at most two decimals, no trailing zeros, the locale's decimal separator. */
    fun label(speed: Float, locale: Locale = Locale.getDefault()): String {
        val format = DecimalFormat("0.##", DecimalFormatSymbols.getInstance(locale))
        return format.format(speed.toDouble()) + "×"
    }

    /** The offered speed closest to [speed], so a value outside the list still highlights a row. */
    fun nearest(speed: Float): Float = Speeds.minBy { kotlin.math.abs(it - speed) }
}

const val PLAYBACK_SPEED_CHIP_TEST_TAG = "playback_speed_chip"
const val PLAYBACK_SPEED_SHEET_TEST_TAG = "playback_speed_sheet"
const val PLAYBACK_SPEED_PIP_TEST_TAG = "playback_speed_pip"

/** Compact "1×" button for the video chrome; sits on the dark viewer scrim. */
@Composable
fun PlaybackSpeedChip(speed: Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = PlaybackSpeedOptions.label(speed, currentLocale())
    val description = stringResource(R.string.viewer_playback_speed_description, label)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .defaultMinSize(minWidth = 48.dp)
            .testTag(PLAYBACK_SPEED_CHIP_TEST_TAG)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .background(GalleryOverlayTokens.Content.copy(alpha = 0.16f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = GalleryOverlayTokens.Content,
            )
        }
    }
}

/** Radio-style list of the offered speeds in a modal bottom sheet. Selecting one also dismisses it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackSpeedSheet(
    current: Float,
    onSelect: (Float) -> Unit,
    onDismiss: () -> Unit,
    onEnterPip: (() -> Unit)? = null,
    abLoop: AbLoop = AbLoop.None,
    abLoopActions: AbLoopActions? = null,
) {
    val selected = remember(current) { PlaybackSpeedOptions.nearest(current) }
    val locale = currentLocale()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(PLAYBACK_SPEED_SHEET_TEST_TAG),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                stringResource(R.string.viewer_playback_speed),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
            )
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PlaybackSpeedOptions.Speeds.forEach { speed ->
                    val isSelected = speed == selected
                    val label =
                        if (speed == PlaybackSpeedOptions.Normal) {
                            stringResource(R.string.viewer_playback_speed_normal)
                        } else {
                            PlaybackSpeedOptions.label(speed, locale)
                        }
                    val container =
                        if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                        else androidx.compose.ui.graphics.Color.Transparent
                    val content =
                        if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurface
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(container)
                            .selectable(
                                selected = isSelected,
                                onClick = {
                                    onSelect(speed)
                                    onDismiss()
                                },
                                role = Role.RadioButton,
                            )
                            .padding(horizontal = 8.dp)
                            .testTag("playback_speed_$speed"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = content,
                                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            modifier = Modifier.padding(end = 12.dp, start = 4.dp),
                        )
                        Text(label, style = MaterialTheme.typography.bodyLarge, color = content)
                    }
                }
            }
            abLoopActions?.let { actions ->
                AbLoopSection(abLoop, actions, Modifier.padding(top = 12.dp))
            }
            onEnterPip?.let { enterPip ->
                Row(
                    Modifier.fillMaxWidth()
                        .padding(top = 8.dp)
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(role = Role.Button) {
                            onDismiss()
                            enterPip()
                        }
                        .padding(horizontal = 12.dp)
                        .testTag(PLAYBACK_SPEED_PIP_TEST_TAG),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        GalleryIcons.PictureInPicture,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                    Text(
                        stringResource(R.string.viewer_enter_pip),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

/** Chip plus its sheet for a video controller; shows nothing until the video is ready. */
@Composable
internal fun VideoPlaybackSpeedControl(
    controller: VideoViewerController,
    state: VideoViewerState?,
    onInteraction: () -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onEnterPip: (() -> Unit)? = null,
) {
    val ready = state as? VideoViewerState.Ready ?: return
    var open by remember { mutableStateOf(false) }
    PlaybackSpeedChip(speed = ready.playbackSpeed, onClick = { onInteraction(); open = true })
    if (ready.abLoop.isActive) AbLoopChip(onClick = { onInteraction(); open = true })
    if (open) {
        VideoPlaybackSpeedSheet(controller, ready, onPlaybackSpeedChange, onDismiss = { open = false; onInteraction() }, onEnterPip = onEnterPip)
    }
}

/** The speed sheet working on [controller]. */
@Composable
internal fun VideoPlaybackSpeedSheet(
    controller: VideoViewerController,
    ready: VideoViewerState.Ready,
    onPlaybackSpeedChange: (Float) -> Unit,
    onDismiss: () -> Unit,
    onEnterPip: (() -> Unit)? = null,
) {
    PlaybackSpeedSheet(
        current = ready.playbackSpeed,
        onSelect = { speed ->
            controller.setChosenSpeed(speed)
            onPlaybackSpeedChange(speed)
        },
        onDismiss = onDismiss,
        onEnterPip = onEnterPip,
        abLoop = ready.abLoop,
        abLoopActions = remember(controller) {
            AbLoopActions(
                onSetA = controller::setLoopA,
                onSetB = controller::setLoopB,
                onNudgeA = controller::nudgeLoopA,
                onNudgeB = controller::nudgeLoopB,
                onClear = controller::clearAbLoop,
            )
        },
    )
}

@Composable
private fun currentLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
