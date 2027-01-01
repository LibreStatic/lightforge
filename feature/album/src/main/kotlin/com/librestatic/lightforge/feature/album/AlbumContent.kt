package com.librestatic.lightforge.feature.album

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.key
import com.librestatic.lightforge.core.database.MediaOrder
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.feature.photos.StayAtNewest
import com.librestatic.lightforge.feature.photos.GridDates
import com.librestatic.lightforge.feature.photos.PhotosGroupingMenu
import com.librestatic.lightforge.feature.photos.PhotosGroupingMenuItem
import com.librestatic.lightforge.feature.photos.ReturningHeader
import com.librestatic.lightforge.feature.photos.rememberDayActions
import com.librestatic.lightforge.feature.photos.rememberGridDays
import com.librestatic.lightforge.feature.photos.rememberTimelineDensityState
import com.librestatic.lightforge.feature.photos.FolderGridPlaces
import com.librestatic.lightforge.feature.photos.FolderGrid
import androidx.compose.foundation.lazy.rememberLazyListState
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.rememberCoverPicture
import com.librestatic.lightforge.core.designsystem.sidewaysFade
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.headerInset
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture
import com.librestatic.lightforge.core.designsystem.LocalMediaTileDetailsChange
import com.librestatic.lightforge.core.designsystem.MediaGridTile
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.RetainGridThumbnailViewport
import com.librestatic.lightforge.core.designsystem.LocalMediaDragOutProvider
import com.librestatic.lightforge.core.designsystem.lazyGridDragSelection
import com.librestatic.lightforge.core.designsystem.mediaDragOut
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.selection.SelectionReducer
import com.librestatic.lightforge.core.selection.SelectionSpec
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailPrefetchCandidate
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage

/** The audio of the folder that an album is, behind a chip of its own: [content] draws the header above it. */
class AlbumAudio(
    val open: Boolean,
    val onOpenChange: (Boolean) -> Unit,
    val content: @Composable (header: @Composable (edge: Dp) -> Unit) -> Unit,
)

