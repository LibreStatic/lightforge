package com.librestatic.lightforge.feature.viewer

import android.net.Uri
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.viewer.shared.AbLoopMarkers
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** The selected video as the strip shows it. */
internal data class VideoFilmstripConfig(
    val uri: Uri,
    val durationMillis: Long,
    val positionMillis: Long,
    /** The player's position right now, read once per frame so the strip moves smoothly. */
    val currentPositionMillis: () -> Long,
    val isPlaying: Boolean,
    val isScrubbing: Boolean,
    val frames: FilmstripFrames,
    val open: Boolean,
    val onOpenChange: (Boolean) -> Unit,
    val onScrub: (Long) -> Unit,
    val onScrubFinished: () -> Unit,
    /** Changes when something else takes over the playback, so a strip still in motion stops. */
    val stopRequest: Int = 0,
    val abLoop: AbLoop = AbLoop.None,
)

/**
 * The thumbnails around the selected item, which stays at the centre. The selected video carries a white
 * line that shows how much has been played. A tap opens the thumbnail into frames: then the line stays
 * still and the frames move under it, dragging them moves through the video, and another tap closes them.
 */
@Composable
internal fun ViewerFilmstrip(
    items: List<ViewerMedia>,
    selectedIndex: Int,
    thumbnailLoader: ThumbnailLoader?,
    onSelectMedia: (ViewerMedia) -> Unit,
    video: VideoFilmstripConfig? = null,
    /** Lower thumbnails for a short window. */
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (items.size <= 1 && video == null) return
    if (thumbnailLoader == null && video == null) return
    val selectedItem = items.getOrNull(selectedIndex) ?: return
    // Only a window around the selection is composed, so a scope of thousands of items costs the
    // same as a short one.
    val window = stripWindow(items.size, selectedIndex, VIEWER_STRIP_RADIUS)
    val windowItems = items.subList(window.first, window.last + 1)
    val localSelected = selectedIndex - window.first
    val reducedMotion = rememberGalleryReducedMotion()
    val density = LocalDensity.current
    val sizes = with(density) { FilmstripSizes(THUMBNAIL_WIDTH.toPx(), SELECTED_WIDTH.toPx(), FRAME_WIDTH.toPx()) }
    val selectedHeight = if (compact) 48.dp else 54.dp
    val thumbnailHeight = if (compact) 40.dp else 46.dp
    val open = video?.open == true
    val playhead = video?.playhead() ?: 0f
    val frameCount = video?.frames?.count ?: 1

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = localSelected,
        initialFirstVisibleItemScrollOffset = remember {
            FilmstripItemMotion(true, open, playhead, frameCount).anchor(sizes).roundToInt()
        },
    )
    val motion = remember(sizes) {
        FilmstripMotion(listState, sizes).apply { start(selectedItem.viewerId, localSelected, open, playhead, frameCount) }
    }
    SideEffect { motion.updateIndex(selectedItem.viewerId, localSelected) }
    val latestVideo by rememberUpdatedState(video)
    var placed by remember(motion) { mutableStateOf(false) }
    LaunchedEffect(motion, selectedItem.viewerId, open, frameCount) {
        // The first pass is already in place.
        if (!placed) {
            placed = true
            if (motion.selectedId == selectedItem.viewerId && motion.selected?.frameCount?.toInt() == frameCount) return@LaunchedEffect
        }
        motion.moveTo(selectedItem.viewerId, localSelected, open, { latestVideo?.playhead() ?: 0f }, frameCount, reducedMotion)
    }

    // While playing, the position is read on every frame; the slower updates cover the rest.
    var followsPlayer by remember { mutableStateOf(false) }
    LaunchedEffect(motion, video?.uri, video?.isPlaying == true && !video.isScrubbing) {
        val playing = latestVideo ?: return@LaunchedEffect
        if (!playing.isPlaying || playing.isScrubbing || playing.durationMillis <= 0L) return@LaunchedEffect
        try {
            while (true) {
                withInfiniteAnimationFrameNanos {
                    followsPlayer = true
                    motion.movePlayhead(playing.currentPositionMillis().toFloat() / playing.durationMillis)
                }
            }
        } finally {
            followsPlayer = false
        }
    }
    LaunchedEffect(motion, selectedItem.viewerId, playhead, video?.isScrubbing) {
        if (video != null && !video.isScrubbing && !followsPlayer) motion.movePlayhead(playhead)
    }

    val scrubState = rememberScrollableState { delta ->
        val config = latestVideo
        if (config == null || !config.open) return@rememberScrollableState 0f
        val used = motion.drag(delta)
        if (used != 0f) config.onScrub(((motion.selected?.playhead ?: 0f) * config.durationMillis).toLong())
        used
    }
    LaunchedEffect(scrubState) {
        snapshotFlow { scrubState.isScrollInProgress }.collectLatest { scrolling ->
            if (scrolling) return@collectLatest
            // The drag hands over to its fling with a gap in between; that is still one movement.
            delay(SCRUB_SETTLE_MILLIS)
            latestVideo?.takeIf { it.isScrubbing }?.onScrubFinished?.invoke()
        }
    }
    // The controls can hide while the frames still move; the video must not stay held then.
    DisposableEffect(scrubState) { onDispose { latestVideo?.takeIf { it.isScrubbing }?.onScrubFinished?.invoke() } }
    LaunchedEffect(video?.stopRequest) { if (scrubState.isScrollInProgress) scrubState.stopScroll() }

    // Time runs left to right in every language, as on the player's own seek bar.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier
                .fillMaxWidth()
                .height(selectedHeight + LINE_OVERHANG * 2)
                .scrollable(scrubState, Orientation.Horizontal, enabled = open),
        ) {
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = !open,
                // Any item, even the first and the last, can sit at the centre.
                contentPadding = PaddingValues(horizontal = maxWidth / 2),
                horizontalArrangement = Arrangement.spacedBy(THUMBNAIL_GAP),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(windowItems, key = { _, item -> item.viewerId }) { _, item ->
                    val selected = item.viewerId == selectedItem.viewerId
                    FilmstripItem(
                        item = item,
                        selected = selected,
                        video = video.takeIf { selected },
                        motion = motion,
                        thumbnailLoader = thumbnailLoader,
                        modifier = Modifier.layout { measurable, _ ->
                            val itemMotion = motion.of(item.viewerId)
                            val width = itemMotion?.width(sizes) ?: sizes.thumbnailWidth
                            val height = androidx.compose.ui.unit.lerp(thumbnailHeight, selectedHeight, itemMotion?.selected ?: 0f)
                            val placeable = measurable.measure(Constraints.fixed(width.roundToInt(), height.roundToPx()))
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        },
                        isMoving = { scrubState.isScrollInProgress },
                        onTap = {
                            if (selected && video != null) video.onOpenChange(!video.open) else onSelectMedia(item)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FilmstripItem(
    item: ViewerMedia,
    selected: Boolean,
    video: VideoFilmstripConfig?,
    motion: FilmstripMotion,
    thumbnailLoader: ThumbnailLoader?,
    isMoving: () -> Boolean,
    onTap: () -> Unit,
    modifier: Modifier,
) {
    val picture = rememberMediaPicture(item, thumbnailLoader)
    val poster = picture.bitmap?.let { bitmap -> remember(bitmap) { bitmap.asImageBitmap() } }
    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    val latestOnTap by rememberUpdatedState(onTap)
    val frames = video?.frames
    Box(
        modifier
            .then(if (video == null) Modifier else Modifier.testTag(if (video.open) VIDEO_FRAME_SCRUBBER_TEST_TAG else VIDEO_FILMSTRIP_THUMBNAIL_TEST_TAG))
            .pointerInput(item.viewerId) {
                // A touch that stops moving frames only stops them.
                var stopped = false
                detectTapGestures(onPress = { stopped = isMoving() }) { if (!stopped) latestOnTap() }
            }
            .filmstripSemantics(item, selected, video, onTap)
            // Outside the clip, so the line stands a little taller than the pictures.
            .drawWithContent {
                drawContent()
                val itemMotion = motion.of(item.viewerId)
                if (video != null && itemMotion != null) drawPlayhead(itemMotion.line(motion.sizes, LINE_INSET.toPx()))
            },
    ) {
        Box(
            Modifier.fillMaxSize().clip(ThumbnailShape).drawBehind {
                val itemMotion = motion.of(item.viewerId)
                val openness = itemMotion?.open ?: 0f
                // A video opened from another app has no stored thumbnail.
                val cover = poster ?: frames?.get(0)
                if (itemMotion == null || openness <= 0f) {
                    drawCropped(cover, emptyColor, 0f, size.width, 1f)
                    return@drawBehind
                }
                // The frames keep their size and place around the line, so opening uncovers them.
                val closedWidth = itemMotion.closedWidth(motion.sizes)
                val framesAlpha = (openness * 1.6f).coerceAtMost(1f)
                if (framesAlpha < 1f) drawCropped(cover, emptyColor, itemMotion.playhead * (size.width - closedWidth), closedWidth, 1f)
                val frameWidth = motion.sizes.frameWidth
                val start = itemMotion.playhead * (size.width - itemMotion.openWidth(motion.sizes))
                repeat(itemMotion.frameCount.toInt()) { index ->
                    val left = start + index * frameWidth
                    if (left + frameWidth > 0f && left < size.width) {
                        drawCropped(frames?.get(index) ?: cover, emptyColor, left, frameWidth, framesAlpha)
                    }
                }
            },
        )
        if (poster == null && picture.failed && item.kind != MediaKind.Video) {
            com.librestatic.lightforge.core.designsystem.BrokenMediaPlate(isVideo = false, Modifier.align(Alignment.Center))
        }
        if (selected && item.kind != MediaKind.Video) {
            Box(Modifier.fillMaxSize().border(2.dp, GalleryOverlayTokens.Content, ThumbnailShape))
        }
        if (item.kind == MediaKind.Video) {
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .graphicsLayer { alpha = 1f - (motion.of(item.viewerId)?.selected ?: 0f) }
                    .padding(3.dp)
                    .size(16.dp)
                    .drawBehind { drawCircle(GalleryOverlayTokens.ControlSurface) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(GalleryIcons.Play, contentDescription = null, tint = GalleryOverlayTokens.Content, modifier = Modifier.size(12.dp))
            }
        }
        if (video != null && !video.abLoop.isEmpty) {
            AbLoopMarkers(
                video.abLoop,
                video.durationMillis,
                modifier = Modifier.graphicsLayer {
                    // The marks fit the frames only once they are all uncovered.
                    val openness = motion.of(item.viewerId)?.open ?: 0f
                    alpha = ((openness - 0.8f) * 5f).coerceIn(0f, 1f)
                },
                trackInset = 0.dp,
                followLayoutDirection = false,
            )
        }
    }
}

@Composable
private fun Modifier.filmstripSemantics(
    item: ViewerMedia,
    selected: Boolean,
    video: VideoFilmstripConfig?,
    onTap: () -> Unit,
): Modifier {
    if (video?.open == true) {
        val timeline = stringResource(
            R.string.viewer_video_timeline_position,
            formatVideoTime(video.positionMillis),
            formatVideoTime(video.durationMillis),
        )
        val closeLabel = stringResource(R.string.viewer_hide_video_frames)
        return semantics {
            contentDescription = timeline
            progressBarRangeInfo = ProgressBarRangeInfo(
                current = video.positionMillis.toFloat().coerceIn(0f, video.durationMillis.toFloat()),
                range = 0f..video.durationMillis.toFloat(),
            )
            setProgress { target ->
                video.onScrub(target.coerceIn(0f, video.durationMillis.toFloat()).toLong())
                video.onScrubFinished()
                true
            }
            onClick(label = closeLabel) { onTap(); true }
        }
    }
    // The strip only holds a paged window of the scope, so an "N of M" total would be
    // misleading (R-05); announce the kind and date, plus selected state, instead.
    val description = viewerThumbnailDescription(LocalContext.current.resources, item)
    val tapLabel = if (video != null) stringResource(R.string.viewer_show_video_frames) else description
    return semantics {
        contentDescription = description
        this.selected = selected
        onClick(label = tapLabel) { onTap(); true }
    }
}

private fun VideoFilmstripConfig.playhead(): Float =
    if (durationMillis <= 0L) 0f else (positionMillis.toFloat() / durationMillis).coerceIn(0f, 1f)

private fun DrawScope.drawPlayhead(x: Float) {
    val width = 3.dp.toPx()
    val halo = 1.dp.toPx()
    val overhang = LINE_OVERHANG.toPx() - halo
    fun line(color: Color, grow: Float) = drawRoundRect(
        color = color,
        topLeft = Offset(x - width / 2f - grow, -overhang - grow),
        size = Size(width + grow * 2f, size.height + (overhang + grow) * 2f),
        cornerRadius = CornerRadius(width),
    )
    line(GalleryOverlayTokens.FilmstripHalo, halo)
    line(GalleryOverlayTokens.Content, 0f)
}

/** Fills [width] from [left] with the middle of [image], cut to fit. */
private fun DrawScope.drawCropped(image: ImageBitmap?, emptyColor: Color, left: Float, width: Float, alpha: Float) {
    // Whole pixels, so neighbouring frames leave no seam.
    val start = left.roundToInt()
    val target = IntSize((left + width).roundToInt() - start, size.height.roundToInt())
    if (target.width <= 0 || target.height <= 0) return
    if (image == null) {
        drawRect(emptyColor, Offset(start.toFloat(), 0f), Size(target.width.toFloat(), size.height), alpha = alpha)
        return
    }
    val scale = max(target.width / image.width.toFloat(), target.height / image.height.toFloat())
    val source = IntSize(
        (target.width / scale).roundToInt().coerceIn(1, image.width),
        (target.height / scale).roundToInt().coerceIn(1, image.height),
    )
    drawImage(
        image = image,
        srcOffset = IntOffset((image.width - source.width) / 2, (image.height - source.height) / 2),
        srcSize = source,
        dstOffset = IntOffset(start, 0),
        dstSize = target,
        alpha = alpha,
    )
}

private val ThumbnailShape = RoundedCornerShape(6.dp)
private val THUMBNAIL_WIDTH = 48.dp
private val SELECTED_WIDTH = 60.dp
private val FRAME_WIDTH = 60.dp
private val THUMBNAIL_GAP = 4.dp
private val LINE_OVERHANG = 4.dp
private val LINE_INSET = 5.dp

/** Thumbnails composed on each side of the selected one. */
private const val VIEWER_STRIP_RADIUS = 30
private const val SCRUB_SETTLE_MILLIS = 80L

/** The selected video while its frames are closed. */
internal const val VIDEO_FILMSTRIP_THUMBNAIL_TEST_TAG = "video_filmstrip_thumbnail"
