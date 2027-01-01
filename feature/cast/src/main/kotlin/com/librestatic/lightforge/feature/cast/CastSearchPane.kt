package com.librestatic.lightforge.feature.cast

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.TvOff
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal const val CAST_MORPH_MS = 420

/** One timing for everything that moves in the sheet, so size, text and button travel together. */
internal fun <T> castMorph(): FiniteAnimationSpec<T> = tween(CAST_MORPH_MS, easing = FastOutSlowInEasing)

/** What the sheet says before anything is cast. Every stage shares one layout, so a change morphs instead of jumping. */
private enum class CastStage(
    val icon: ImageVector,
    @StringRes val title: Int,
    @StringRes val hint: Int,
    @StringRes val action: Int?,
    val actionTag: String?,
) {
    Searching(Icons.Outlined.Tv, R.string.cast_searching, R.string.cast_searching_hint, null, null),
    NoneFound(Icons.Outlined.TvOff, R.string.cast_none_found, R.string.cast_none_found_hint, R.string.cast_retry, "cast-retry"),
    WifiOff(Icons.Outlined.WifiOff, R.string.cast_wifi_off, R.string.cast_wifi_off_hint, R.string.cast_open_wifi_settings, "cast-wifi-settings"),
    Permission(
        Icons.Outlined.WifiFind,
        R.string.cast_permission_needed,
        R.string.cast_permission_hint,
        R.string.cast_grant_permission,
        "cast-grant-permission",
    ),
}

/** The search half of the sheet: slideshow switch, search status and the devices found so far. */
@Composable
internal fun CastSearchPane(
    state: CastUiState,
    onSelectDevice: (RendererDevice) -> Unit,
    onRetry: () -> Unit,
    onGrantPermission: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    slideshow: @Composable (() -> Unit)?,
) {
    val devices = (state as? CastUiState.Searching)?.devices.orEmpty()
    val stage = when {
        state is CastUiState.WifiOff -> CastStage.WifiOff
        state is CastUiState.PermissionNeeded -> CastStage.Permission
        state is CastUiState.Searching && state.timedOut -> CastStage.NoneFound
        else -> CastStage.Searching
    }
    // Leaving devices stay drawn while the list folds away.
    var lastDevices by remember { mutableStateOf(devices) }
    if (devices.isNotEmpty() && devices != lastDevices) lastDevices = devices

    Column(Modifier.fillMaxWidth()) {
        Morphing(visible = slideshow != null && (stage == CastStage.Searching || stage == CastStage.NoneFound)) {
            Box(Modifier.padding(bottom = 16.dp)) { slideshow?.invoke() }
        }
        Morphing(visible = devices.isEmpty()) {
            StatusBlock(stage) {
                when (stage) {
                    CastStage.Searching -> Unit
                    CastStage.NoneFound -> onRetry()
                    CastStage.WifiOff -> onOpenWifiSettings()
                    CastStage.Permission -> onGrantPermission()
                }
            }
        }
        Morphing(visible = devices.isNotEmpty()) { DeviceRows(lastDevices, onSelectDevice) }
    }
}

@Composable
private fun Morphing(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = fadeIn(castMorph()) + expandVertically(castMorph(), expandFrom = Alignment.Top),
        exit = fadeOut(tween(CAST_MORPH_MS / 2)) + shrinkVertically(castMorph(), shrinkTowards = Alignment.Top),
    ) { content() }
}

@Composable
private fun StatusBlock(stage: CastStage, onAction: () -> Unit) {
    // The button that is fading out keeps its text.
    var lastAction by remember { mutableStateOf(stage) }
    if (stage.action != null && stage != lastAction) lastAction = stage

    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        StatusIcon(stage)
        AnimatedContent(
            stage,
            modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            transitionSpec = {
                (fadeIn(tween(CAST_MORPH_MS / 2, delayMillis = CAST_MORPH_MS / 3)) togetherWith fadeOut(tween(CAST_MORPH_MS / 3)))
                    .using(SizeTransform(clip = false) { _, _ -> castMorph() })
            },
            contentAlignment = Alignment.TopCenter,
            label = "cast-status-text",
        ) { shown ->
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(shown.title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(
                    stringResource(shown.hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Morphing(visible = stage.action != null) {
            lastAction.action?.let { label ->
                OutlinedButton(
                    onClick = onAction,
                    modifier = Modifier.padding(top = 12.dp).testTag(lastAction.actionTag.orEmpty()),
                ) { Text(stringResource(label)) }
            }
        }
    }
}

/** The stage's icon in a disc that sends out rings while the search runs; the rings die down when it ends. */
@Composable
private fun StatusIcon(stage: CastStage) {
    val searching = stage == CastStage.Searching
    val strength by animateFloatAsState(if (searching) 1f else 0f, castMorph(), label = "cast-rings")
    val ringColor = MaterialTheme.colorScheme.primary
    val rings = if (strength > 0f) {
        val transition = rememberInfiniteTransition(label = "cast-rings")
        List(RINGS) { index ->
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(RING_MS, easing = LinearEasing),
                    RepeatMode.Restart,
                    StartOffset(index * RING_MS / RINGS),
                ),
                label = "cast-ring-$index",
            )
        }
    } else {
        emptyList()
    }
    Box(
        Modifier
            .size(96.dp)
            .testTag(if (searching) "cast-searching" else "cast-status")
            .drawBehind {
                val from = DISC.toPx() / 2
                val to = size.minDimension / 2
                rings.forEach { ring ->
                    val progress = ring.value
                    drawCircle(ringColor, from + (to - from) * progress, alpha = (1f - progress) * RING_ALPHA * strength)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(DISC).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(stage.icon, animationSpec = castMorph(), label = "cast-status-icon") { icon ->
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

@Composable
private fun DeviceRows(devices: List<RendererDevice>, onSelectDevice: (RendererDevice) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.cast_devices_found),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            // More devices may still answer.
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        Column {
            devices.forEach { device ->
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
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onSelectDevice(device) }.testTag("cast-device-${device.udn}"),
                )
            }
        }
    }
}

private val DISC = 56.dp
private const val RINGS = 2
private const val RING_MS = 2_400
private const val RING_ALPHA = 0.35f
