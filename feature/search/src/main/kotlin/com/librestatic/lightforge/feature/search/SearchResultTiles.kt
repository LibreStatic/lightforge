package com.librestatic.lightforge.feature.search

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySelectionAction
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.LocalMediaDragOutProvider
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaSelectionAffordance
import com.librestatic.lightforge.core.designsystem.MediaSelectionOverlay
import com.librestatic.lightforge.core.designsystem.MediaTileContextMenu
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.MediaTileVisuals
import com.librestatic.lightforge.core.designsystem.R as DesignR
import com.librestatic.lightforge.core.designsystem.RetainGridThumbnailViewport
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.lazyGridDragSelection
import com.librestatic.lightforge.core.designsystem.mediaDragOut
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.mediaTileGridLayout
import com.librestatic.lightforge.core.designsystem.mediaTileInput
import com.librestatic.lightforge.core.designsystem.mediaTileSemantics
import com.librestatic.lightforge.core.designsystem.mediaTileShape
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture
import com.librestatic.lightforge.core.designsystem.rememberMediaTileMenuState
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.designsystem.wholePictureRatio
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailPrefetchCandidate
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest

/** Selecting results. [active] is true while anything is selected: then a tap selects instead of opening. */
class SearchSelection(
    val active: Boolean,
    val isSelected: (MediaSearchHit) -> Boolean,
    val onChange: (MediaSearchHit, Boolean) -> Unit,
)

/** The title of the results. */
@Composable
internal fun SearchResultsHeader(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.search_results_title),
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
internal fun SearchResultsGrid(
    hits: List<MediaSearchHit>,
    loading: Boolean,
    terminal: Boolean,
    thumbnailLoader: ThumbnailLoader?,
    onLoadMore: () -> Unit,
    onHit: (MediaSearchHit) -> Unit,
    isArchived: (MediaSearchHit) -> Boolean,
    selection: SearchSelection?,
    gutter: Dp,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val dragOutAvailable = LocalMediaDragOutProvider.current != null
    RequestNextPageOnApproachingEnd(
        gridState = gridState,
        resultCount = hits.size,
        loading = loading,
        terminal = terminal,
        onLoadMore = onLoadMore,
    )
    val tiles = LocalThumbnailTileSettings.current
    BoxWithConstraints(modifier) {
        val layout = mediaTileGridLayout(maxWidth, tiles, itemCount = hits.size, detailsGutter = gutter)
        val thumbnailSizePx = layout.cellSizePx(LocalDensity.current.density)
        AdaptiveMediaGrid(
            modifier = Modifier.fillMaxSize(),
            state = gridState,
            layout = layout,
            // Results scroll under the floating navigation; the last row still clears it.
            bottomPadding = galleryBottomContentPadding(GallerySpacing.Lg),
            gridModifier = Modifier
                .testTag(SEARCH_RESULTS_GRID_TEST_TAG)
                .then(
                    if (selection == null) Modifier else Modifier.lazyGridDragSelection(
                        state = gridState,
                        itemAtIndex = { index -> hits.getOrNull(index) },
                        itemKey = { it.key },
                        isSelected = selection.isSelected,
                        onSelectionChange = selection.onChange,
                        dragOutAvailable = dragOutAvailable,
                    ),
                ),
        ) {
            items(hits, key = { "${it.key.volumeName}:${it.key.mediaStoreId}" }) { hit ->
                SearchResultTile(hit, thumbnailLoader, thumbnailSizePx, isArchived(hit), selection, onOpen = { onHit(hit) })
            }
            if (loading && !terminal) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SearchLoadingIndicatorRow(Modifier.padding(vertical = 12.dp))
                }
            }
        }
        if (thumbnailLoader != null) {
            RetainGridThumbnailViewport(
                state = gridState,
                loader = thumbnailLoader,
                columns = layout.columns,
                itemCount = hits.size,
                contentKey = hits,
                itemAtIndex = { index ->
                    val hit = hits.getOrNull(index) ?: return@RetainGridThumbnailViewport null
                    ThumbnailPrefetchCandidate(
                        request = hit.thumbnailRequest(thumbnailSizePx),
                        sourceWidth = hit.width,
                        sourceHeight = hit.height,
                        distanceFromViewportCenter = 0,
                    )
                },
            )
        }
    }
}

