package com.librestatic.lightforge.core.designsystem

import com.librestatic.lightforge.core.model.isServer
import com.librestatic.lightforge.core.model.ServerVolume
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind

/**
 * What a photo or video looks like inside a grid cell: the picture, or a plain fill until it arrives, the
 * animation of a GIF, the badges and the video length. Photos and Search both draw their tiles with it, so
 * the two grids cannot drift apart. The caller owns the cell: its size, clip, input, semantics and selection.
 */
@Composable
fun BoxScope.MediaTileVisuals(
    /** Null for a file outside the library, which then does not play its animation. */
    mediaKey: MediaKey?,
    kind: MediaKind,
    displayName: String?,
    isFavorite: Boolean,
    durationMillis: Long,
    bitmap: Bitmap?,
    /** Decode size of the cell, for the frames of an animated picture. */
    sizePx: Int,
    cropToFill: Boolean = true,
    isArchived: Boolean = false,
    /** The length is not known yet. */
    detailsPending: Boolean = false,
    playsAnimation: Boolean = kind == MediaKind.Image,
    /** Below 1 while the picture fades in over the plain fill. */
    imageAlpha: () -> Float = { 1f },
    /** A smaller picture of the same file, whole under [bitmap] while that one fades in. */
    behind: Bitmap? = null,
    imageModifier: Modifier = Modifier,
    /** Shown over the plain fill while there is no picture. */
    placeholderIcon: ImageVector? = null,
    /** The picture could not be read: the tile says so instead of staying blank. */
    failed: Boolean = false,
    /** A [MediaTileStatusBadge] for the bottom start corner. */
    status: (@Composable () -> Unit)? = null,
    /** With a circle for the selection at its top end, full or empty. */
    marked: Boolean = false,
) {
    val isVideo = kind == MediaKind.Video
    val arriving = isVideo && isVideoArriving(mediaKey)
    // The box can be larger than a very thin picture, which keeps its own corners.
    val ratio = if (cropToFill) null else (bitmap ?: behind)?.ratio()
    val place = wholePicturePlace(ratio)
    if (behind != null) {
        Image(
            bitmap = behind.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = place,
        )
    } else if (bitmap == null || imageAlpha() < 1f) {
        Box(place.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)))
    }
    if (bitmap == null && failed) {
        BrokenMediaPlate(isVideo, Modifier.align(Alignment.Center))
    } else if (bitmap == null && placeholderIcon != null) {
        Icon(
            placeholderIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.Center).size(28.dp),
        )
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = place.graphicsLayer { alpha = imageAlpha() }.then(imageModifier),
        )
    }
    // The file of one on a server is not on the device.
    if (playsAnimation && mediaKey != null && !mediaKey.isServer) {
        AnimatedMediaTile(
            uri = mediaStoreImageUri(mediaKey.volumeName, mediaKey.mediaStoreId),
            displayName = displayName,
            sizePx = sizePx,
            modifier = place,
        )
    }
    MediaTileBadges(
        isFavorite = isFavorite,
        displayName = displayName,
        isVideo = isVideo,
        isArchived = isArchived,
        // The screens of a server have only photos of a server, with another volume.
        onServer = mediaKey?.volumeName == ServerVolume,
        modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
    )
    if (status != null) {
        TileBottomBadges(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(6.dp), status) {
            if (isVideo) VideoDurationBadge(durationMillis = durationMillis, pending = detailsPending, arriving = arriving)
        }
    } else if (isVideo) {
        VideoDurationBadge(
            durationMillis = durationMillis,
            modifier = Modifier.align(Alignment.BottomEnd).videoLengthPadding(whole = ratio != null, marked = marked),
            pending = detailsPending,
            arriving = arriving,
        )
    }
}

/** The largest plate, which is the one the viewer shows for the same file. */
private val BrokenPlateSize = 72.dp

/**
 * The graphic the viewer shows for a file it cannot open, sized for the tile. A video may still play without a
 * picture, so it keeps the video icon.
 */
@Composable
fun BrokenMediaPlate(isVideo: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxSize(0.5f).wrapContentSize().sizeIn(maxWidth = BrokenPlateSize, maxHeight = BrokenPlateSize)
            .aspectRatio(1f).testTag(BrokenMediaPlateTag),
        shape = MaterialTheme.shapes.extraExtraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                if (isVideo) GalleryIcons.Video else GalleryIcons.BrokenImage,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(0.5f),
            )
        }
    }
}

/** [BrokenMediaPlate] without its plate, for round or very small pictures, where the plate would leave a tiny icon. */
@Composable
fun BrokenMediaIcon(isVideo: Boolean, modifier: Modifier = Modifier) {
    Icon(
        if (isVideo) GalleryIcons.Video else GalleryIcons.BrokenImage,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxSize(0.5f).wrapContentSize().sizeIn(maxWidth = BrokenPlateSize, maxHeight = BrokenPlateSize)
            .aspectRatio(1f).testTag(BrokenMediaPlateTag),
    )
}

const val BrokenMediaPlateTag = "broken-media"

private val TopBadgesHeight = 24.dp

/**
 * The [status] at the start and the video [length] at the end. When both do not fit side by side the status goes
 * above the length: squeezed next to it, "13 days left" could be read as "1". A tile too small for that shows only
 * the status, which the person needs to act; the length stays in the spoken description.
 */
@Composable
private fun TileBottomBadges(modifier: Modifier, status: @Composable () -> Unit, length: @Composable () -> Unit) {
    Layout(contents = listOf(status, length), modifier = modifier) { (statusItems, lengthItems), constraints ->
        val gap = 4.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val end = lengthItems.map { it.measure(loose) }
        val endWidth = end.maxOfOrNull { it.width } ?: 0
        val endHeight = end.maxOfOrNull { it.height } ?: 0
        val fitsBeside = endWidth == 0 ||
            statusItems.all { it.maxIntrinsicWidth(constraints.maxHeight) + gap + endWidth <= constraints.maxWidth }
        val start = statusItems.map { it.measure(loose) }
        val startHeight = start.maxOfOrNull { it.height } ?: 0
        // The favorite and file type badges keep the top of the tile.
        val fitsAbove = startHeight + gap + endHeight + TopBadgesHeight.roundToPx() <= constraints.maxHeight
        val height = when {
            fitsBeside -> maxOf(startHeight, endHeight)
            fitsAbove -> startHeight + gap + endHeight
            else -> startHeight
        }
        layout(constraints.maxWidth, height) {
            start.forEach { it.placeRelative(0, if (fitsBeside) height - it.height else 0) }
            if (fitsBeside || fitsAbove) end.forEach { it.placeRelative(constraints.maxWidth - it.width, height - it.height) }
        }
    }
}
