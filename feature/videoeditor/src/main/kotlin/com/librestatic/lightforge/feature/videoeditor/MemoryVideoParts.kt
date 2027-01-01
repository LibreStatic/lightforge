package com.librestatic.lightforge.feature.videoeditor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.editing.video.MemoryVideoPhase
import com.librestatic.lightforge.core.editing.video.MemoryVideoProgress
import com.librestatic.lightforge.core.editing.video.MemoryVideoRequest
import com.librestatic.lightforge.core.editing.video.MemoryVideoSource
import kotlinx.coroutines.CancellationException

private val PreviewShape = RoundedCornerShape(24.dp)
private const val PreviewWidth = 960
private const val PreviewHeight = 540
private const val StripPixels = 240

/** Minutes and seconds, as players write them. */
internal fun memoryVideoTime(millis: Long): String {
    val seconds = millis / 1_000
    return "%02d:%02d".format(java.util.Locale.getDefault(), seconds / 60, seconds % 60)
}

/** The video before it exists: the preview stays in sight while its choices scroll. */
@Composable
internal fun MemoryVideoSetup(
    title: String,
    photos: List<MemoryVideoSource>,
    selected: MemoryVideoSource?,
    index: Int,
    seconds: Int,
    shownMillis: Long,
    playing: Boolean,
    valid: Boolean,
    hasMusic: Boolean,
    failure: Boolean,
    cancelled: Boolean,
    summary: String,
    loadImage: MemoryVideoImageLoader,
    modifier: Modifier,
    onShow: (Int) -> Unit,
    onPlay: () -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    reordered: Boolean,
    onResetOrder: () -> Unit,
    onSeconds: (Int) -> Unit,
    onPickMusic: () -> Unit,
    onRemoveMusic: () -> Unit,
    onCreate: () -> Unit,
) {
    val preview = @Composable { previewModifier: Modifier ->
        Column(previewModifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.padding(bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            MemoryVideoFrame(selected, loadImage) {
                MemoryVideoPlayButton(playing, valid, onPlay, Modifier.align(Alignment.Center))
            }
            MemoryVideoTimeline(photos.size, index, seconds, shownMillis, onShow)
        }
    }
    val settings = @Composable { settingsModifier: Modifier ->
        Column(settingsModifier.testTag("memory-video-settings").verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            MemoryVideoOrder(photos, index, loadImage, onShow, onMove, reordered, onResetOrder)
            MemoryVideoSeconds(seconds, onSeconds)
            MemoryVideoMusic(hasMusic, onPickMusic, onRemoveMusic)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(summary, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.memory_video_local_note), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val bottom = @Composable { bottomModifier: Modifier ->
        Column(bottomModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val message = when {
                !valid -> R.string.memory_video_limit to null
                failure -> R.string.memory_video_failure to "memory-video-error"
                else -> null
            }
            if (message != null) Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = MaterialTheme.shapes.medium) {
                Text(stringResource(message.first), Modifier.fillMaxWidth().padding(12.dp).testTag(message.second ?: "memory-video-limit")
                    .semantics { liveRegion = LiveRegionMode.Polite })
            } else if (cancelled) Text(stringResource(R.string.memory_video_cancelled),
                Modifier.testTag("memory-video-cancelled").semantics { liveRegion = LiveRegionMode.Polite })
            Button(onClick = onCreate, enabled = valid, contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).testTag("memory-video-export")) {
                Icon(GalleryIcons.Download, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.memory_video_export), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= 600.dp && maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
            preview(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 16.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                settings(Modifier.fillMaxWidth().weight(1f))
                bottom(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
            }
        } else Column(Modifier.widthIn(max = 720.dp).fillMaxSize().align(Alignment.TopCenter)) {
            preview(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp))
            settings(Modifier.fillMaxWidth().weight(1f))
            bottom(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
        }
    }
}

/** The photo as the video shows it: whole, inside a widescreen frame. */
@Composable
private fun MemoryVideoFrame(source: MemoryVideoSource?, loadImage: MemoryVideoImageLoader, content: @Composable BoxScope.() -> Unit = {}) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(PreviewShape).background(GalleryOverlayTokens.StrongSurface)) {
        MemoryVideoImage(source, loadImage, PreviewWidth, PreviewHeight, ContentScale.Fit, stringResource(R.string.memory_video_preview), Modifier.fillMaxSize())
        content()
    }
}

@Composable
private fun MemoryVideoPlayButton(playing: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(64.dp).testTag("memory-video-play")) {
        Icon(if (playing) GalleryIcons.Pause else GalleryIcons.Play, modifier = Modifier.size(32.dp),
            contentDescription = stringResource(if (playing) R.string.memory_video_pause else R.string.memory_video_play))
    }
}

