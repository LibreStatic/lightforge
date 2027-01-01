package com.librestatic.lightforge.feature.trash

import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.mediaGridLayout
import com.librestatic.lightforge.core.designsystem.mediaGridRowWidth
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.designsystem.MediaSelectionOverlay
import com.librestatic.lightforge.core.designsystem.RetainGridThumbnailViewport
import com.librestatic.lightforge.core.designsystem.MediaTileBadges
import com.librestatic.lightforge.core.designsystem.VideoDurationBadge
import com.librestatic.lightforge.core.designsystem.galleryGridItemAnimation
import com.librestatic.lightforge.core.designsystem.lazyGridDragSelection
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailPrefetchCandidate
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import java.util.Date

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrashContent(
    items: LazyPagingItems<TimelineMedia>,
    totalCount: Long,
    thumbnailLoader: ThumbnailLoader?,
    selectionMode: Boolean,
    isSelected: (TimelineMedia) -> Boolean,
    onOpen: (TimelineMedia) -> Unit,
    onSelectionModeChange: (Boolean) -> Unit,
    onSelectionChange: (TimelineMedia, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        totalCount == 0L && items.loadState.refresh !is LoadState.Loading -> GalleryStateContent(
            title = stringResource(R.string.trash_empty_title),
            body = stringResource(R.string.trash_empty_state),
            illustrationDescription = stringResource(R.string.trash_empty_description),
            modifier = modifier.fillMaxSize(),
            heroIcon = GalleryIcons.Trash,
        )
        thumbnailLoader == null || items.loadState.refresh is LoadState.Loading && items.itemCount == 0 -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { GalleryLoadingIndicator() }
        }
        else -> BoxWithConstraints(modifier.fillMaxSize()) {
            val gridState = rememberLazyGridState()
            val layout = mediaGridLayout(maxWidth, itemCount = items.itemCount)
            val columns = layout.columns
            val thumbnailSizePx = layout.cellSizePx(LocalDensity.current.density)
            AdaptiveMediaGrid(
                modifier = Modifier.fillMaxSize(),
                state = gridState,
                layout = layout,
                bottomPadding = galleryBottomContentPadding(96.dp),
                gridModifier = Modifier.testTag("trash_grid").lazyGridDragSelection(
                    state = gridState,
                    itemAtIndex = { index -> if (index <= 0) null else items.itemSnapshotList.getOrNull(index - 1) },
                    itemKey = { it.key },
                    isSelected = isSelected,
                    onSelectionChange = { media, selected ->
                        if (!selectionMode) onSelectionModeChange(true)
                        onSelectionChange(media, selected)
                    },
                ),
            ) {
                item(key = "trash-info", span = { GridItemSpan(maxLineSpan) }) {
                    // A sparse grid has fewer columns than fit, so the notice is laid out at the
                    // full grid width instead of the width of one large tile.
                    TrashInfoBanner(
                        Modifier
                            .mediaGridRowWidth(maxWidth, layout)
                            .padding(vertical = GallerySpacing.Md),
                    )
                }
                items(
                    count = items.itemCount,
                    key = { index -> items.itemSnapshotList.getOrNull(index)?.key?.let { "${it.volumeName}:${it.mediaStoreId}" } ?: "pending:$index" },
                    contentType = { "trash-media" },
                ) { index ->
                    val media = items[index]
                    Box(galleryGridItemAnimation()) {
                        if (media == null) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant))
                        } else TrashCell(
                            media = media,
                            loader = thumbnailLoader,
                            sizePx = thumbnailSizePx,
                            selected = isSelected(media),
                            onClick = {
                                if (selectionMode) onSelectionChange(media, !isSelected(media)) else onOpen(media)
                            },
                            onLongClick = {
                                if (!selectionMode) onSelectionModeChange(true)
                                onSelectionChange(media, !isSelected(media))
                            },
                        )
                    }
                }
                if (items.loadState.append is LoadState.Loading) item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        GalleryLoadingIndicator()
                    }
                }
            }
            RetainGridThumbnailViewport(
                state = gridState,
                loader = thumbnailLoader,
                columns = columns,
                itemCount = items.itemCount + 1,
                contentKey = items.itemSnapshotList,
                itemAtIndex = { index ->
                    if (index <= 0) return@RetainGridThumbnailViewport null
                    val media = items.itemSnapshotList.getOrNull(index - 1) ?: return@RetainGridThumbnailViewport null
                    ThumbnailPrefetchCandidate(media.thumbnailRequest(thumbnailSizePx), media.width, media.height, 0)
                },
            )
        }
    }
}