@Composable
fun AlbumContent(
    album: AlbumSummary,
    items: LazyPagingItems<TimelineMedia>,
    thumbnails: ThumbnailLoader,
    filter: AlbumMediaFilter,
    sort: AlbumSort,
    selection: SelectionSpec,
    selectionQueryCount: Long?,
    onFilterChange: (AlbumMediaFilter) -> Unit,
    onSortChange: (AlbumSort) -> Unit,
    onMediaClick: (TimelineMedia) -> Unit,
    onMediaSelectionChange: (TimelineMedia, Boolean) -> Unit,
    showHeader: Boolean = true,
    modifier: Modifier = Modifier,
    onRenameAlbum: (() -> Unit)? = null,
    /** Rename of a device folder (advanced storage mode); offered for physical albums only. */
    onRenameFolder: (() -> Unit)? = null,
    onDeleteAlbum: (() -> Unit)? = null,
    deleteAlbumLabel: String? = null,
    /** Opens the slideshow options for this album; null hides the menu item. */
    onSlideshow: (() -> Unit)? = null,
    /** Picks photos for this album; offered while an album the person made is still empty. */
    onAddPhotos: (() -> Unit)? = null,
    onSetCover: ((TimelineMedia?) -> Unit)? = null,
    coverWorking: Boolean = false,
    coverFailed: Boolean = false,
    coverRevision: Int = 0,
    /** Null where there can be no audio. */
    audio: AlbumAudio? = null,
    /** The dates of the photos and how they are divided by them; null where that is not offered. */
    dates: GridDates? = null,
    /** True while the photos are not read yet, which is not the same as there being none. */
    loading: Boolean = false,
    /** Changes each time the album is opened or asks for other photos; the grid then starts at the top. */
    opening: Int = 0,
) {
    var choosingCover by remember(album.key, coverRevision) { mutableStateOf(false) }
    var reviewedCover by remember(album.key, coverRevision) { mutableStateOf<TimelineMedia?>(null) }
    var confirmCover by remember(album.key, coverRevision) { mutableStateOf(false) }
    val canSetCover = album.key is AlbumKey.Virtual && onSetCover != null
    val picking = canSetCover && choosingCover
    fun cancelCover() {
        if (!coverWorking) {
            if (confirmCover) { confirmCover = false; reviewedCover = null }
            else choosingCover = false
        }
    }
    if (canSetCover && confirmCover) AlertDialog(
        onDismissRequest = ::cancelCover,
        properties = DialogProperties(dismissOnBackPress = !coverWorking, dismissOnClickOutside = !coverWorking),
        title = { Text(stringResource(R.string.album_cover_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (reviewedCover == null) stringResource(R.string.album_cover_auto_confirm)
                    else stringResource(R.string.album_cover_confirm, reviewedCover?.displayName
                        ?: stringResource(if (reviewedCover?.kind == MediaKind.Video) R.string.album_video else R.string.album_photo)))
                if (coverFailed) Text(stringResource(R.string.album_cover_failed), Modifier.testTag("album-cover-error"))
            }
        },
        confirmButton = {
            TextButton(onClick = { if (!coverWorking) onSetCover?.invoke(reviewedCover) }, enabled = !coverWorking,
                modifier = Modifier.testTag("album-cover-save")) {
                Text(stringResource(if (coverWorking) R.string.album_rename_saving else R.string.album_rename_save))
            }
        },
        dismissButton = {
            TextButton(onClick = ::cancelCover, enabled = !coverWorking, modifier = Modifier.testTag("album-cover-confirm-cancel")) {
                Text(stringResource(R.string.album_rename_cancel))
            }
        },
    )
    BoxWithConstraints(modifier.fillMaxSize()) {
        // The pane's own width, not the window's: beside the albums panel the grid is narrower.
        val wide = maxWidth >= 600.dp
        val count = runCatching { SelectionReducer.count(selection, selectionQueryCount) }.getOrDefault(0)
        val header: @Composable (Dp) -> Unit = { edgePadding ->
            AlbumHeader(
                edgePadding = edgePadding,
                album = album,
                thumbnails = thumbnails,
                showTitle = showHeader,
                wide = wide,
                filter = filter,
                audio = audio,
                sort = sort,
                dates = dates,
                picking = picking,
                coverWorking = coverWorking,
                selectedCount = if (picking) 0L else count,
                onFilterChange = onFilterChange,
                onSortChange = onSortChange,
                onRenameAlbum = when (album.key) {
                    is AlbumKey.Virtual -> onRenameAlbum
                    is AlbumKey.Physical -> onRenameFolder
                },
                renameIsFolder = album.key is AlbumKey.Physical,
                onDeleteAlbum = onDeleteAlbum.takeIf { album.key is AlbumKey.Virtual && deleteAlbumLabel != null },
                deleteAlbumLabel = deleteAlbumLabel,
                onSlideshow = onSlideshow,
                onChooseCover = if (canSetCover) { { choosingCover = true } } else null,
                onAutomaticCover = { reviewedCover = null; confirmCover = true },
                onCancelCover = { if (!coverWorking) { choosingCover = false; reviewedCover = null; confirmCover = false } },
            )
        }
        val phase = albumPhase(album.availability != AlbumAvailability.VolumeUnavailable, loading, items.itemCount)
        val state = when (phase) {
            AlbumPhase.Unavailable -> Triple(
                R.string.album_volume_unavailable, R.string.album_volume_unavailable_body, R.string.album_volume_unavailable,
            )
            AlbumPhase.Empty -> emptyAlbumText(filter).let { (title, body) -> Triple(title, body, title) }
            else -> null
        }
        if (audio?.open == true && !picking) {
            audio.content(header)
            return@BoxWithConstraints
        }
        // The same place with and without photos, so that a filter only changes what is below.
        val edge = GallerySpacing.Lg
        val gridState = key(album.key, opening) { rememberLazyGridState() }
        // Where the grid was when a photo was opened. The screen changes width on its way to the viewer, which gathers
        // the photos in other rows and leaves the grid on another one.
        var left by rememberSaveable(album.key, opening) { mutableStateOf<IntArray?>(null) }
        LaunchedEffect(gridState, phase == AlbumPhase.Photos) {
            val place = left?.takeIf { phase == AlbumPhase.Photos } ?: return@LaunchedEffect
            snapshotFlow { gridState.layoutInfo.totalItemsCount }.first { it > place[0] }
            // After the grid has gone back to its own idea of the place, which is the one from the way out.
            repeat(2) { withFrameNanos {} }
            gridState.scrollToItem(place[0], place[1])
            // Kept until the grid is moved again: the screen is also rebuilt while it is still on its way out.
            snapshotFlow { gridState.isScrollInProgress }.first { it }
            left = null
        }
        val page = MaterialTheme.colorScheme.background
        ReturningHeader(
            grid = gridState.takeIf { phase == AlbumPhase.Photos },
            key = album.key to picking,
            header = { Box(Modifier.fillMaxWidth().background(page).testTag("album-header")) { header(edge) } },
            held = picking,
        ) { top ->
        if (phase == AlbumPhase.Loading) {
            AlbumSkeleton(album.itemCount, top)
        } else if (state != null) {
            // The known count, not the loaded items: an album that is still loading is not an empty one.
            val addPhotos = onAddPhotos?.takeIf { album.key is AlbumKey.Virtual && album.itemCount == 0L }
            GalleryNoticePage(Modifier.padding(top = top), spacing = 0.dp) {
                GalleryStateContent(
                    stringResource(state.first),
                    stringResource(if (addPhotos != null) R.string.album_empty_add_body else state.second),
                    stringResource(state.third),
                    Modifier,
                    action = addPhotos?.let { add ->
                        {
                            FilledTonalButton(onClick = add, modifier = Modifier.testTag("album-empty-add-photos")) {
                                Icon(GalleryIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.album_add_photos), Modifier.padding(start = GallerySpacing.Sm))
                            }
                        }
                    },
                    heroIcon = if (album.availability == AlbumAvailability.VolumeUnavailable) GalleryIcons.Warning else GalleryIcons.PhotoLibrary,
                )
            }
        } else {
            // The photos kept from the last visit give way to the ones just read without moving a grid at the top.
            StayAtNewest(gridState, items.itemSnapshotList, enabled = true)
            val places = remember { FolderGridPlaces() }
            val density = LocalDensity.current.density
            val gridDays = dates.rememberGridDays()
            val photoAt = { index: Int -> items.itemSnapshotList.getOrNull(index) }
            val dayActions = dates.takeIf { !picking }.rememberDayActions(
                selecting = count > 0,
                photoAt = photoAt,
                isSelected = { SelectionReducer.isSelected(selection, it.key) },
                onSelect = onMediaSelectionChange,
            )
            FolderGrid(
                gridState = gridState,
                densityState = rememberTimelineDensityState(),
                tileCount = items.itemCount,
                tag = "album-grid",
                places = places,
                narrowWhenFew = false,
                topPadding = top,
                scrollLabel = rememberAlbumScrollLabel(items, sort),
                bottomPadding = galleryBottomContentPadding(),
                gridModifier = if (picking || coverWorking) Modifier else Modifier.lazyGridDragSelection(
                    dragOutAvailable = LocalMediaDragOutProvider.current != null,
                    state = gridState,
                    itemAtIndex = { index -> items.itemSnapshotList.getOrNull(places.mediaAt(index)) },
                    itemKey = { it.key },
                    isSelected = { SelectionReducer.isSelected(selection, it.key) },
                    onSelectionChange = onMediaSelectionChange,
                ),
                overlay = { layout ->
                    val thumbnailSizePx = layout.cellSizePx(density)
                    RetainGridThumbnailViewport(
                        state = gridState,
                        loader = thumbnails,
                        columns = layout.columns,
                        itemCount = places.itemOf(items.itemCount - 1) + 1,
                        contentKey = items.itemSnapshotList,
                        itemAtIndex = { index ->
                            val media = items.itemSnapshotList.getOrNull(places.mediaAt(index)) ?: return@RetainGridThumbnailViewport null
                            ThumbnailPrefetchCandidate(
                                request = media.thumbnailRequest(thumbnailSizePx),
                                sourceWidth = media.width,
                                sourceHeight = media.height,
                                distanceFromViewportCenter = 0,
                            )
                        },
                    )
                },
            ) {
                val thumbnailSizePx = layout.cellSizePx(density)
                tiles(
                    items.itemCount,
                    key = { index ->
                        items.itemSnapshotList.getOrNull(index)?.key?.let { "${it.volumeName}:${it.mediaStoreId}" } ?: "pending:$index"
                    },
                    media = true,
                    days = gridDays,
                    dayActions = dayActions,
                ) { index ->
                    items[index]?.let { media ->
                        AlbumCell(
                            media,
                            thumbnails,
                            thumbnailSizePx,
                            selected = if (picking) reviewedCover?.key == media.key else SelectionReducer.isSelected(selection, media.key),
                            enabled = !coverWorking,
                            selecting = !picking && count > 0,
                            onClick = {
                                if (!coverWorking) {
                                    if (picking) { reviewedCover = media; confirmCover = true }
                                    else {
                                        left = intArrayOf(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
                                        onMediaClick(media)
                                    }
                                }
                            },
                            onLongClick = if (picking || coverWorking) null else { {
                                onMediaSelectionChange(
                                    media,
                                    !SelectionReducer.isSelected(selection, media.key),
                                )
                            } },
                        )
                    } ?: MediaGridTilePlaceholder()
                }
            }
        }
        }
    }
}