@Composable
private fun MemoryVideoTimeline(count: Int, index: Int, seconds: Int, shownMillis: Long, onShow: (Int) -> Unit) {
    val total = count * seconds * 1_000L
    val position = (index * seconds * 1_000L + shownMillis).coerceAtMost(total)
    val place = stringResource(R.string.memory_video_position, if (count == 0) 0 else index + 1, count)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("${memoryVideoTime(position)} / ${memoryVideoTime(total)}",
            Modifier.weight(1f).testTag("memory-video-position").semantics { contentDescription = place },
            style = MaterialTheme.typography.titleSmall)
        IconButton(onClick = { onShow(index - 1) }, enabled = index > 0, modifier = Modifier.testTag("memory-video-previous")) {
            Icon(GalleryIcons.ChevronForward, contentDescription = stringResource(R.string.memory_video_previous), Modifier.scale(-1f, 1f))
        }
        IconButton(onClick = { onShow(index + 1) }, enabled = index < count - 1, modifier = Modifier.testTag("memory-video-next")) {
            Icon(GalleryIcons.ChevronForward, contentDescription = stringResource(R.string.memory_video_next))
        }
    }
    if (count > 1) Slider(
        value = position.toFloat(),
        onValueChange = { onShow((it / (seconds * 1_000f)).toInt().coerceIn(0, count - 1)) },
        valueRange = 0f..total.toFloat(),
        modifier = Modifier.fillMaxWidth().height(32.dp).testTag("memory-video-seek")
            .semantics { contentDescription = place; stateDescription = place },
    )
}

