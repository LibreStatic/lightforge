package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.feature.viewer.shared.AbLoopChip
import com.librestatic.lightforge.feature.viewer.shared.PlaybackSpeedChip
import com.librestatic.lightforge.feature.viewer.shared.PlaybackSpeedOptions

/** The row over the frame strip: save the frame, play or pause with the time, and sound. */
@Composable
internal fun FilmstripControls(
    positionMillis: Long,
    durationMillis: Long,
    isPlaying: Boolean,
    isMuted: Boolean,
    playbackSpeed: Float,
    loopActive: Boolean,
    onPlayPause: () -> Unit,
    onMuteToggle: () -> Unit,
    onOpenSpeed: () -> Unit,
    modifier: Modifier = Modifier,
    /** Null when the frame cannot be saved at all. */
    onSaveFrame: (() -> Unit)? = null,
    /** False while the frames move: the picture on screen is not settled yet. */
    saveFrameEnabled: Boolean = true,
    /** Up to where a video of a server is loaded; null when all of it is here. */
    loadedMillis: Long? = null,
    /** False until the video can play. */
    enabled: Boolean = true,
    /** How far a tap on the times skips, back on the first and forward on the second; null when they belong to the play button. */
    skipSeconds: Int? = null,
    onSkip: (Int) -> Unit = {},
) {
    Box(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        onSaveFrame?.let { save ->
            RoundControl(
                icon = GalleryIcons.Camera,
                label = stringResource(R.string.viewer_save_frame),
                onClick = save,
                enabled = enabled && saveFrameEnabled,
                modifier = Modifier.align(Alignment.CenterStart).testTag("viewer-save-frame-button"),
            )
        }
        Surface(
            color = GalleryOverlayTokens.ControlSurface,
            contentColor = GalleryOverlayTokens.Content,
            shape = CircleShape,
            modifier = Modifier.align(Alignment.Center),
        ) {
            val hasChips = playbackSpeed != PlaybackSpeedOptions.Normal || loopActive
            Row(
                Modifier.loadedLine(positionMillis, loadedMillis, durationMillis).padding(end = if (hasChips) 4.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val position = formatVideoTime(positionMillis.coerceIn(0L, durationMillis.coerceAtLeast(0L)))
                val timeStyle = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                val label = stringResource(if (isPlaying) R.string.viewer_pause else R.string.viewer_play)
                ViewerTooltip(label, ViewerShortcutKeys.PlayPause, above = true) {
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = enabled, role = Role.Button, onClick = onPlayPause)
                            .semantics(mergeDescendants = true) { contentDescription = label }
                            .padding(start = 14.dp, end = if (skipSeconds != null) 8.dp else if (hasChips) 10.dp else 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (isPlaying) GalleryIcons.Pause else GalleryIcons.Play,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                        )
                        if (skipSeconds == null) {
                            Text(
                                position + " / " + formatVideoTime(durationMillis),
                                style = timeStyle,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                    }
                }
                if (skipSeconds != null) {
                    VideoTimeLabel(position, timeStyle, back = true, skipSeconds, onSkip, enabled)
                    Text("/", style = timeStyle, modifier = Modifier.clearAndSetSemantics {})
                    VideoTimeLabel(formatVideoTime(durationMillis), timeStyle, back = false, skipSeconds, onSkip, enabled)
                }
                // Only what differs from normal playback takes room here; the rest is in the menu.
                if (playbackSpeed != PlaybackSpeedOptions.Normal) PlaybackSpeedChip(playbackSpeed, onClick = onOpenSpeed)
                if (loopActive) AbLoopChip(onClick = onOpenSpeed)
            }
        }
        RoundControl(
            icon = if (isMuted) GalleryIcons.VolumeOff else GalleryIcons.Volume,
            label = stringResource(if (isMuted) R.string.viewer_unmute else R.string.viewer_mute),
            onClick = onMuteToggle,
            enabled = enabled,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

/** This row has no bar to move along, so a thin line at its foot tells how much of a video of a server is played and loaded. */
private fun Modifier.loadedLine(positionMillis: Long, loadedMillis: Long?, durationMillis: Long): Modifier =
    if (loadedMillis == null || durationMillis <= 0) this
    else drawBehind {
        val inset = 20.dp.toPx()
        val width = size.width - inset * 2
        val y = size.height - 4.dp.toPx()
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun line(millis: Long, alpha: Float) {
            val part = (millis.toFloat() / durationMillis).coerceIn(0f, 1f) * width
            if (part <= 0f) return
            val from = if (rtl) size.width - inset else inset
            drawLine(
                GalleryOverlayTokens.Content.copy(alpha = alpha), Offset(from, y), Offset(if (rtl) from - part else from + part, y),
                2.dp.toPx(), StrokeCap.Round,
            )
        }
        line(durationMillis, 0.2f)
        line(loadedMillis, 0.5f)
        line(positionMillis, 1f)
    }

@Composable
private fun RoundControl(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean, modifier: Modifier) {
    // The tooltip does not pass its modifier to the outermost layout, so the place in the row is set here.
    Box(modifier) {
        ViewerTooltip(label, shortcut = null, above = true) {
            FilledIconButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = GalleryOverlayTokens.ControlSurface,
                    contentColor = GalleryOverlayTokens.Content,
                    disabledContainerColor = GalleryOverlayTokens.SoftVeil,
                    disabledContentColor = GalleryOverlayTokens.Content.copy(alpha = 0.45f),
                ),
            ) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
            }
        }
    }
}