/** An album with nothing of the chosen kind is not an empty album. */
internal fun emptyAlbumText(filter: AlbumMediaFilter): Pair<Int, Int> =
    if (filter == AlbumMediaFilter.All) R.string.album_empty to R.string.album_empty_body
    else R.string.album_no_match to R.string.album_no_match_body

internal enum class AlbumPhase { Loading, Empty, Photos, Unavailable }

/** Empty is said only once the reading has ended with nothing. */
internal fun albumPhase(available: Boolean, loading: Boolean, count: Int): AlbumPhase = when {
    !available -> AlbumPhase.Unavailable
    loading -> AlbumPhase.Loading
    count == 0 -> AlbumPhase.Empty
    else -> AlbumPhase.Photos
}

/** As many places as the album has photos, up to a screenful. */
internal fun albumSkeletonTiles(itemCount: Long): Int = itemCount.coerceIn(0L, SkeletonTiles.toLong()).toInt()

private const val SkeletonTiles = 96

/** Below this the wait is not noticed, and places that come and go at once would be. */
private const val SkeletonDelayMillis = 150L

/** Still places where the tiles will be. */
@Composable
private fun AlbumSkeleton(itemCount: Long, topPadding: Dp) {
    var due by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SkeletonDelayMillis)
        due = true
    }
    val count = albumSkeletonTiles(itemCount)
    if (!due || count == 0) return
    FolderGrid(
        gridState = rememberLazyGridState(),
        densityState = rememberTimelineDensityState(),
        tileCount = count,
        tag = "album-skeleton",
        narrowWhenFew = false,
        pinches = false,
        topPadding = topPadding,
        bottomPadding = galleryBottomContentPadding(),
    ) {
        tiles(count, key = { "place:$it" }) { MediaGridTilePlaceholder() }
    }
}