@Composable
private fun MemoryVideoOrder(
    photos: List<MemoryVideoSource>,
    index: Int,
    loadImage: MemoryVideoImageLoader,
    onShow: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    reordered: Boolean,
    onReset: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.memory_video_order), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (photos.size > 1) Text(stringResource(R.string.memory_video_order_hint), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (reordered) TextButton(onClick = onReset, modifier = Modifier.testTag("memory-video-reset")) {
                Text(stringResource(R.string.memory_video_reset_order))
            }
        }
        val list = rememberLazyListState()
        // The strip follows the preview, so the photo being shown is always in it.
        LaunchedEffect(index) {
            if (photos.isNotEmpty() && list.layoutInfo.visibleItemsInfo.none { it.index == index && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset })
                list.animateScrollToItem(index)
        }
        // The same photo can be in the video more than once, and every item needs a key of its own.
        val ids = remember(photos) {
            val seen = HashMap<String, Int>()
            photos.map { photo ->
                val uri = photo.uri.toString()
                val repeat = seen.getOrDefault(uri, 0)
                seen[uri] = repeat + 1
                "$repeat:$uri"
            }
        }
        val reorder = rememberMemoryVideoReorderState(list) { id, target -> onMove(ids.indexOf(id), ids.indexOf(target)) }
        LazyRow(
            Modifier.fillMaxWidth().testTag("memory-video-order").memoryVideoReorder(reorder, photos.size > 1),
            state = list,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            userScrollEnabled = reorder.draggedId == null,
        ) {
            itemsIndexed(photos, key = { place, _ -> ids[place] }) { place, photo ->
                val id = ids[place]
                val lifted = reorder.isLifted(id)
                val description = stringResource(R.string.memory_video_position, place + 1, photos.size)
                val earlier = stringResource(R.string.memory_video_earlier)
                val later = stringResource(R.string.memory_video_later)
                val colors = MaterialTheme.colorScheme
                Box(
                    (if (lifted) Modifier.zIndex(1f) else Modifier.animateItem())
                        .graphicsLayer {
                            translationX = reorder.translation(id)
                            val scale = if (reorder.draggedId == id) 1.06f else 1f
                            scaleX = scale
                            scaleY = scale
                        }
                        .size(72.dp).clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerHigh)
                        .then(if (place == index) Modifier.border(3.dp, colors.primary, MaterialTheme.shapes.medium) else Modifier)
                        .testTag("memory-video-photo-$place")
                        .clickable(role = Role.Button) { onShow(place) }
                        .semantics {
                            contentDescription = description
                            selected = place == index
                            customActions = buildList {
                                if (place > 0) add(CustomAccessibilityAction(earlier) { onMove(place, place - 1); true })
                                if (place < photos.lastIndex) add(CustomAccessibilityAction(later) { onMove(place, place + 1); true })
                            }
                        },
                ) {
                    MemoryVideoImage(photo, loadImage, StripPixels, StripPixels, ContentScale.Crop, null, Modifier.fillMaxSize())
                    Surface(Modifier.padding(6.dp).clearAndSetSemantics { }, shape = CircleShape,
                        color = GalleryOverlayTokens.ControlSurface, contentColor = GalleryOverlayTokens.Content) {
                        Box(Modifier.defaultMinSize(24.dp, 24.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                            Text("${place + 1}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryVideoSeconds(seconds: Int, onSeconds: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.memory_video_duration), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = MemoryVideoRequest.SupportedSecondsPerPhoto.count()) {
            MemoryVideoRequest.SupportedSecondsPerPhoto.forEach { value ->
                FilterChip(
                    colors = editorFilterChipColors(),
                    selected = seconds == value,
                    onClick = { onSeconds(value) },
                    label = {
                        Text(stringResource(R.string.memory_video_seconds, value), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("memory-video-seconds-$value"),
                )
            }
        }
    }
}

@Composable
private fun MemoryVideoMusic(hasMusic: Boolean, onPick: () -> Unit, onRemove: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(GalleryIcons.Music, contentDescription = null)
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.padding(end = 8.dp)) {
                    Text(stringResource(R.string.memory_video_music), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(if (hasMusic) R.string.memory_video_music_selected else R.string.memory_video_no_music),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row {
                    TextButton(onClick = onPick, modifier = Modifier.testTag("memory-video-pick-music")) {
                        Text(stringResource(if (hasMusic) R.string.memory_video_change_music else R.string.memory_video_choose_music))
                    }
                    if (hasMusic) TextButton(onClick = onRemove, modifier = Modifier.testTag("memory-video-remove-music")) {
                        Text(stringResource(R.string.memory_video_remove_music))
                    }
                }
            }
        }
    }
}

@Composable
internal fun MemoryVideoCreating(
    title: String,
    source: MemoryVideoSource?,
    summary: String,
    progress: MemoryVideoProgress,
    loadImage: MemoryVideoImageLoader,
    modifier: Modifier,
    onCancel: () -> Unit,
    onContinueInBackground: (() -> Unit)? = null,
) = MemoryVideoStep(modifier, content = {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    MemoryVideoFrame(source, loadImage)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.memory_video_creating), style = MaterialTheme.typography.titleLarge)
            val percent = progress.percent
            if (percent != null) GalleryProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
            else GalleryIndeterminateProgressIndicator(modifier = Modifier.fillMaxWidth())
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(when (progress.phase) {
                    MemoryVideoPhase.Preparing -> R.string.memory_video_preparing
                    MemoryVideoPhase.Encoding -> R.string.memory_video_encoding
                    MemoryVideoPhase.Publishing -> R.string.memory_video_publishing
                }), Modifier.padding(end = 12.dp).testTag("memory-video-progress").semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall)
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.memory_video_originals), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(if (onContinueInBackground != null) R.string.memory_video_leaving_background else R.string.memory_video_leaving), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}) {
    if (onContinueInBackground != null) {
        ExportActions(
            onCancel = onCancel,
            onContinueInBackground = onContinueInBackground,
            cancelTag = "memory-video-cancel",
            backgroundTag = "memory-video-background",
        )
    } else OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).testTag("memory-video-cancel")) {
        Text(stringResource(R.string.memory_video_cancel), style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
internal fun MemoryVideoReady(
    title: String,
    source: MemoryVideoSource?,
    summary: String,
    openFailure: Boolean,
    loadImage: MemoryVideoImageLoader,
    modifier: Modifier,
    onOpen: () -> Unit,
    onShare: () -> Unit,
) = MemoryVideoStep(modifier, content = {
    MemoryVideoFrame(source, loadImage) {
        MemoryVideoPlayButton(playing = false, enabled = true, onClick = onOpen, modifier = Modifier.align(Alignment.Center))
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
            Icon(GalleryIcons.Check, contentDescription = null, Modifier.padding(16.dp).size(24.dp))
        }
        Text(stringResource(R.string.memory_video_ready_heading), Modifier.testTag("memory-video-saved").semantics { heading(); liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.memory_video_saved_phone), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (openFailure) Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = MaterialTheme.shapes.medium) {
            Text(stringResource(R.string.memory_video_open_failed), Modifier.padding(12.dp).testTag("memory-video-open-error"))
        }
    }
}) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalButton(onClick = onShare, contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).testTag("memory-video-share")) {
            Icon(GalleryIcons.Share, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.memory_video_share), style = MaterialTheme.typography.titleSmall)
        }
        Button(onClick = onOpen, contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).testTag("memory-video-open")) {
            Icon(GalleryIcons.Play, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.memory_video_open), style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** A step with nothing to choose: it scrolls if it has to, with its action always below. */
@Composable
private fun MemoryVideoStep(modifier: Modifier, content: @Composable ColumnScope.() -> Unit, action: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        Box(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) { action() }
    }
}

@Composable
private fun MemoryVideoImage(
    source: MemoryVideoSource?,
    loadImage: MemoryVideoImageLoader,
    width: Int,
    height: Int,
    contentScale: ContentScale,
    description: String?,
    modifier: Modifier,
) {
    var image by remember(source) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(source) { mutableStateOf(source == null) }
    LaunchedEffect(source) {
        if (source == null) return@LaunchedEffect
        image = try { loadImage(source, width, height) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
        failed = image == null
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val shown = image
        if (shown != null) Image(shown, description, Modifier.fillMaxSize(), contentScale = contentScale)
        else if (failed) Icon(GalleryIcons.BrokenImage, contentDescription = stringResource(R.string.memory_video_unavailable),
            tint = if (description != null) GalleryOverlayTokens.Content else LocalContentColor.current)
    }
}
