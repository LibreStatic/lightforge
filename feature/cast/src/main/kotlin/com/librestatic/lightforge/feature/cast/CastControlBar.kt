package com.librestatic.lightforge.feature.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider

/** What the control bar can ask for; the controller implements it, previews use no-ops. */
class CastControls(
    val onTogglePlay: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onVolume: (Int) -> Unit,
    val onPrevious: () -> Unit,
    val onNext: () -> Unit,
    val onStop: () -> Unit,
) {
    companion object {
        val None = CastControls({}, {}, {}, {}, {}, {})
    }
}

/** "1:05" or "1:02:03" for a position in milliseconds. */
fun formatCastTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Device name, play/pause, seek, volume, previous/next and stop for the running cast. */
@Composable
fun CastControlBar(state: CastUiState.Casting, controls: CastControls, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Cast, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.cast_casting_to, state.deviceName),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        state.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = controls.onStop, modifier = Modifier.testTag("cast-stop")) {
                    Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.cast_stop))
                }
            }
            if (state.preparing) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.cast_preparing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (state.kind != CastKind.Image) SeekRow(state, controls.onSeek)
                if (state.count > 1 && state.kind == CastKind.Image) {
                    Text(
                        stringResource(R.string.cast_queue_position, state.index + 1, state.count),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
            TransportRow(state, controls)
            state.volume?.let { VolumeRow(it, controls.onVolume) }
        }
    }
}

@Composable
private fun SeekRow(state: CastUiState.Casting, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(0)
    val shown = dragging ?: state.positionMs.coerceIn(0, duration.coerceAtLeast(1)).toFloat()
    val positionLabel = stringResource(R.string.cast_position)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(formatCastTime(shown.toLong()), style = MaterialTheme.typography.labelMedium, modifier = Modifier.widthIn(min = 40.dp))
        Slider(
            value = shown,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onSeek(it.toLong()) }
                dragging = null
            },
            valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
            enabled = duration > 0,
            modifier = Modifier.weight(1f).testTag("cast-seek").semantics { contentDescription = positionLabel },
        )
        Text(formatCastTime(duration), style = MaterialTheme.typography.labelMedium, modifier = Modifier.widthIn(min = 40.dp))
    }
}

@Composable
private fun TransportRow(state: CastUiState.Casting, controls: CastControls) {
    // Transport buttons keep their order in right-to-left layouts, as playback controls do elsewhere.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val canQueue = state.count > 1
            IconButton(onClick = controls.onPrevious, enabled = state.hasPrevious, modifier = Modifier.testTag("cast-previous")) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.cast_previous))
            }
            // A single photo has nothing to play or pause; a slideshow toggles its timer.
            val showPlay = state.kind != CastKind.Image || state.slideshow
            if (showPlay) {
                FilledIconButton(
                    onClick = controls.onTogglePlay,
                    enabled = !state.preparing,
                    modifier = Modifier.padding(horizontal = 12.dp).size(56.dp).testTag("cast-play-pause"),
                ) {
                    Icon(
                        if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(if (state.playing) R.string.cast_pause else R.string.cast_play),
                    )
                }
            }
            IconButton(onClick = controls.onNext, enabled = state.hasNext && canQueue, modifier = Modifier.testTag("cast-next")) {
                Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.cast_next))
            }
        }
    }
}

@Composable
private fun VolumeRow(volume: Int, onVolume: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val label = stringResource(R.string.cast_volume)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.VolumeUp, contentDescription = null)
        Slider(
            value = dragging ?: volume.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onVolume(it.toInt()) }
                dragging = null
            },
            valueRange = 0f..100f,
            modifier = Modifier.weight(1f).testTag("cast-volume").semantics { contentDescription = label },
        )
    }
}
