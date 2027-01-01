package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.designsystem.MediaTileWholeMenuItem
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import com.librestatic.lightforge.feature.folders.FolderListMenuItem
import com.librestatic.lightforge.feature.folders.FolderMediaRow
import com.librestatic.lightforge.feature.folders.FolderRowThumbnailPx
import com.librestatic.lightforge.feature.photos.TimelineRow
import com.librestatic.lightforge.core.designsystem.MediaTileClick
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.designsystem.GalleryAnimatedContent
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingState
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.LocalGalleryBottomOverlayPadding
import com.librestatic.lightforge.core.designsystem.LocalMediaDragOutProvider
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.photos.AdaptivePagedPhotosTimeline
import com.librestatic.lightforge.feature.photos.LocalPhotosTimelineLook
import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.feature.photos.PhotosGroupingMenu
import com.librestatic.lightforge.feature.photos.PhotosGroupingMenuItem
import com.librestatic.lightforge.feature.photos.PhotosSort
import com.librestatic.lightforge.feature.photos.R as PhotosR
import com.librestatic.lightforge.feature.photos.TimelineDensityState
import com.librestatic.lightforge.feature.photos.rememberTimelineDensityState

/**
 * Everything in an album as Photos shows what is on the device: the same timeline, filters, order and groups.
 */
