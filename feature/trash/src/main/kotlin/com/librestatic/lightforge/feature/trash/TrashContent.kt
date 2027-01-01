package com.librestatic.lightforge.feature.trash

import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.librestatic.lightforge.core.designsystem.headerInset
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.mediaTileGridLayout
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridTile
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.designsystem.MediaTileStatusBadge
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.designsystem.RetainGridThumbnailViewport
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
    val refreshing = items.loadState.refresh is LoadState.Loading
    // Emptying the trash invalidates the list once per deleted item. Only the first load may show
    // the loading indicator, or it alternates with the empty state until the last refresh ends.
    var loadedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) { if (!refreshing) loadedOnce = true }
    when {
        thumbnailLoader == null || !loadedOnce && refreshing && items.itemCount == 0 -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { GalleryLoadingIndicator() }
        }
        items.itemCount == 0 || totalCount == 0L && !refreshing -> GalleryStateContent(
            title = stringResource(R.string.trash_empty_title),
            body = stringResource(R.string.trash_empty_state),
            illustrationDescription = stringResource(R.string.trash_empty_description),
            modifier = modifier.fillMaxSize(),
            heroIcon = GalleryIcons.Trash,
        )
        else -> BoxWithConstraints(modifier.fillMaxSize()) {
            val gridState = rememberLazyGridState()
            // No item count: the notice spans the grid and needs the full width with few items too.
            val layout = mediaTileGridLayout(maxWidth, LocalThumbnailTileSettings.current)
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
                    TrashInfoBanner(Modifier.padding(horizontal = layout.headerInset, vertical = GallerySpacing.Md))
                }
                items(
                    count = items.itemCount,
                    key = { index -> items.itemSnapshotList.getOrNull(index)?.key?.let { "${it.volumeName}:${it.mediaStoreId}" } ?: "pending:$index" },
                    contentType = { "trash-media" },
                ) { index ->
                    val media = items[index]
                    Box(galleryGridItemAnimation()) {
                        if (media == null) {
                            MediaGridTilePlaceholder(supportingLines = TrashSupportingLines)
                        } else TrashCell(
                            media = media,
                            loader = thumbnailLoader,
                            sizePx = thumbnailSizePx,
                            selected = isSelected(media),
                            selecting = selectionMode,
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
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val (bitmap, failed) = rememberMediaTilePicture(loader, media.thumbnailRequest(sizePx))
    val context = LocalContext.current
    val isVideo = media.kind == MediaKind.Video
    val kind = stringResource(if (isVideo) R.string.trash_video_description else R.string.trash_photo_description)
    val expires = media.dateExpiresMillis
    val expiryDate = expires?.let { DateFormat.getMediumDateFormat(context).format(Date(it)) }
    val expiry = expiryDate?.let { stringResource(R.string.trash_expires_on, it) }
        ?: stringResource(R.string.trash_expiry_unknown)
    val description = mediaTileDescription(
        base = listOfNotNull(
            kind,
            media.displayName,
            if (isVideo) videoDurationDescription(media.durationMillis, media.detailsPending) else null,
        ).joinToString(", "),
        isFavorite = media.isFavorite,
        displayName = media.displayName,
        isVideo = isVideo,
        failed = failed,
    ) + ". $expiry"
    val press = rememberMediaTilePress()
    MediaGridTile(
        press = press,
        // Deleted files show their still picture only.
        mediaKey = null,
        kind = media.kind,
        title = media.displayName ?: kind,
        displayName = media.displayName,
        isFavorite = media.isFavorite,
        durationMillis = media.durationMillis,
        bitmap = bitmap,
        failed = failed,
        sizePx = sizePx,
        modifier = Modifier
            .testTag("trash_media_${media.key.volumeName}_${media.key.mediaStoreId}")
            .clearAndSetSemantics {
                contentDescription = description
                this.selected = selected
                this.onClick { onClick(); true }
                onLongClick { onLongClick(); true }
            }
            .combinedClickable(press.source, press.indication, onClick = onClick, onLongClick = onLongClick),
        // Short: the full sentence lost its date to the ellipsis on a phone.
        supportingText = expiryDate?.let { stringResource(R.string.trash_until, it) } ?: expiry,
        supportingLines = TrashSupportingLines,
        detailsPending = media.detailsPending,
        selected = selected,
        selecting = selecting,
        // The description already says the exact date, so the badge stays silent.
        status = if (expires == null) null else { { TrashExpiryBadge(expires) } },
    )
}

/** Room for "Until Dec 25, 2026" with large text and for the longer text of an unknown date. */
private const val TrashSupportingLines = 2

/** "3 days left" on the tile, so the retention deadline is visible without opening each item. */
@Composable
private fun TrashExpiryBadge(expiresMillis: Long) {
    val days = remember(expiresMillis) { trashDaysLeft(expiresMillis, System.currentTimeMillis()) }
    MediaTileStatusBadge(
        if (days <= 0) stringResource(R.string.trash_expires_today)
        else pluralStringResource(R.plurals.trash_days_left, days, days),
        compactText = if (days <= 0) stringResource(R.string.trash_expires_today_short)
        else stringResource(R.string.trash_days_left_short, days),
    )
}

/** Days until the automatic deletion, rounded up; 0 once the moment has passed. */
internal fun trashDaysLeft(expiresMillis: Long, nowMillis: Long): Int {
    val left = expiresMillis - nowMillis
    return if (left <= 0L) 0 else ((left + DayMillis - 1) / DayMillis).toInt()
}

private const val DayMillis = 24L * 60 * 60 * 1000

private fun TimelineMedia.thumbnailRequest(sizePx: Int) = ThumbnailRequest(
    mediaKey = key,
    generationModified = generationModified,
    widthPx = sizePx,
    heightPx = sizePx,
)