/**
 * Everything above the photos: one toolbar with the media filter on the start side and sort plus
 * album actions on the end side. Rename and Delete live in the overflow menu so the destructive
 * action is never one stray tap away; on wide panes Choose cover is a tonal button.
 */
@Composable
private fun AlbumHeader(
    edgePadding: Dp,
    album: AlbumSummary,
    thumbnails: ThumbnailLoader,
    showTitle: Boolean,
    wide: Boolean,
    filter: AlbumMediaFilter,
    audio: AlbumAudio?,
    sort: AlbumSort,
    dates: GridDates?,
    picking: Boolean,
    coverWorking: Boolean,
    selectedCount: Long,
    onFilterChange: (AlbumMediaFilter) -> Unit,
    onSortChange: (AlbumSort) -> Unit,
    onRenameAlbum: (() -> Unit)?,
    renameIsFolder: Boolean,
    onDeleteAlbum: (() -> Unit)?,
    deleteAlbumLabel: String?,
    onSlideshow: (() -> Unit)?,
    onChooseCover: (() -> Unit)?,
    onAutomaticCover: () -> Unit,
    onCancelCover: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = edgePadding, vertical = GallerySpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
    ) {
        if (showTitle && wide) WideAlbumHeader(album, thumbnails)
        else if (showTitle) Text(
            album.name ?: stringResource(R.string.album_untitled),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        if (album.availability == AlbumAvailability.VolumeUnavailable) {
            Text(stringResource(R.string.album_volume_unavailable), color = MaterialTheme.colorScheme.error)
        }
        if (picking) {
            Text(stringResource(R.string.album_cover_hint), Modifier.testTag("album-cover-hint"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm, Alignment.End)) {
                TextButton(onClick = onCancelCover, enabled = !coverWorking, modifier = Modifier.testTag("album-cover-cancel")) {
                    Text(stringResource(R.string.album_rename_cancel))
                }
                FilledTonalButton(onClick = onAutomaticCover, enabled = !coverWorking, modifier = Modifier.testTag("album-cover-automatic")) {
                    Text(stringResource(R.string.album_cover_automatic))
                }
            }
        } else {
            AlbumToolbar(
                wide = wide,
                filter = filter,
                audio = audio,
                sort = sort,
                dates = dates,
                enabled = !coverWorking,
                onFilterChange = onFilterChange,
                onSortChange = onSortChange,
                onRenameAlbum = onRenameAlbum,
                renameIsFolder = renameIsFolder,
                onDeleteAlbum = onDeleteAlbum,
                deleteAlbumLabel = deleteAlbumLabel,
                onSlideshow = onSlideshow,
                onChooseCover = onChooseCover,
            )
        }
        if (selectedCount > 0) Text(
            pluralStringResource(R.plurals.album_selected_count, selectedCount.toInt(), selectedCount),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun AlbumToolbar(
    wide: Boolean,
    filter: AlbumMediaFilter,
    audio: AlbumAudio?,
    sort: AlbumSort,
    dates: GridDates?,
    enabled: Boolean,
    onFilterChange: (AlbumMediaFilter) -> Unit,
    onSortChange: (AlbumSort) -> Unit,
    onRenameAlbum: (() -> Unit)?,
    renameIsFolder: Boolean,
    onDeleteAlbum: (() -> Unit)?,
    deleteAlbumLabel: String?,
    onSlideshow: (() -> Unit)?,
    onChooseCover: (() -> Unit)?,
) {
    var sortExpanded by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) }
    val coverInMenu = onChooseCover != null && !wide
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val rowState = rememberLazyListState()
        // The chips may not fit: the chosen one must not stay cut off.
        val chosen = if (audio?.open == true) AlbumMediaFilter.entries.size else filter.ordinal
        // Clear of the faded edge too, which would make it look cut.
        val fade = with(LocalDensity.current) { 32.dp.roundToPx() }
        LaunchedEffect(chosen) {
            // Before the first frame nothing has a place yet.
            withFrameNanos {}
            val info = rowState.layoutInfo
            val chip = info.visibleItemsInfo.firstOrNull { it.index == chosen }
            if (chip == null) {
                rowState.scrollToItem(chosen)
            } else {
                val past = chip.offset + chip.size + fade - info.viewportEndOffset
                val before = chip.offset - fade - info.viewportStartOffset
                if (past > 0) rowState.animateScrollBy(past.toFloat())
                else if (before < 0) rowState.animateScrollBy(before.toFloat())
            }
        }
        LazyRow(Modifier.weight(1f).sidewaysFade(rowState), rowState, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
            items(AlbumMediaFilter.entries) { value ->
                FilterChip(
                    selected = filter == value && audio?.open != true,
                    enabled = enabled,
                    onClick = {
                        audio?.onOpenChange(false)
                        onFilterChange(value)
                    },
                    label = { Text(stringResource(value.label()), maxLines = 1) },
                )
            }
            if (audio != null) item {
                FilterChip(
                    selected = audio.open,
                    enabled = enabled,
                    onClick = { audio.onOpenChange(true) },
                    label = { Text(stringResource(R.string.album_audio), maxLines = 1) },
                    modifier = Modifier.testTag("album-filter-audio"),
                )
            }
        }
        if (wide && onChooseCover != null) {
            FilledTonalButton(
                onClick = onChooseCover,
                enabled = enabled,
                modifier = Modifier.padding(start = GallerySpacing.Sm).testTag("album-cover-choose"),
            ) {
                Text(stringResource(R.string.album_cover_action), maxLines = 1)
            }
        }
        val sortDescription = stringResource(R.string.album_sort_current, stringResource(sort.label()))
        Box {
            if (wide) {
                TextButton(onClick = { sortExpanded = true }, enabled = enabled, modifier = Modifier.testTag("album-sort")) {
                    Icon(GalleryIcons.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(sort.label()), maxLines = 1, modifier = Modifier.padding(start = GallerySpacing.Sm)
                        .semantics { contentDescription = sortDescription })
                }
            } else {
                IconButton(onClick = { sortExpanded = true }, enabled = enabled, modifier = Modifier.testTag("album-sort")) {
                    Icon(GalleryIcons.Sort, contentDescription = sortDescription)
                }
            }
            GalleryDropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                AlbumSort.entries.forEach { option ->
                    GalleryMenuItem(
                        text = stringResource(option.label()),
                        onClick = {
                            sortExpanded = false
                            // Random again shuffles again.
                            if (option != sort || option == AlbumSort.Random) onSortChange(option)
                        },
                        checked = option == sort,
                        radio = true,
                        testTag = "album-sort-${option.name}",
                    )
                }
            }
        }
        var choosingGroup by remember { mutableStateOf(false) }
        if (coverInMenu || dates != null || onSlideshow != null || onRenameAlbum != null || onDeleteAlbum != null) Box {
            dates?.let { PhotosGroupingMenu(choosingGroup, it.grouping, onDismiss = { choosingGroup = false }, it.onGroupingChange) }
            IconButton(onClick = { moreExpanded = true }, enabled = enabled, modifier = Modifier.testTag("album-more")) {
                Icon(GalleryIcons.More, contentDescription = stringResource(R.string.album_more_options))
            }
            GalleryDropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                onSlideshow?.let { slideshow ->
                    GalleryMenuItem(
                        text = stringResource(R.string.album_slideshow),
                        onClick = { moreExpanded = false; slideshow() },
                        icon = GalleryIcons.Play,
                        testTag = "album-slideshow",
                    )
                }
                // Only an order by date has something to divide the photos by.
                if (dates != null && (sort.order == MediaOrder.DateTaken || sort.order == MediaOrder.DateModified)) {
                    PhotosGroupingMenuItem { moreExpanded = false; choosingGroup = true }
                }
                if (coverInMenu) GalleryMenuItem(
                    text = stringResource(R.string.album_cover_action),
                    onClick = { moreExpanded = false; onChooseCover?.invoke() },
                    icon = GalleryIcons.Photo,
                    testTag = "album-cover-choose",
                )
                onRenameAlbum?.let { rename ->
                    GalleryMenuItem(
                        text = stringResource(if (renameIsFolder) R.string.album_rename_folder else R.string.album_rename),
                        onClick = { moreExpanded = false; rename() },
                        icon = GalleryIcons.Rename,
                        testTag = if (renameIsFolder) "album-rename-folder" else "album-rename",
                    )
                }
                MediaTileDetailsMenuItem(onDone = { moreExpanded = false })
                // Device folders are filesystem directories: only AlbumKey.Virtual albums may be deleted.
                if (onDeleteAlbum != null && deleteAlbumLabel != null) {
                    if (coverInMenu || onSlideshow != null || onRenameAlbum != null || LocalMediaTileDetailsChange.current != null) {
                        GalleryMenuDivider()
                    }
                    GalleryMenuItem(
                        text = deleteAlbumLabel,
                        onClick = { moreExpanded = false; onDeleteAlbum() },
                        icon = GalleryIcons.Trash,
                        destructive = true,
                        testTag = "album-delete",
                    )
                }
            }
        }
    }
}