@Composable
fun remoteLibraryView(
    state: RemoteLibraryState,
    /** Null while the first photos are being put in order. */
    timeline: RemoteTimeline?,
    entries: LazyPagingItems<TimelineEntry>?,
    thumbnailLoader: ThumbnailLoader,
    /** The name of the album. */
    title: String,
    serverName: String,
    view: RemoteLibraryView,
    /** The shared ones; `onRetry` searches again. */
    actions: RemoteFolderActions,
    refOf: (TimelineMedia) -> RemoteMediaRef?,
    gridState: LazyGridState = remember { LazyGridState() },
    densityState: TimelineDensityState = rememberTimelineDensityState(),
    selection: Set<RemoteMediaRef> = emptySet(),
    allowChanges: Boolean = false,
    onView: (RemoteLibraryView) -> Unit = {},
    onJump: (TimelineAnchor?) -> Unit = {},
    onSelectDay: (Long) -> Unit = {},
    notice: RemoteSearchNoticeState = remember(state.connectionId, state.root) { RemoteSearchNoticeState() },
    /** What something else already covers at the bottom; the notice goes above it. */
    bottomCover: Dp = 0.dp,
    /** Says whether saving had to stop. */
    pictures: RemotePictures? = null,
    smallPhotos: RemoteSmallPhotos? = null,
    /** The orders to choose from. */
    sorts: List<PhotosSort> = PhotosSort.entries,
    /** It is about all the servers and not about one. */
    together: Boolean = false,
    /** From the folder of the album to this one. */
    trail: List<RemotePath> = listOf(state.root),
    /** Every folder of the album, for the list on wide screens. */
    tree: RemoteTreeState? = null,
    treeState: LazyListState = rememberLazyListState(),
    list: RemoteFolderList = RemoteFolderList.Full,
    rootName: String = title,
    showHidden: Boolean = false,
    /** Only the files are used: there are no folders among them. */
    asList: RemoteListChoice = RemoteListChoice(),
): RemoteAlbumView {
    BackHandler(onBack = actions.onBack)
    var showLeftOut by rememberSaveable { mutableStateOf(false) }
    if (showLeftOut) LeftOutDialog(state) { showLeftOut = false }
    // Without any row the grid would lose the place where the person left it.
    val rowsReady by remember(entries, gridState) {
        derivedStateOf { entries != null && (entries.itemCount > 0 || Snapshot.withoutReadObservation { gridState.firstVisibleItemIndex } == 0) }
    }
    val filters = view.filters - PhotosFilter.Audio
    val count = if (filters.isNotEmpty() && timeline != null) timeline.size else state.media.size
    val rows = if (rowsReady && entries != null && timeline != null && timeline.size > 0) Rows(timeline, entries, gridState, densityState) else null
    val filteredOut = state.media.isNotEmpty() && timeline != null && timeline.size == 0 && filters.isNotEmpty()
    val order = view.sort.nearest(sorts)
    val place = Triple("files", state.connectionId, state.root)
    return RemoteAlbumView(
        key = place,
        header =
            RemoteAlbumHeader(
                title = title,
                subtitle = serverName,
                onBack = actions.onBack,
                refreshing = state.running,
                onRefresh = actions.onRetry,
                mode = RemoteAlbumMode.AllFiles.takeIf { actions.onMode != null },
                onMode = actions.onMode,
                trail = trail,
                onGoToFolder = actions.onGoToFolder,
                filters = filters,
                usable = (AlbumFilters - PhotosFilter.Audio).toSet(),
                onFilter = { onView(view.toggled(it)) },
                count = if (state.media.isEmpty()) "" else pluralStringResource(R.plurals.remote_albums_items, count, count),
                updatedAtMillis = state.updatedAtMillis,
                sort = order.asLabel(),
                sorts = sorts.map { it.asLabel() },
                onSort = { onView(view.copy(sort = sorts[it])) },
                menu = {
                    LibraryMenu(
                        view, state.media.isNotEmpty(), showHidden, actions, onView,
                        onShowLeftOut = ({ showLeftOut = true }).takeIf { state.leftOut.isNotEmpty() && !state.running }, together, asList.files,
                    )
                },
            ),
        ready = rows != null && rows.entries.itemCount > 0 || filteredOut || state.media.isEmpty() && (state.problem != null || !state.running),
        grid = gridState.takeIf { rows != null },
        folders = tree?.let { RemoteAlbumFolders(it, rootName, list, treeState, actions) },
        hasFolders = actions.onMode != null,
        pulls = selection.isEmpty(),
        overlay = { edge ->
            if (selection.isNotEmpty()) {
                SelectionActions(selection, allowChanges, actions, Modifier.align(Alignment.BottomCenter))
            } else {
                RemoteIndicators(edge, bottomCover, Modifier.align(Alignment.BottomStart)) {
                    if (pictures != null) RemoteSpaceStatus(pictures)
                    RemoteSearchStatus(state, serverName, notice, actions.onRetry, { showLeftOut = true }, smallPhotos)
                }
            }
        },
        // A lambda of its own for each place, or the one that is leaving would become the next one.
        body = key(place) {
            { top ->
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val widthDp = maxWidth.value.toInt()
                    val fill = Modifier.fillMaxSize().padding(top = top)
                    // Another order or filter is another list, with its own place.
                    val shown: Any = if (rows != null) gridState else if (filteredOut) "filtered" else "message"
                    GalleryAnimatedContent(shown, Modifier.fillMaxSize()) { target ->
                        // The list that is leaving keeps its own photos.
                        val held = remember { arrayOf(rows) }
                        if (target == shown) held[0] = rows
                        val kept = held[0]
                        when {
                            kept != null ->
                                CompositionLocalProvider(LocalPhotosTimelineLook provides LocalPhotosTimelineLook.current.copy(opensReady = true)) {
                                    Timeline(
                                        kept.timeline, kept.entries, thumbnailLoader, kept.gridState, kept.densityState, top, selection, actions, refOf, onJump, onSelectDay, pictures, widthDp, asList.files,
                                    )
                                }
                            target == "filtered" ->
                                GalleryEmptyState(
                                    title = stringResource(PhotosR.string.photos_filter_empty_title),
                                    body = stringResource(PhotosR.string.photos_filter_empty_body),
                                    actionLabel = stringResource(PhotosR.string.photos_filter_empty_action),
                                    onAction = { onView(view.toggled(PhotosFilter.All)) },
                                    modifier = fill,
                                )
                            // Being put in order: it takes an instant and a message would only flash.
                            state.media.isNotEmpty() -> Box(fill)
                            state.problem != null ->
                                GalleryErrorState(
                                    title = stringResource(R.string.remote_albums_all_failed),
                                    body = connectionProblemText(state.problem),
                                    retryLabel = stringResource(retryText(state.problem)),
                                    onRetry = actions.onRetry,
                                    modifier = fill,
                                )
                            state.running ->
                                GalleryLoadingState(
                                    title =
                                        if (state.folders == 0) stringResource(R.string.remote_albums_connecting, serverName)
                                        else stringResource(R.string.remote_albums_all_looking),
                                    body =
                                        if (state.folders == 0) stringResource(R.string.remote_albums_connecting_body)
                                        else pluralStringResource(R.plurals.remote_albums_all_so_far, state.folders, state.folders),
                                    modifier = fill,
                                )
                            else ->
                                GalleryEmptyState(
                                    title = stringResource(R.string.remote_albums_all_empty_title),
                                    body = stringResource(R.string.remote_albums_all_empty_body),
                                    modifier = fill,
                                )
                        }
                    }
                }
            }
        },
    )
}