@Composable
private fun TrashInfoBanner(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(20.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(GalleryIcons.Trash, contentDescription = null)
        Text(stringResource(R.string.trash_retention_info), style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrashCell(
    media: TimelineMedia,
    loader: ThumbnailLoader,
    sizePx: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val request = media.thumbnailRequest(sizePx)
    val bitmap by produceState(loader.cached(request), request, loader) {
        if (value == null) value = runCatching { loader.load(request) }.getOrNull()
    }
    val context = LocalContext.current
    val kind = stringResource(if (media.kind == MediaKind.Video) R.string.trash_video_description else R.string.trash_photo_description)
    val expiry = media.dateExpiresMillis?.let {
        stringResource(R.string.trash_expires_on, DateFormat.getMediumDateFormat(context).format(Date(it)))
    } ?: stringResource(R.string.trash_expiry_unknown)
    val description = com.librestatic.lightforge.core.designsystem.mediaTileDescription(
        kind, media.isFavorite, media.displayName, media.kind == MediaKind.Video,
    ) + ". $expiry"
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).testTag("trash_media_${media.key.volumeName}_${media.key.mediaStoreId}")
            .clearAndSetSemantics {
                contentDescription = description
                this.selected = selected
                this.onClick { onClick(); true }
                onLongClick { onLongClick(); true }
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        val loaded = bitmap
        if (loaded == null) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
        else Image(loaded.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        MediaTileBadges(
            isFavorite = media.isFavorite,
            displayName = media.displayName,
            isVideo = media.kind == MediaKind.Video,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
        )
        if (media.kind == MediaKind.Video) {
            VideoDurationBadge(
                media.durationMillis, Modifier.align(Alignment.TopEnd).padding(6.dp),
                pending = media.detailsPending,
            )
        }
        media.dateExpiresMillis?.let { expires ->
            TrashExpiryBadge(expires, Modifier.align(Alignment.BottomStart).padding(6.dp))
        }
        MediaSelectionOverlay(selected)
    }
}

/** "3 days left" on the tile, so the retention deadline is visible without opening each item. */
@Composable
private fun TrashExpiryBadge(expiresMillis: Long, modifier: Modifier = Modifier) {
    val days = remember(expiresMillis) {
        val left = expiresMillis - System.currentTimeMillis()
        if (left <= 0L) 0 else ((left + DayMillis - 1) / DayMillis).toInt()
    }
    Text(
        text = if (days <= 0) stringResource(R.string.trash_expires_today)
        else pluralStringResource(R.plurals.trash_days_left, days, days),
        color = GalleryOverlayTokens.Content,
        style = MaterialTheme.typography.labelSmall,
        // Wraps instead of eliding: "3 days …" loses the number's unit at large font scales.
        maxLines = 2,
        // The tile's own description already announces the exact expiry date.
        modifier = modifier
            .clearAndSetSemantics { }
            .background(GalleryOverlayTokens.DurationSurface, RoundedCornerShape(12.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private const val DayMillis = 24L * 60 * 60 * 1000

private fun TimelineMedia.thumbnailRequest(sizePx: Int) = ThumbnailRequest(
    mediaKey = key,
    generationModified = generationModified,
    widthPx = sizePx,
    heightPx = sizePx,
)

@Composable
fun RestoreFailureDialog(retryLabel: String, onRetry: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        modifier = Modifier.testTag("trash-restore-error"),
        onDismissRequest = onDismiss,
        text = { Text(stringResource(R.string.trash_restore_failed)) },
        confirmButton = {
            TextButton(onClick = onRetry, modifier = Modifier.testTag("trash-restore-retry")) { Text(retryLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
