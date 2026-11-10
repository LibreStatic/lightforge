package com.librestatic.lightforge.feature.cast

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
        when (state) {
            CastUiState.Idle -> Searching(CastUiState.Searching(), onSelectDevice, onRetry, slideshow)
            is CastUiState.Searching -> Searching(state, onSelectDevice, onRetry, slideshow)
            CastUiState.WifiOff -> Notice(
                Icons.Outlined.WifiOff,
                R.string.cast_wifi_off,
                R.string.cast_wifi_off_hint,
                R.string.cast_open_wifi_settings,
                onOpenWifiSettings,
                "cast-wifi-settings",
            )
            CastUiState.PermissionNeeded -> Notice(
                Icons.Outlined.WifiFind,
                R.string.cast_permission_needed,
                R.string.cast_permission_hint,
                R.string.cast_grant_permission,
                onGrantPermission,
                "cast-grant-permission",
            )
            is CastUiState.Casting -> CastControlBar(state, controls)
            is CastUiState.Error -> ErrorBlock(state, onRetry)
        }
    }
}

@Composable
private fun Searching(
    state: CastUiState.Searching,
    onSelectDevice: (RendererDevice) -> Unit,
    onRetry: () -> Unit,
    slideshow: CastSlideshowOption?,
) {
    slideshow?.let { SlideshowRow(it) }
    if (state.timedOut) {
        Notice(
            Icons.Outlined.Tv,
            R.string.cast_none_found,
            R.string.cast_none_found_hint,
            R.string.cast_retry,
            onRetry,
            "cast-retry",
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LinearProgressIndicator(Modifier.fillMaxWidth().testTag("cast-searching"))
        Text(
            stringResource(R.string.cast_searching),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.devices.isEmpty()) {
            Text(
                stringResource(R.string.cast_searching_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (state.devices.isNotEmpty()) {
        Text(
            stringResource(R.string.cast_devices_found),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Column {
            state.devices.forEach { device ->
                ListItem(
                    headlineContent = { Text(device.friendlyName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            listOfNotNull(device.manufacturer, device.modelName).joinToString(" ")
                                .ifBlank { stringResource(R.string.cast_device_unknown_model) },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingContent = { Icon(Icons.Outlined.Tv, contentDescription = null) },
                    colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.clickable { onSelectDevice(device) }.testTag("cast-device-${device.udn}"),
                )
            }
        }
    }
}

@Composable
private fun SlideshowRow(option: CastSlideshowOption) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
private fun Notice(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    @StringRes title: Int,
    @StringRes hint: Int,
    @StringRes action: Int,
    onAction: () -> Unit,
    tag: String,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(bottom = 4.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            stringResource(hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        OutlinedButton(onClick = onAction, modifier = Modifier.testTag(tag)) { Text(stringResource(action)) }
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
            if (state.message.isNotBlank()) {
                Text(
                    stringResource(R.string.cast_error_details, state.message),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(onClick = onRetry, modifier = Modifier.testTag("cast-retry")) { Text(stringResource(R.string.cast_retry)) }
        }
    }
}