/** One list of photos, with the place where it was left. */
private class Rows(
    val timeline: RemoteTimeline,
    val entries: LazyPagingItems<TimelineEntry>,
    val gridState: LazyGridState,
    val densityState: TimelineDensityState,
)

@Composable
private fun Timeline(
    timeline: RemoteTimeline,
    entries: LazyPagingItems<TimelineEntry>,
    thumbnailLoader: ThumbnailLoader,
    gridState: LazyGridState,
    densityState: TimelineDensityState,
    top: androidx.compose.ui.unit.Dp,
    selection: Set<RemoteMediaRef>,
    actions: RemoteFolderActions,
    refOf: (TimelineMedia) -> RemoteMediaRef?,
    onJump: (TimelineAnchor?) -> Unit,
    onSelectDay: (Long) -> Unit,
    pictures: RemotePictures?,
    widthDp: Int,
    asList: Boolean,
) {
    val tiles = LocalThumbnailTileSettings.current
    val look by rememberUpdatedState(actions.onLook)
    LaunchedEffect(gridState, entries) {
        snapshotFlow {
                val seen = gridState.layoutInfo.visibleItemsInfo
                Triple(seen.firstOrNull()?.key, seen.lastOrNull()?.key, entries.itemCount)
            }
            .collectLatest {
                // Not for what only goes by.
                delay(250)
                look(entries.itemSnapshotList.items.inView(gridState, refOf))
            }
    }
    remember(densityState) { densityState.follow(tiles.preferredColumns, widthDp) }
    val row = remember(asList, pictures, thumbnailLoader, refOf) {
        if (!asList) null
        else TimelineRow(FolderRowThumbnailPx) { media, selecting, selected, onLongClick, onClick ->
            val ref = refOf(media)
            Box(Modifier.padding(horizontal = 8.dp)) {
                if (ref != null && pictures != null) {
                    RemoteMediaRow(
                        ref, pictures, null, selected, selecting, enabled = true,
                        onClick = { if (it == MediaTileClick.Toggle) onLongClick() else onClick() },
                        onToggle = onLongClick,
                    )
                } else {
                    FolderMediaRow(media, thumbnailLoader, selecting, selected, onLongClick, onClick)
                }
            }
        }
    }
    val paused = if (pictures == null) false else pictures.paused.collectAsState().value
    // Moving pictures and dragging to other apps need files that are on the device.
    CompositionLocalProvider(
        LocalThumbnailTileSettings provides tiles.copy(animateMedia = false),
        LocalMediaDragOutProvider provides null,
        LocalPhotosTimelineLook provides LocalPhotosTimelineLook.current.copy(improving = true, waiting = paused),
        // The last photos can always be seen without the notice of the search over them.
        LocalGalleryBottomOverlayPadding provides galleryBottomContentPadding(80.dp),
    ) {
        AdaptivePagedPhotosTimeline(
            entries = entries,
            thumbnailLoader = thumbnailLoader,
            modifier = Modifier.fillMaxSize().testTag("remote-timeline"),
            state = gridState,
            densityState = densityState,
            onMediaClick = { media ->
                val ref = refOf(media)
                if (ref != null) if (selection.isEmpty()) actions.onOpenMedia(ref) else actions.onSelect(ref, ref !in selection)
            },
            onMediaSelectionChange = { media, on -> refOf(media)?.let { actions.onSelect(it, on) } },
            preferredColumns = tiles.preferredColumns,
            onDensityChange = actions.onColumns,
            cropThumbnails = tiles.cropToFill,
            isMediaSelected = { media -> selection.isNotEmpty() && refOf(media) in selection },
            scrubberIndex = timeline.index,
            onScrubberJump = onJump,
            selectionMode = selection.isNotEmpty(),
            onSelectAll = actions.onSelectAll,
            onClearSelection = actions.onClearSelection,
            onSelectDay = onSelectDay,
            topContentPadding = top,
            row = row,
        )
    }
}

