package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridTile
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.mediaTileGridLayout
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.designsystem.RetainGridThumbnailViewport
import com.librestatic.lightforge.core.designsystem.LocalMediaDragOutProvider
import com.librestatic.lightforge.core.designsystem.lazyGridDragSelection
import com.librestatic.lightforge.core.designsystem.longPressTogglesSelection
import com.librestatic.lightforge.core.designsystem.mediaDragOut
import com.librestatic.lightforge.core.designsystem.galleryGridItemAnimation
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailPrefetchCandidate
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCollectionGrid(
    items: LazyPagingItems<TimelineMedia>,
    thumbnailLoader: ThumbnailLoader,
    selectionMode: Boolean,
    isSelected: (TimelineMedia) -> Boolean,
    onOpen: (TimelineMedia) -> Unit,
    onSelectionModeChange: (Boolean) -> Unit,
    onSelectionChange: (TimelineMedia, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val state = rememberLazyGridState()
        val dragOutAvailable = LocalMediaDragOutProvider.current != null
        val layout = mediaTileGridLayout(maxWidth, LocalThumbnailTileSettings.current)
        val columns = layout.columns
        val sizePx = layout.cellSizePx(LocalDensity.current.density)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            horizontalArrangement = Arrangement.spacedBy(layout.gap),
            verticalArrangement = Arrangement.spacedBy(layout.gap),
            contentPadding = layout.contentPadding(
                bottom = com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding(96.dp),
            ),
            modifier = Modifier.fillMaxSize().lazyGridDragSelection(
                dragOutAvailable = dragOutAvailable,
                state = state,
                itemAtIndex = { index -> items.itemSnapshotList.getOrNull(index) },
                itemKey = { it.key },
                isSelected = isSelected,
                onSelectionChange = { media, selected ->
                    if (!selectionMode) onSelectionModeChange(true)
                    onSelectionChange(media, selected)
                },
            ),
        ) {
            items(items.itemCount, key = { index ->
                items.itemSnapshotList.getOrNull(index)?.key?.let { "${it.volumeName}:${it.mediaStoreId}" } ?: "pending:$index"
            }) { index ->
                items[index]?.let { media ->
                    val selected = isSelected(media)
                    val (bitmap, failed) = rememberMediaTilePicture(thumbnailLoader, media.request(sizePx))
                    val isVideo = media.kind == MediaKind.Video
                    val kindText = if (isVideo) {
                        videoDurationDescription(media.durationMillis, media.detailsPending)
                    } else {
                        stringResource(R.string.photo_thumbnail_description)
                    }
                    val date = mediaTileDate(media.timelineSortMillis)
                    val description = mediaTileDescription(
                        base = listOfNotNull(kindText, media.displayName, date).joinToString(", "),
                        isFavorite = media.isFavorite,
                        displayName = media.displayName,
                        isVideo = isVideo,
                        failed = failed,
                    )
                    Box(galleryGridItemAnimation()) {
                        val press = rememberMediaTilePress()
                        MediaGridTile(
                            press = press,
                            mediaKey = media.key,
                            kind = media.kind,
                            title = media.displayName ?: kindText,
                            displayName = media.displayName,
                            isFavorite = media.isFavorite,
                            durationMillis = media.durationMillis,
                            bitmap = bitmap,
                            failed = failed,
                            sizePx = sizePx,
                            modifier = Modifier.clearAndSetSemantics {
                                contentDescription = description
                                this.selected = selected
                                onClick {
                                    if (selectionMode) onSelectionChange(media, !isSelected(media)) else onOpen(media)
                                    true
                                }
                                onLongClick {
                                    if (!selectionMode) onSelectionModeChange(true)
                                    onSelectionChange(media, !isSelected(media))
                                    true
                                }
                            }.combinedClickable(
                                interactionSource = press.source,
                                indication = press.indication,
                                onClick = {
                                    if (selectionMode) onSelectionChange(media, !isSelected(media)) else onOpen(media)
                                },
                                onLongClick = {
                                    // A long press on a selected tile starts its drag out; it must not deselect it.
                                    if (longPressTogglesSelection(isSelected(media), dragOutAvailable)) {
                                        if (!selectionMode) onSelectionModeChange(true)
                                        onSelectionChange(media, !isSelected(media))
                                    }
                                },
                            ).mediaDragOut(
                                key = media.key,
                                kind = media.kind,
                                selected = selected,
                                thumbnail = bitmap,
                                enabled = !media.isTrashed && !media.isHiddenOverlay,
                            ),
                            supportingText = date,
                            detailsPending = media.detailsPending,
                            selected = selected,
                            selecting = selectionMode,
                        )
                    }
                } ?: MediaGridTilePlaceholder()
            }
        }
        RetainGridThumbnailViewport(
            state = state,
            loader = thumbnailLoader,
            columns = columns,
            itemCount = items.itemCount,
            contentKey = items.itemSnapshotList,
            itemAtIndex = { index -> items.itemSnapshotList.getOrNull(index)?.let { media ->
                ThumbnailPrefetchCandidate(media.request(sizePx), media.width, media.height, 0)
            } },
        )
    }
}

private fun TimelineMedia.request(sizePx: Int) = ThumbnailRequest(key, generationModified, sizePx, sizePx)
