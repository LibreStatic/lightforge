package com.librestatic.lightforge.feature.cast

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** The slideshow switch of the sheet; null where the current queue has no photos to show. */
class CastSlideshowOption(
    val enabled: Boolean,
    val intervalSeconds: Int,
    val onEnabledChange: (Boolean) -> Unit,
    val onIntervalChange: (Int) -> Unit,
) {
    companion object {
        val Intervals = listOf(3, 5, 10, 30)
    }
}

@StringRes
internal fun castErrorMessageRes(reason: CastErrorReason): Int = when (reason) {
    CastErrorReason.UnsupportedFormat -> R.string.cast_error_unsupported
    CastErrorReason.Unreachable -> R.string.cast_error_unreachable
    CastErrorReason.TranscodeFailed -> R.string.cast_error_transcode
    CastErrorReason.RendererFault -> R.string.cast_error_renderer
    CastErrorReason.ProtocolError -> R.string.cast_error_protocol
    CastErrorReason.Unknown -> R.string.cast_error_unknown
}

/** Modal sheet that finds devices and, once casting, holds the controls. Closing it never stops a cast. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(
    state: CastUiState,
    onDismiss: () -> Unit,
    onSelectDevice: (RendererDevice) -> Unit,
    onRetry: () -> Unit,
    onGrantPermission: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    controls: CastControls,
    slideshow: CastSlideshowOption?,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        CastDialogVolumeKeys()
        CastSheetContent(state, onSelectDevice, onRetry, onGrantPermission, onOpenWifiSettings, controls, slideshow)
    }
}

@Composable
fun CastSheetContent(
    state: CastUiState,
    onSelectDevice: (RendererDevice) -> Unit,
    onRetry: () -> Unit,
    onGrantPermission: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    controls: CastControls,
    slideshow: CastSlideshowOption?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.cast_title), style = MaterialTheme.typography.titleLarge)
        // Searching, casting and failing share the sheet: it grows or shrinks to the next one while they cross-fade.
        AnimatedContent(
            state,
            transitionSpec = {
                (fadeIn(tween(CAST_MORPH_MS / 2, delayMillis = CAST_MORPH_MS / 3)) togetherWith fadeOut(tween(CAST_MORPH_MS / 3)))
                    .using(SizeTransform(clip = false) { _, _ -> castMorph() })
            },
            contentKey = { shown ->
                when (shown) {
                    is CastUiState.Casting -> "casting"
                    is CastUiState.Error -> "error"
                    else -> "search"
                }
            },
            label = "cast-sheet",
        ) { shown ->
            when (shown) {
                is CastUiState.Casting -> CastControlBar(shown, controls)
                is CastUiState.Error -> ErrorBlock(shown, onRetry)
                else -> CastSearchPane(
                    shown,
                    onSelectDevice,
                    onRetry,
                    onGrantPermission,
                    onOpenWifiSettings,
                    slideshow?.let { option -> { SlideshowRow(option) } },
                )
            }
        }
    }
}

@Composable
private fun SlideshowRow(option: CastSlideshowOption) {
    Column(Modifier.animateContentSize(castMorph()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.cast_slideshow), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.cast_slideshow_photos_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(option.enabled, option.onEnabledChange, modifier = Modifier.testTag("cast-slideshow-switch"))
        }
        if (option.enabled) {
            Text(
                stringResource(R.string.cast_slideshow_interval),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CastSlideshowOption.Intervals.forEach { seconds ->
                    FilterChip(
                        selected = seconds == option.intervalSeconds,
                        onClick = { option.onIntervalChange(seconds) },
                        label = { Text(stringResource(R.string.cast_slideshow_seconds, seconds)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBlock(state: CastUiState.Error, onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth().testTag("cast-error"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null)
                Text(stringResource(R.string.cast_error_title), style = MaterialTheme.typography.titleMedium)
            }
            Text(stringResource(castErrorMessageRes(state.reason)), style = MaterialTheme.typography.bodyMedium)
            // The technical detail from the device goes to the log, never on screen.
            LaunchedEffect(state.message) {
                if (state.message.isNotBlank()) Log.w("CastSheet", "Cast failed (${state.reason}): ${state.message}")
            }
            Button(onClick = onRetry, modifier = Modifier.testTag("cast-retry")) { Text(stringResource(R.string.cast_retry)) }
        }
    }
}