@Composable
private fun SearchResultTile(
    hit: MediaSearchHit,
    loader: ThumbnailLoader?,
    sizePx: Int,
    archived: Boolean,
    selection: SearchSelection?,
    onOpen: () -> Unit,
) {
    val request = hit.thumbnailRequest(sizePx)
    val (bitmap, failed) = rememberMediaTilePicture(loader, request)
    val isVideo = hit.kind == MediaKind.Video
    val name = hit.displayName ?: stringResource(R.string.search_result)
    // The plain grid shows no text, so the name and the reasons are spoken in both views.
    val description = mediaTileDescription(
        base = listOfNotNull(
            name,
            if (isVideo) videoDurationDescription(hit.durationMillis) else null,
            hit.reasons.describe(),
        ).joinToString(", "),
        isFavorite = hit.favorite,
        displayName = hit.displayName,
        isVideo = isVideo,
        isArchived = archived,
        failed = failed,
    )
    val selected = selection?.isSelected(hit) == true
    val selecting = selection?.active == true
    val toggle = { selection?.onChange?.invoke(hit, !selected); Unit }
    val menu = rememberMediaTileMenuState()
    val density = LocalDensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val press = rememberMediaTilePress(source = interactionSource)
    val hovered by interactionSource.collectIsHoveredAsState()
    val cell = Modifier
        .testTag("search_result_${hit.key.volumeName}_${hit.key.mediaStoreId}")
        .then(
            if (selection == null) {
                Modifier.clearAndSetSemantics {
                    contentDescription = description
                    onClick { onOpen(); true }
                }
            } else {
                Modifier.mediaTileSemantics(
                    description = description,
                    selected = selected,
                    selectionMode = selecting,
                    onOpen = onOpen,
                    onToggleSelection = toggle,
                )
            },
        )
        .mediaTileInput(
            interactionSource = interactionSource,
            press = press,
            onClick = { modifiers ->
                if (selection != null && (selecting || modifiers.toggle || modifiers.extend)) toggle() else onOpen()
            },
            onSecondaryClick = { position ->
                if (selection != null) {
                    menu.open(with(density) { DpOffset(position.x.toDp(), position.y.toDp() - sizePx.toDp()) })
                }
            },
        )
        .mediaDragOut(key = hit.key, kind = hit.kind, selected = selected, thumbnail = bitmap)
    MediaTileFrame(
        title = name, modifier = cell, supporting = { ReasonLine(hit.reasons) }, pictureRatio = wholePictureRatio(bitmap), press = press,
    ) {
        MediaTileVisuals(
            mediaKey = hit.key,
            kind = hit.kind,
            displayName = hit.displayName,
            isFavorite = hit.favorite,
            durationMillis = hit.durationMillis,
            bitmap = bitmap,
            failed = failed,
            sizePx = sizePx,
            cropToFill = LocalThumbnailTileSettings.current.cropToFill,
            isArchived = archived,
            marked = selected || selecting || hovered,
        )
        MediaSelectionOverlay(selected, shape = mediaTileShape())
        MediaSelectionAffordance(
            visible = selection != null && !selected && (selecting || hovered),
            onToggle = if (selecting) null else toggle,
        )
        if (menu.expanded) {
            MediaTileContextMenu(
                expanded = true,
                onDismiss = menu::dismiss,
                offset = menu.offset,
                actions = buildList {
                    if (!selecting) {
                        add(GallerySelectionAction(stringResource(DesignR.string.media_tile_action_open), GalleryIcons.OpenInNew, onOpen))
                    }
                    add(
                        GallerySelectionAction(
                            stringResource(
                                if (selected) DesignR.string.media_tile_action_deselect else DesignR.string.media_tile_action_select,
                            ),
                            GalleryIcons.CheckCircle,
                            toggle,
                        ),
                    )
                },
            )
        }
    }
}

internal fun MediaSearchHit.thumbnailRequest(sizePx: Int) = ThumbnailRequest(
    mediaKey = key,
    generationModified = generationModified,
    widthPx = sizePx,
    heightPx = sizePx,
)