@Composable
internal fun WideAlbumHeader(album: AlbumSummary, loader: ThumbnailLoader) {
    val colors = MaterialTheme.colorScheme
    val (bitmap, failed) = rememberCoverPicture(loader, album.cover)
    Surface(color = colors.surfaceContainerLow, contentColor = colors.onSurface, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(72.dp).clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ?: if (failed) BrokenMediaPlate(isVideo = false)
                    else Icon(GalleryIcons.Album, contentDescription = null, tint = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f)) {
                Text(album.name ?: stringResource(R.string.album_untitled), style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                if (album.availability != AlbumAvailability.VolumeUnavailable) {
                    Text(pluralStringResource(R.plurals.album_item_count, album.itemCount.toInt(), album.itemCount),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AlbumCell(
    media: TimelineMedia,
    loader: ThumbnailLoader,
    sizePx: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    enabled: Boolean = true,
    selecting: Boolean = false,
) {
    val (bitmap, failed) = rememberMediaTilePicture(loader, media.thumbnailRequest(sizePx))
    val isVideo = media.kind == MediaKind.Video
    val kindText = if (isVideo) {
        videoDurationDescription(media.durationMillis, media.detailsPending)
    } else {
        stringResource(R.string.album_photo)
    }
    val date = mediaTileDate(media.timelineSortMillis)
    val description = mediaTileDescription(
        base = listOfNotNull(kindText, media.displayName, date).joinToString(", "),
        isFavorite = media.isFavorite,
        displayName = media.displayName,
        isVideo = isVideo,
        failed = failed,
    )
    val press = rememberMediaTilePress()
    MediaGridTile(
        press = press,
        mediaKey = media.key,
        kind = media.kind,
        title = media.displayName ?: stringResource(if (isVideo) R.string.album_video else R.string.album_photo),
        displayName = media.displayName,
        isFavorite = media.isFavorite,
        durationMillis = media.durationMillis,
        bitmap = bitmap,
        failed = failed,
        sizePx = sizePx,
        modifier = Modifier
            .clearAndSetSemantics {
                contentDescription = description
                this.selected = selected
                if (enabled) this.onClick { onClick(); true }
                if (onLongClick != null && enabled) onLongClick {
                    onLongClick()
                    true
                }
            }
            .testTag("album-media-${media.key.volumeName}-${media.key.mediaStoreId}")
            .clickable(press.source, press.indication, enabled = enabled, onClick = onClick)
            .mediaDragOut(
                key = media.key,
                kind = media.kind,
                selected = selected,
                thumbnail = bitmap,
                enabled = enabled && !media.isTrashed && !media.isHiddenOverlay,
            ),
        supportingText = date,
        detailsPending = media.detailsPending,
        selected = selected,
        selecting = selecting,
    )
}

private fun TimelineMedia.thumbnailRequest(sizePx: Int) = ThumbnailRequest(
    mediaKey = key,
    generationModified = generationModified,
    widthPx = sizePx,
    heightPx = sizePx,
)

private fun AlbumMediaFilter.label() = when (this) {
    AlbumMediaFilter.All -> R.string.album_all
    AlbumMediaFilter.Images -> R.string.album_photos
    AlbumMediaFilter.Videos -> R.string.album_videos
}

private fun AlbumSort.label() = when (this) {
    AlbumSort.NewestFirst -> R.string.album_newest
    AlbumSort.OldestFirst -> R.string.album_oldest
    AlbumSort.NameAscending -> R.string.album_sort_name_ascending
    AlbumSort.NameDescending -> R.string.album_sort_name_descending
    AlbumSort.ModifiedNewest -> R.string.album_sort_modified_newest
    AlbumSort.ModifiedOldest -> R.string.album_sort_modified_oldest
    AlbumSort.NameExactAscending -> R.string.album_sort_name_exact_asc
    AlbumSort.NameExactDescending -> R.string.album_sort_name_exact_desc
    AlbumSort.PathAscending -> R.string.album_sort_folder_asc
    AlbumSort.PathDescending -> R.string.album_sort_folder_desc
    AlbumSort.Random -> R.string.album_sort_random
    AlbumSort.SizeAscending -> R.string.album_sort_size_ascending
    AlbumSort.SizeDescending -> R.string.album_sort_size_descending
}