/** The rows around the ones on screen are loaded, which is as far as this looks. */
private fun List<TimelineEntry>.inView(gridState: LazyGridState, refOf: (TimelineMedia) -> RemoteMediaRef?): RemoteInView {
    val seen = gridState.layoutInfo.visibleItemsInfo
    val keys = seen.mapTo(HashSet()) { it.key }
    val shown = mapNotNull { entry -> (entry as? TimelineEntry.Media)?.let { media -> refOf(media.value)?.let { it to (media.stableKey in keys) } } }
    val columns = seen.groupBy { it.offset.y }.values.maxOfOrNull { it.size } ?: 1
    return RemoteInView.of(shown.map { it.first }, shown.indexOfFirst { it.second }, shown.indexOfLast { it.second }, columns)
}

@Composable
internal fun LeftOutDialog(state: RemoteLibraryState, onClose: () -> Unit) {
    val shown = state.leftOut.sortedBy { it.reason == RemoteLeftOut.Reason.System }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.remote_albums_all_left_out_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(shown.take(MaxListed), key = { it.path.toString() }) {
                    Column {
                        Text(it.path.toString(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(it.reason.text()), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                val more = shown.size - MaxListed
                if (more > 0) item { Text(pluralStringResource(R.plurals.remote_albums_and_more, more, more)) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.remote_albums_close)) } },
    )
}

private const val MaxListed = 200

private fun RemoteLeftOut.Reason.text() =
    when (this) {
        RemoteLeftOut.Reason.TooManyFiles -> R.string.remote_albums_all_too_many
        RemoteLeftOut.Reason.NotAllowed -> R.string.remote_albums_all_not_allowed
        RemoteLeftOut.Reason.Failed -> R.string.remote_albums_all_not_read
        RemoteLeftOut.Reason.System -> R.string.remote_albums_all_system_folder
        RemoteLeftOut.Reason.Link -> R.string.remote_albums_all_link
    }

@Composable
private fun LibraryMenu(
    view: RemoteLibraryView,
    any: Boolean,
    showHidden: Boolean,
    actions: RemoteFolderActions,
    onView: (RemoteLibraryView) -> Unit,
    /** Null when nothing is missing. */
    onShowLeftOut: (() -> Unit)?,
    /** It is about several servers. */
    together: Boolean,
    asList: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    var grouping by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("remote-library-menu")) {
            Icon(GalleryIcons.More, stringResource(R.string.remote_albums_more))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (any) {
                PhotosGroupingMenuItem {
                    open = false
                    grouping = true
                }
                GalleryMenuItem(
                    text = stringResource(R.string.remote_albums_select_all),
                    icon = GalleryIcons.SelectAll,
                    onClick = {
                        open = false
                        actions.onSelectAll()
                    },
                )
            }
            actions.onFilesAsList?.let { FolderListMenuItem(files = true, asList, it, onDone = { open = false }) }
            if (!asList) MediaTileWholeMenuItem(onDone = { open = false })
            actions.onTogether?.let {
                GalleryMenuItem(
                    text = stringResource(R.string.remote_together_open),
                    icon = GalleryIcons.Collections,
                    testTag = "remote-together",
                    onClick = {
                        open = false
                        it()
                    },
                )
            }
            actions.onShowHidden?.let {
                GalleryMenuItem(
                    text = stringResource(R.string.remote_hidden_show),
                    icon = GalleryIcons.Visibility,
                    checked = showHidden,
                    onClick = {
                        open = false
                        it(!showHidden)
                    },
                )
            }
            onShowLeftOut?.let {
                GalleryMenuItem(
                    text = stringResource(R.string.remote_albums_all_left_out_title),
                    icon = GalleryIcons.Info,
                    onClick = {
                        open = false
                        it()
                    },
                )
            }
            GalleryMenuDivider()
            actions.onStatistics?.let {
                GalleryMenuItem(
                    text = stringResource(R.string.remote_statistics),
                    icon = GalleryIcons.Speed,
                    onClick = {
                        open = false
                        it()
                    },
                )
            }
            GalleryMenuItem(
                text = stringResource(if (together) R.string.remote_together_settings else R.string.remote_albums_server_settings),
                icon = GalleryIcons.Settings,
                onClick = {
                    open = false
                    actions.onServerSettings()
                },
            )
        }
        PhotosGroupingMenu(grouping, view.grouping, onDismiss = { grouping = false }) { onView(view.copy(grouping = it)) }
    }
}
