package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.designsystem.MediaTileWholeMenuItem
import com.librestatic.lightforge.core.designsystem.mediaTileShape
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.videoLengthPadding
import com.librestatic.lightforge.core.designsystem.wholePictureRatio
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.librestatic.lightforge.feature.folders.FolderListMenuItem
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.librestatic.lightforge.core.designsystem.R as DesignR
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import com.librestatic.lightforge.core.designsystem.AudioGridTile
import com.librestatic.lightforge.core.designsystem.fadingHorizontalScroll
import com.librestatic.lightforge.core.designsystem.GalleryScrims
import com.librestatic.lightforge.core.designsystem.GalleryChoice
import com.librestatic.lightforge.core.designsystem.GalleryConnectedChoice
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import com.librestatic.lightforge.feature.photos.R as PhotosR
import com.librestatic.lightforge.feature.photos.newTimelineDensityState
import com.librestatic.lightforge.feature.photos.TimelineDensityState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.librestatic.lightforge.feature.photos.rememberGridScrollLabels
import com.librestatic.lightforge.feature.photos.GridScrollLabels
import com.librestatic.lightforge.feature.photos.FolderGridPlaces
import com.librestatic.lightforge.feature.photos.FolderGrid
import com.librestatic.lightforge.feature.photos.GridDayActions
import com.librestatic.lightforge.feature.photos.GridDays
import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.PhotosGroupingMenu
import com.librestatic.lightforge.feature.photos.PhotosGroupingMenuItem
import com.librestatic.lightforge.feature.photos.PhotosSort
import androidx.compose.runtime.key
import com.librestatic.lightforge.core.designsystem.GalleryAnimatedContent
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingState
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GallerySelectionAction
import com.librestatic.lightforge.core.designsystem.GallerySelectionBar
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaSelectionAffordance
import com.librestatic.lightforge.core.designsystem.MediaSelectionOverlay
import com.librestatic.lightforge.core.designsystem.MediaTileClick
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.VideoDurationBadge
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.lazyGridDragSelection
import com.librestatic.lightforge.core.designsystem.mediaTileClick
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.designsystem.mediaTileInput
import com.librestatic.lightforge.core.designsystem.mediaTileSemantics
import com.librestatic.lightforge.core.designsystem.selectionRange
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState

/** What the folder screen can ask for. A null action is not offered. */
class RemoteFolderActions(
    val onBack: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenFolder: (RemotePath) -> Unit = {},
    /** To another folder of the album, from the list beside the photos or the way up, seen in the same way as this one. */
    val onGoToFolder: (RemotePath) -> Unit = onOpenFolder,
    val onOpenMedia: (RemoteMediaRef) -> Unit = {},
    /** An audio file, and the ones around it in the order they are seen. */
    val onOpenSound: (RemoteMediaRef, List<RemoteMediaRef>) -> Unit = { _, _ -> },
    val onSelect: (RemoteMediaRef, Boolean) -> Unit = { _, _ -> },
    /** The ones of a date at once. */
    val onSelectMany: (List<RemoteMediaRef>, Boolean) -> Unit = { refs, on -> refs.forEach { onSelect(it, on) } },
    /** The dates that the photos are divided by; null where that cannot be chosen. */
    val onGrouping: ((PhotosGrouping) -> Unit)? = null,
    val onSelectAll: () -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onFilter: (PhotosFilter) -> Unit = {},
    val onSort: (RemoteMediaSort) -> Unit = {},
    val onUpload: () -> Unit = {},
    val onNewFolder: () -> Unit = {},
    val onRenameFolder: () -> Unit = {},
    val onDeleteFolder: () -> Unit = {},
    val onRenameAlbum: (() -> Unit)? = null,
    val onRemoveAlbum: (() -> Unit)? = null,
    val onAddAlbum: (() -> Unit)? = null,
    val onServerSettings: () -> Unit = {},
    val onStatistics: (() -> Unit)? = null,
    val onDownload: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onMove: () -> Unit = {},
    val onRename: () -> Unit = {},
    val onDelete: () -> Unit = {},
    /** Another way to see the open folder. */
    val onMode: ((RemoteAlbumMode) -> Unit)? = null,
    /** This album together with the others of its server; null when it is the only one. */
    val onTogether: (() -> Unit)? = null,
    /** What can be done with these folders of the album; null where folders are not selected. */
    val folderEntries: ((List<RemotePath>) -> List<RemoteFolderEntry>)? = null,
    /** A link opens only when it leads to a place in the album. */
    val onOpenLink: (RemotePath) -> Unit = {},
    val onToggleFolder: (RemotePath) -> Unit = {},
    val onFolderList: (RemoteFolderList) -> Unit = {},
    /** The empty folders inside this one, which are left out. */
    val onShowEmpty: () -> Unit = {},
    val onShowHidden: ((Boolean) -> Unit)? = null,
    /** Whether the folders have their own part above the photos or are the first tiles among them. */
    val onSeparate: ((Boolean) -> Unit)? = null,
    /** What is in front of the person once the list is still. */
    val onLook: (RemoteInView) -> Unit = {},
    /** The number of columns chosen with two fingers. */
    val onColumns: (Int) -> Unit = {},
    /** Folders or files as a list instead of a grid; null where that cannot be chosen. */
    val onFoldersAsList: ((Boolean) -> Unit)? = null,
    val onFilesAsList: ((Boolean) -> Unit)? = null,
    /** Part of the bar of what is selected, for as long as it is there. */
    val whileSelecting: @Composable () -> Unit = {},
)

/** One folder of an album, for a [RemoteAlbumFrame]. */
@Composable
fun remoteFolderView(
    state: RemoteFolderState,
    title: String,
    serverName: String,
    /** From the folder of the album to the open one. */
    trail: List<RemotePath>,
    pictures: RemotePictures,
    actions: RemoteFolderActions,
    filters: Set<PhotosFilter> = emptySet(),
    grouping: PhotosGrouping = PhotosGrouping.Day,
    sort: RemoteMediaSort = RemoteMediaSort.Newest,
    selection: Set<RemoteMediaRef> = emptySet(),
    loadAhead: RemoteLoadAheadState? = null,
    allowChanges: Boolean = false,
    gridState: LazyGridState = remember(state.connectionId, state.path) { LazyGridState() },
    /** Whether every folder is listed and not only the first ones. Part of the place, like [gridState]. */
    allFolders: MutableState<Boolean> = remember(state.connectionId, state.path) { mutableStateOf(false) },
    notice: RemoteSearchNoticeState = remember(state.connectionId, state.path) { RemoteSearchNoticeState() },
    /** What something else already covers at the bottom; the notice of the thumbnails goes above it. */
    bottomCover: Dp = 0.dp,
    view: RemoteFolderView = RemoteFolderView(),
    /** Every folder of the album, for the list on wide screens; null where there is no album. */
    tree: RemoteTreeState? = null,
    treeState: LazyListState = rememberLazyListState(),
    rootName: String = title,
    showHidden: Boolean = false,
    /** Belongs to the same place as [gridState]. */
    densityState: TimelineDensityState = remember(state.connectionId, state.path) { newTimelineDensityState() },
    smallPhotos: RemoteSmallPhotos? = null,
    /** The orders to choose from. When [sort] is not one of them, the closest one is used. */
    sorts: List<RemoteMediaSort> = RemoteMediaSort.entries,
    taken: RemoteTaken = RemoteTaken.Unread,
    /** Whether files that are neither photo nor video stay in sight. */
    keepOtherFiles: Boolean = false,
    /** The names of the folders in this one that are left out because nothing is in them; null while that is not known. */
    empty: Set<String>? = emptySet(),
    asList: RemoteListChoice = RemoteListChoice(),
): RemoteAlbumView {
    val folderSelection = remember(state.connectionId, state.path) { mutableStateOf<Set<RemotePath>>(emptySet()) }
    val order = FolderOrder(sort.nearest(sorts), sorts, taken)
    BackHandler { if (folderSelection.value.isEmpty()) actions.onBack() else folderSelection.value = emptySet() }
    val content = state.content
    val looking = (state.loading || state.checking) && state.problem == null
    val shuffle by RemoteShuffle.seed.collectAsState()
    // The answer is saved and takes an instant. Without it they would show and then leave.
    val waits = key(state.connectionId, state.path) { rememberWaits(content?.folders?.isNotEmpty() == true && empty == null) }
    val media =
        key(state.connectionId, state.path) {
            if (content == null) null
            else {
                val places = remember(content, looking, keepOtherFiles) { content.places(state.connectionId, state.path, looking, keepOtherFiles) }
                // While they arrive in no order there is no date to put over them.
                val dates = grouping.takeIf { state.arriving?.inOrder != false }
                rememberShownMedia(content, places, filters, order.sort, shuffle, taken, state.sorted, dates)
            }
        }
    // Always before the photos, in the same order.
    val out = key(state.connectionId, state.path) { rememberLeftOut(empty, gridState) } - folderSelection.value.map { it.name }.toSet()
    val shownFolders = remember(content, out) { content?.folders.orEmpty().filter { it.name !in out } }
    val hidden = content?.let { it.folders.size - shownFolders.size } ?: 0
    val cards =
        remember(shownFolders, content, order.sort, shuffle) { content?.let { (shownFolders + it.links).foldersInOrder(order.sort) }.orEmpty() }
    val folders = if (view.separate && content?.hasFiles == true) 0 else cards.size
    val count = media?.size ?: 0
    val place = Triple("folder", state.connectionId, state.path)
    return RemoteAlbumView(
        key = place,
        header =
            RemoteAlbumHeader(
                title = title,
                subtitle = serverName,
                onBack = actions.onBack,
                refreshing = state.loading,
                onRefresh = actions.onRetry,
                mode = RemoteAlbumMode.Folders,
                onMode = actions.onMode,
                trail = trail,
                onGoToFolder = actions.onGoToFolder,
                filters = filters,
                usable = AlbumFilters.toSet(),
                onFilter = actions.onFilter,
                count =
                    if (content == null || waits) ""
                    else listOfNotNull(
                        if (folders > 0) pluralStringResource(R.plurals.remote_view_folders, folders, folders) else null,
                        if (count > 0 || folders == 0) pluralStringResource(R.plurals.remote_albums_items, count, count) else null,
                    ).joinToString(" · "),
                updatedAtMillis = content?.readAtMillis ?: 0,
                sort = order.sort.asLabel(),
                sorts = order.offered.map { it.asLabel() },
                onSort = { actions.onSort(order.offered[it]) },
                menu = { FolderMenu(state, trail, allowChanges, view.separate, showHidden, grouping, asList, actions) },
            ),
        ready = content != null && !waits || state.problem != null,
        grid = gridState.takeIf { content != null && !waits },
        folders = tree?.let { RemoteAlbumFolders(it, rootName, view.list, treeState, actions) },
        hasFolders = true,
        pulls = selection.isEmpty() && content != null,
        overlay = {
            if (selection.isNotEmpty()) {
                SelectionActions(selection, allowChanges, actions, Modifier.align(Alignment.BottomCenter))
            } else if (folderSelection.value.isNotEmpty()) {
                FolderSelectionActions(
                    folderSelection.value, actions,
                    onClear = { folderSelection.value = emptySet() },
                    onSelectAll = { folderSelection.value = shownFolders.mapTo(LinkedHashSet()) { state.path.child(it.name) } },
                    Modifier.align(Alignment.BottomCenter),
                )
            } else if (content != null) {
                RemoteIndicators(16.dp, bottomCover, Modifier.align(Alignment.BottomStart)) {
                    RemoteSpaceStatus(pictures)
                    RemoteFolderStatus(state, serverName, loadAhead, notice, smallPhotos)
                }
            }
        },
        // A lambda of its own for each place, or the one that is leaving would become the next one.
        body = key(place) {
            { top ->
                if (waits) {
                    // Only the header, which is already there.
                    Box(Modifier.fillMaxSize())
                } else if (content != null && media != null) {
                    RemoteGrid(
                        state, content, media, cards, hidden, looking, pictures, actions, filters, order, selection, view.separate,
                        trail.first(), gridState, allFolders, densityState, folderSelection, top, asList,
                    )
                } else {
                    FolderMessage(state, trail, serverName, actions, Modifier.fillMaxSize().padding(top = top))
                }
            }
        },
    )
}

/**
 * The photos of a grid, equal only to itself. Two readings of a folder give equal lists, and while an older one is
 * remembered somewhere, each frame would compare them photo by photo: with 20,000 that is most of the frame.
 */
internal class ShownMedia(
    private val list: List<RemoteMediaRef>,
    /** Only in an order of dates. */
    val days: GridDays? = null,
) : List<RemoteMediaRef> by list

/** In place of a folder that is not here yet, or that could not be opened. */
@Composable
private fun FolderMessage(state: RemoteFolderState, trail: List<RemotePath>, serverName: String, actions: RemoteFolderActions, modifier: Modifier) {
    val above = state.path.parent?.takeIf { state.problem == RemoteProblem.NotFound && trail.size > 1 }
    Box(modifier) {
        if (state.problem != null) {
            GalleryErrorState(
                title = stringResource(R.string.remote_albums_open_failed),
                body = connectionProblemText(state.problem),
                retryLabel = stringResource(retryText(state.problem)),
                onRetry = actions.onRetry,
                otherLabel = above?.let { stringResource(R.string.remote_albums_folder_up) },
                onOther = above?.let { { actions.onOpenFolder(it) } },
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            GalleryLoadingState(
                title =
                    if (state.connecting) stringResource(R.string.remote_albums_connecting, serverName)
                    else stringResource(R.string.remote_view_opening),
                body = stringResource(R.string.remote_albums_connecting_body),
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun FolderMenu(
    state: RemoteFolderState,
    trail: List<RemotePath>,
    allowChanges: Boolean,
    separate: Boolean,
    showHidden: Boolean,
    grouping: PhotosGrouping,
    asList: RemoteListChoice,
    actions: RemoteFolderActions,
) {
    var open by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val insideAlbum = trail.size > 1
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("remote-folder-menu")) {
            Icon(GalleryIcons.More, stringResource(R.string.remote_albums_more))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun entry(text: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, destructive: Boolean = false, onClick: () -> Unit) =
                GalleryMenuItem(
                    text = stringResource(text),
                    icon = icon,
                    destructive = destructive,
                    onClick = {
                        open = false
                        onClick()
                    },
                )
            if (state.content != null) entry(R.string.remote_albums_upload, GalleryIcons.Upload, onClick = actions.onUpload)
            actions.onTogether?.let { entry(R.string.remote_together_open, GalleryIcons.Collections, onClick = it) }
            if (actions.onGrouping != null) {
                PhotosGroupingMenuItem {
                    open = false
                    choosing = true
                }
            }
            actions.onFoldersAsList?.let { FolderListMenuItem(files = false, asList.folders, it, onDone = { open = false }) }
            actions.onFilesAsList?.let { FolderListMenuItem(files = true, asList.files, it, onDone = { open = false }) }
            // A list shows every picture cut to a small square.
            if (!asList.files) MediaTileWholeMenuItem(onDone = { open = false })
            actions.onSeparate?.let { onSeparate ->
                GalleryMenuItem(
                    text = stringResource(R.string.remote_view_separate),
                    icon = GalleryIcons.Folder,
                    checked = separate,
                    testTag = "remote-menu-separate",
                    onClick = {
                        open = false
                        onSeparate(!separate)
                    },
                )
            }
            actions.onShowHidden?.let { onShowHidden ->
                GalleryMenuItem(
                    text = stringResource(R.string.remote_hidden_show),
                    icon = GalleryIcons.Visibility,
                    checked = showHidden,
                    testTag = "remote-menu-hidden",
                    onClick = {
                        open = false
                        onShowHidden(!showHidden)
                    },
                )
            }
            if (state.content?.hasFiles == true) {
                entry(R.string.remote_albums_select_all, GalleryIcons.SelectAll, onClick = actions.onSelectAll)
            }
            if (allowChanges && state.content != null) {
                entry(R.string.remote_albums_new_folder, GalleryIcons.CreateNewFolder, onClick = actions.onNewFolder)
                if (insideAlbum) {
                    entry(R.string.remote_albums_rename_folder, GalleryIcons.Rename, onClick = actions.onRenameFolder)
                    entry(R.string.remote_albums_delete_folder, GalleryIcons.Trash, destructive = true, onClick = actions.onDeleteFolder)
                }
            }
            GalleryMenuDivider()
            actions.onAddAlbum?.let { entry(R.string.remote_albums_add_as_album, GalleryIcons.Collections, onClick = it) }
            actions.onRenameAlbum?.let { entry(R.string.remote_albums_rename_album, GalleryIcons.Edit, onClick = it) }
            actions.onRemoveAlbum?.let { entry(R.string.remote_albums_remove_album, GalleryIcons.Close, onClick = it) }
            actions.onStatistics?.let { entry(R.string.remote_statistics, GalleryIcons.Speed, onClick = it) }
            entry(R.string.remote_albums_server_settings, GalleryIcons.Settings, onClick = actions.onServerSettings)
        }
        PhotosGroupingMenu(choosing, grouping, onDismiss = { choosing = false }) { actions.onGrouping?.invoke(it) }
    }
}

/** What can be done with a folder of the album without opening it. */
class RemoteFolderEntry(
    @androidx.annotation.StringRes val text: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/** What a folder shows under [filters], in no order yet. The [places] of files not known yet are in no kind. */
internal fun RemoteFolder.filesToShow(places: List<RemoteMediaRef>, filters: Set<PhotosFilter>): List<RemoteMediaRef> {
    if (filters.isNotEmpty()) return media
    val files =
        when {
            sounds.isEmpty() -> media
            media is RemoteMediaRows -> media.with(sounds)
            else -> media + sounds
        }
    return if (places.isEmpty()) files else files + places
}

/**
 * The photos in order. The first time at once, because the grid needs them to go back to its place; from then on apart
 * from the screen, where a hundred thousand names would stop it.
 */
@Composable
private fun rememberShownMedia(
    content: RemoteFolder,
    places: List<RemoteMediaRef>,
    filters: Set<PhotosFilter>,
    sort: RemoteMediaSort,
    shuffle: Any?,
    taken: RemoteTaken,
    sorted: RemoteMediaSort?,
    /** Null for no dates. */
    grouping: PhotosGrouping?,
): ShownMedia {
    val order = listOf(ByIdentity(content.media), ByIdentity(content.sounds), places, filters, sort, shuffle, ByIdentity(taken), sorted, grouping)
    fun dated(list: List<RemoteMediaRef>): ShownMedia {
        val days =
            when (sort) {
                RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest -> grouping?.let { GridDays.of(list.size, it) { at -> taken.of(list[at]) } }
                RemoteMediaSort.Newest, RemoteMediaSort.Oldest -> grouping?.let { GridDays.of(list.size, it) { at -> list[at].modifiedMillis } }
                else -> null
            }
        return ShownMedia(list, days)
    }
    fun make(): ShownMedia {
        // Audio shows with everything, and alone when it is chosen; no other kind has it.
        if (PhotosFilter.Audio in filters) return dated(visibleMedia(content.sounds, emptySet(), sort, taken, sorted = null))
        // What is not known yet is in none of the kinds.
        val all = content.filesToShow(places, filters)
        return dated(visibleMedia(all, filters, sort, taken, sorted.takeIf { all === content.media }))
    }
    val held = remember { mutableStateOf(order to make()) }
    if (held.value.first != order && content.media.size + content.sounds.size <= SortedAtOnce) held.value = order to make()
    LaunchedEffect(order) {
        if (held.value.first != order) held.value = order to withContext(Dispatchers.Default) { make() }
    }
    return held.value.second
}

private class ByIdentity(private val value: Any) {
    override fun equals(other: Any?) = other is ByIdentity && other.value === value

    override fun hashCode() = System.identityHashCode(value)
}

private const val SortedAtOnce = 2_000

@Composable
private fun RemoteGrid(
    state: RemoteFolderState,
    content: RemoteFolder,
    /** All of them; an order that nobody chose waits until the grid is still. */
    latest: ShownMedia,
    cards: List<RemoteItem>,
    /** How many folders are not among [cards] because nothing is in them. */
    hidden: Int,
    looking: Boolean,
    pictures: RemotePictures,
    actions: RemoteFolderActions,
    filters: Set<PhotosFilter>,
    order: FolderOrder,
    selection: Set<RemoteMediaRef>,
    separate: Boolean,
    /** The folder of the album. */
    root: RemotePath,
    gridState: LazyGridState,
    allFoldersState: MutableState<Boolean>,
    densityState: TimelineDensityState,
    folderSelection: MutableState<Set<RemotePath>>,
    /** Room for the header. */
    top: Dp,
    asList: RemoteListChoice,
) {
    val sort = order.sort
    val tiles = if (separate) emptyList() else cards
    var allFolders by allFoldersState
    var chosen by folderSelection
    val grid = remember { FolderGridPlaces() }
    val shuffle by RemoteShuffle.seed.collectAsState()
    val media = rememberInPlace(latest, listOf(sort, filters, shuffle), gridState, grid)
    var lastClicked by remember(media) { mutableStateOf(-1) }
    // Tiles without a picture try again once the server answered.
    val generation = content.readAtMillis
    val labels = rememberGridScrollLabels()
    // The grid keeps its place when a row appears above it, which would leave these two out of sight.
    LaunchedEffect(state.problem != null) {
        if (gridState.firstVisibleItemIndex <= 2 && gridState.firstVisibleItemScrollOffset == 0) gridState.requestScrollToItem(0)
    }
    val busy = selection.isNotEmpty() || chosen.isNotEmpty()
    FolderGrid(
        gridState = gridState,
        densityState = densityState,
        tileCount = media.size + tiles.size,
        tag = "remote-grid",
        places = grid,
        onColumns = actions.onColumns,
        // Only a grid has columns.
        pinches = !(asList.files && (asList.folders || tiles.isEmpty())),
        onPinchOpen = { index ->
            val ref = media.getOrNull(index)?.takeIf { !busy && it.opens }
            if (ref != null) actions.onOpenMedia(ref)
            ref != null
        },
        gridModifier =
            Modifier.lazyGridDragSelection(
                state = gridState,
                itemAtIndex = { index -> media.getOrNull(grid.mediaAt(index))?.takeIf { it.isMedia && chosen.isEmpty() } },
                itemKey = { it.key },
                isSelected = { it in selection },
                onSelectionChange = actions.onSelect,
            ),
        onSeen = { first, last, columns -> actions.onLook(RemoteInView.of(media, first, last, if (asList.files) 1 else columns).onlyMedia()) },
        scrollLabel = { index -> sort.scrollLabel(labels, order.taken, tiles.getOrNull(index), media.getOrNull(index - tiles.size)) },
        topPadding = top,
        // The last photos can always be seen without the notice of the thumbnails over them.
        bottomPadding = galleryBottomContentPadding(if (busy) 112.dp else 80.dp),
        overlay = {
            if (media.isEmpty() && content.sounds.isEmpty() && content.media.isEmpty() && content.folders.isEmpty() && content.links.isEmpty()) {
                GalleryEmptyState(
                    title = stringResource(R.string.remote_albums_empty_title),
                    body = stringResource(R.string.remote_albums_empty_body),
                    actionLabel = stringResource(R.string.remote_albums_upload),
                    onAction = actions.onUpload,
                    modifier = Modifier.align(Alignment.Center).padding(top = top),
                )
            }
        },
    ) {
        fun folders(shown: List<RemoteItem>) {
            val folder: @Composable LazyGridItemScope.(Int) -> Unit = folder@{ index ->
                val folder = shown[index]
                val path = state.path.child(folder.name)
                val previews = rememberFolderPreviews(folder.link, state.connectionId, root, path, pictures, generation)
                if (asList.folders) {
                    Box(inset.padding(bottom = ListRowGap)) {
                        RemoteFolderRow(
                            folder.name, folder.link, state.connectionId, path, pictures, generation,
                            enabled = selection.isEmpty() && !(folder.link && chosen.isNotEmpty()), onClick = { actions.onOpenFolder(path) },
                            previews = previews,
                            facts = rememberFolderFacts(folder.link, state.connectionId, path, pictures, again = previews),
                            selected = path in chosen,
                            selecting = chosen.isNotEmpty(),
                            onSelect = ({ chosen = if (path in chosen) chosen - path else chosen + path }).takeIf { actions.folderEntries != null && !folder.link },
                        )
                    }
                    return@folder
                }
                val details = LocalThumbnailTileSettings.current.showDetails
                RemoteFolderTile(
                    folder.name, folder.link, state.connectionId, path, pictures, generation,
                    enabled = selection.isEmpty() && !(folder.link && chosen.isNotEmpty()), onClick = { actions.onOpenFolder(path) },
                    previews = previews,
                    facts = if (details) rememberFolderFacts(folder.link, state.connectionId, path, pictures, again = previews) else null,
                    selected = path in chosen,
                    selecting = chosen.isNotEmpty(),
                    onSelect = ({ chosen = if (path in chosen) chosen - path else chosen + path }).takeIf { actions.folderEntries != null && !folder.link },
                )
            }
            val key = { index: Int -> "folder-tile-" + shown[index].name }
            if (asList.folders) rows(shown.size, key, content = folder) else tiles(shown.size, key, content = folder)
        }
        if (state.problem != null) {
            line("problem") { ProblemBanner(state.problem, stringResource(R.string.remote_albums_saved_only), actions.onRetry, inset) }
        }
        if (separate && cards.isNotEmpty()) {
            val few = columns * 2
            line("folders-title") { SectionTitle(stringResource(R.string.remote_albums_subfolders), inset) }
            folders(if (allFolders) cards else cards.take(few))
            if (cards.size > few) {
                line("folders-more") {
                    TextButton(onClick = { allFolders = !allFolders }, modifier = inset) {
                        Text(
                            if (allFolders) stringResource(R.string.remote_albums_fewer_folders)
                            else pluralStringResource(R.plurals.remote_albums_all_folders, cards.size, cards.size)
                        )
                    }
                }
            }
        }
        state.arriving?.let { arriving ->
            line("arriving") {
                Text(
                    pluralStringResource(if (arriving.inOrder) R.plurals.remote_folder_arriving else R.plurals.remote_folder_arriving_unsorted, arriving.files, arriving.files),
                    inset.padding(vertical = 8.dp).testTag("remote-arriving"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (content.truncated) {
            line("truncated") {
                Text(
                    stringResource(R.string.remote_albums_truncated),
                    inset.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        folders(tiles)
        // Under what is chosen, which is where the person changes it.
        if (hidden > 0 && cards.isEmpty() && content.media.isEmpty() && content.sounds.isEmpty()) {
            line("all-empty") {
                GalleryEmptyState(
                    title = pluralStringResource(R.plurals.remote_empty_folders_hidden, hidden, hidden),
                    body = stringResource(R.string.remote_empty_folders_hidden_body),
                    actionLabel = stringResource(R.string.remote_empty_folders_show),
                    onAction = actions.onShowEmpty,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else if (media.isEmpty() && tiles.isEmpty() && !looking) {
            if (PhotosFilter.Audio !in filters && content.sounds.isNotEmpty() && content.media.isEmpty() && cards.isEmpty()) {
                line("only-audio") {
                    GalleryEmptyState(
                        title = stringResource(R.string.remote_audio_only_title),
                        body = stringResource(R.string.remote_audio_only_body),
                        actionLabel = stringResource(R.string.remote_audio_only_action),
                        onAction = { actions.onFilter(PhotosFilter.Audio) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (content.media.isNotEmpty() || content.sounds.isNotEmpty()) {
                line("none-of-these") {
                    GalleryEmptyState(
                        title = stringResource(PhotosR.string.photos_filter_empty_title),
                        body = stringResource(PhotosR.string.photos_filter_empty_body),
                        actionLabel = stringResource(PhotosR.string.photos_filter_empty_action),
                        onAction = { actions.onFilter(PhotosFilter.All) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        // By its name, so that a file whose type was found out stays in its tile. Filters and orders move the same
        // tiles, as in Photos.
        val dayActions =
            GridDayActions(
                selecting = selection.isNotEmpty(),
                isSelected = { days -> days.all { at -> media.getOrNull(at)?.let { !it.isMedia || it in selection } != false } },
                onSelect = { days, on -> if (chosen.isEmpty()) actions.onSelectMany(days.mapNotNull(media::getOrNull).filter { it.isMedia }, on) },
            )
        val file: @Composable LazyGridItemScope.(Int) -> Unit = file@{ index ->
            val ref = media[index]
            val row = if (asList.files) inset.padding(bottom = ListRowGap) else null
            if (!ref.isMedia) {
                // Still being looked at: a tap looks at this one first and opens it.
                val open = if (looking && selection.isEmpty() && chosen.isEmpty()) Modifier.clickable { actions.onOpenMedia(ref) } else Modifier
                if (row != null) Box(row.then(open)) { RemoteOtherFileRow(ref, looking) } else Box(open) { OtherFileTile(ref, looking) }
                return@file
            }
            val onClick = { click: MediaTileClick ->
                when (click) {
                    MediaTileClick.Open -> if (ref.isAudio) actions.onOpenSound(ref, media.filter { it.isAudio }) else actions.onOpenMedia(ref)
                    MediaTileClick.Toggle -> actions.onSelect(ref, ref !in selection)
                    MediaTileClick.ExtendRange ->
                        selectionRange(lastClicked.coerceAtLeast(0), index, media::getOrNull) { it }
                            .forEach { if (it.isMedia) actions.onSelect(it, true) }
                }
                lastClicked = index
            }
            val onToggle = { actions.onSelect(ref, ref !in selection) }
            if (row != null) {
                Box(row) {
                    RemoteMediaRow(ref, pictures, generation, ref in selection, selection.isNotEmpty(), chosen.isEmpty(), onClick, onToggle)
                }
                return@file
            }
            if (ref.isAudio) {
                AudioTile(ref, pictures, generation, tileEdgePx, ref in selection, selection.isNotEmpty(), chosen.isEmpty(), onClick, onToggle)
                return@file
            }
            MediaTile(
                ref = ref,
                pictures = pictures,
                generation = generation,
                edgePx = tileEdgePx,
                selected = ref in selection,
                selecting = selection.isNotEmpty(),
                enabled = chosen.isEmpty(),
                onClick = onClick,
                onToggle = onToggle,
            )
        }
        val fileKey = { index: Int -> "media-" + media[index].name }
        // A list has no titles of dates, as the one of the device.
        if (asList.files) rows(media.size, fileKey, media = true, content = file)
        else tiles(media.size, fileKey, media = true, days = media.days, dayActions = dayActions, content = file)
    }
}

private val ListRowGap = 8.dp

/** Whether to wait for the answer that is [missing], which is not for long. */
@Composable
private fun rememberWaits(missing: Boolean): Boolean {
    var over by remember { mutableStateOf(false) }
    LaunchedEffect(missing) {
        if (!missing) return@LaunchedEffect
        delay(AnswerMillis)
        over = true
    }
    return missing && !over
}

private const val AnswerMillis = 700L

/**
 * What is left out, which changes while the folders are being checked: not while the list moves, or the tiles would go
 * to another place under the finger.
 */
@Composable
private fun rememberLeftOut(empty: Set<String>?, gridState: LazyGridState): Set<String> {
    var out by remember { mutableStateOf(empty) }
    if (out == null && empty != null) out = empty
    LaunchedEffect(empty, gridState) {
        if (empty == null || empty == out) return@LaunchedEffect
        snapshotFlow { gridState.isScrollInProgress }.first { !it }
        // The grid stays with its first tile. At the start of the list that would hide the ones that come before it.
        if (gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0) gridState.requestScrollToItem(0)
        out = empty
    }
    return out.orEmpty()
}

/** The order of a folder, and what there is to choose from. */
internal class FolderOrder(val sort: RemoteMediaSort, val offered: List<RemoteMediaSort>, val taken: RemoteTaken = RemoteTaken.Unread)

private fun RemoteInView.onlyMedia() =
    if (visible.all { it.opens } && near.all { it.opens }) this
    else copy(visible = visible.filter { it.opens }, near = near.filter { it.opens }, videos = videos.filter { it.opens })

private val RemoteFolder.hasFiles: Boolean
    get() = media.isNotEmpty() || sounds.isNotEmpty()

/** A photo or a video, which the viewer shows. */
private val RemoteMediaRef.opens: Boolean
    get() = isMedia && !isAudio

/** What the handle says at a folder or a photo, by what the list is in order of. */
private fun RemoteMediaSort.scrollLabel(labels: GridScrollLabels, taken: RemoteTaken, folder: RemoteItem?, ref: RemoteMediaRef?): String? {
    val name = folder?.name ?: ref?.name ?: return null
    return when (this) {
        RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest -> labels.date(folder?.modifiedMillis ?: ref?.let(taken::of) ?: 0)
        RemoteMediaSort.Newest, RemoteMediaSort.Oldest -> labels.date(folder?.modifiedMillis ?: ref?.modifiedMillis ?: 0)
        RemoteMediaSort.Name, RemoteMediaSort.NameDescending, RemoteMediaSort.NameExact, RemoteMediaSort.NameExactDescending -> labels.name(name)
        RemoteMediaSort.Largest, RemoteMediaSort.Smallest -> if (folder != null) labels.name(name) else labels.size(ref?.size ?: 0)
        RemoteMediaSort.Random -> null
    }
}

/** A file that is not a photo or a video, or that is still being looked at. There is nothing to do with it here. */
@Composable
private fun OtherFileTile(ref: RemoteMediaRef, looking: Boolean) {
    val label = stringResource(if (looking) R.string.remote_checking_file else R.string.remote_other_file, ref.name)
    MediaTileFrame(
        title = ref.name,
        supporting = {
            Text(mediaTileDate(ref.modifiedMillis).orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        modifier = Modifier.testTag("remote-other-${ref.name}").semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            if (!looking) Icon(GalleryIcons.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The name is always there: nothing else tells one from another. */
@Composable
private fun AudioTile(
    ref: RemoteMediaRef,
    pictures: RemotePictures,
    generation: Any?,
    edgePx: Int,
    selected: Boolean,
    selecting: Boolean,
    /** Not while folders are being selected. */
    enabled: Boolean,
    onClick: (MediaTileClick) -> Unit,
    onToggle: () -> Unit,
) {
    val date = mediaTileDate(ref.modifiedMillis)
    val cover = rememberRemotePicture(ref, pictures, generation, edgePx)
    AudioGridTile(
        name = ref.name,
        durationMillis = pictures.durationMillis(ref),
        modifier =
            Modifier.testTag("remote-audio-${ref.name}")
                .mediaTileSemantics(
                    description = listOfNotNull(stringResource(R.string.remote_albums_filter_audio), ref.name, date).joinToString(", "),
                    selected = selected,
                    selectionMode = selecting,
                    onOpen = { onClick(MediaTileClick.Open) },
                    onToggleSelection = onToggle,
                )
                .then(
                    if (enabled) Modifier.mediaTileInput(remember { MutableInteractionSource() }, { onClick(mediaTileClick(selecting, it)) }, { onToggle() })
                    else Modifier.alpha(0.5f),
                ),
        supportingText = date,
        selected = selected,
        selecting = selecting,
        cover = if (cover.bitmap == null) null else ({ RemotePictureBox(cover, GalleryIcons.Music, Modifier.matchParentSize()) {} }),
    )
}

/** For folders that were selected; what can be done depends on how many. */
@Composable
internal fun FolderSelectionActions(
    chosen: Set<RemotePath>,
    actions: RemoteFolderActions,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier,
) {
    actions.whileSelecting()
    GallerySelectionBar(
        count = chosen.size.toLong(),
        onClear = onClear,
        modifier = modifier.padding(bottom = galleryBottomContentPadding(16.dp)),
        actions =
            buildList {
                actions.folderEntries?.invoke(chosen.toList()).orEmpty().forEach { entry ->
                    val run = {
                        onClear()
                        entry.onClick()
                    }
                    add(GallerySelectionAction(stringResource(entry.text), entry.icon, run))
                }
                add(GallerySelectionAction(stringResource(R.string.remote_albums_select_all), GalleryIcons.SelectAll, onSelectAll, inline = false))
            },
    )
}

@Composable
internal fun ProblemBanner(problem: RemoteProblem, detail: String, onRetry: () -> Unit, modifier: Modifier) {
    Surface(
        modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("remote-problem"),
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(GalleryIcons.CloudOff, null)
            Column(Modifier.weight(1f)) {
                Text(connectionProblemText(problem), style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onRetry) {
                // The banner is a tonal surface: its text color, not primary, is the readable one.
                Text(stringResource(retryText(problem)), color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

/** The ways to see an album, at its top. */
@Composable
internal fun AlbumModeSwitch(mode: RemoteAlbumMode, onMode: (RemoteAlbumMode) -> Unit, modifier: Modifier) =
    GalleryConnectedChoice(
        choices = RemoteAlbumMode.entries.map { GalleryChoice(stringResource(it.shortLabel()), it.icon(), stringResource(it.label())) },
        selected = mode.ordinal,
        onSelect = { onMode(RemoteAlbumMode.entries[it]) },
        modifier = modifier.testTag("remote-mode"),
        apart = true,
    )

private fun RemoteAlbumMode.shortLabel() =
    when (this) {
        RemoteAlbumMode.Folders -> R.string.remote_albums_folders
        RemoteAlbumMode.AllFiles -> R.string.remote_mode_files_short
        RemoteAlbumMode.AllFolders -> R.string.remote_mode_folders_short
    }

private fun RemoteAlbumMode.label() =
    when (this) {
        RemoteAlbumMode.Folders -> R.string.remote_albums_folders
        RemoteAlbumMode.AllFiles -> R.string.remote_albums_all_files
        RemoteAlbumMode.AllFolders -> R.string.remote_mode_all_folders
    }

private fun RemoteAlbumMode.icon() =
    when (this) {
        RemoteAlbumMode.Folders -> GalleryIcons.Folder
        RemoteAlbumMode.AllFiles -> GalleryIcons.PhotoLibrary
        RemoteAlbumMode.AllFolders -> GalleryIcons.FolderTree
    }

@Composable
internal fun Trail(trail: List<RemotePath>, onOpenFolder: (RemotePath) -> Unit, modifier: Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(trail, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        trail.forEachIndexed { index, path ->
            val last = index == trail.lastIndex
            if (index > 0) Icon(GalleryIcons.ChevronForward, null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onOpenFolder(path) }, enabled = !last) {
                Text(
                    path.name.ifEmpty { "/" },
                    color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier) {
    Text(
        text,
        modifier.padding(top = 8.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

/** Says what the list is in order of and which way; the whole name of each order is in the menu and for screen readers. */
@Composable
internal fun SortMenu(sort: SortLabel, offered: List<SortLabel>, onSort: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val whole = stringResource(sort.whole)
    Box {
        TextButton(onClick = { open = true }, Modifier.testTag("remote-sort"), contentPadding = PaddingValues(start = 8.dp, end = 4.dp)) {
            Text(
                stringResource(sort.short), Modifier.weight(1f, fill = false).clearAndSetSemantics { contentDescription = whole },
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val arrow = when (sort.goesDown) {
                null -> GalleryIcons.ExpandMore
                true -> GalleryIcons.OrderDown
                false -> GalleryIcons.OrderUp
            }
            Icon(arrow, null, Modifier.padding(start = 4.dp).size(18.dp))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            offered.forEachIndexed { index, it ->
                GalleryMenuItem(
                    text = stringResource(it.whole),
                    checked = it == sort,
                    radio = true,
                    onClick = {
                        open = false
                        onSort(index)
                    },
                )
            }
        }
    }
}

/** How an order is called: [short] in the header, [whole] in the menu and for screen readers. */
internal data class SortLabel(val short: Int, val whole: Int, val goesDown: Boolean?)

internal fun RemoteMediaSort.asLabel() = SortLabel(shortLabel(), label(), goesDown())

/** The orders of Photos with the same words as the ones of a folder. */
internal fun PhotosSort.asLabel(): SortLabel =
    when (this) {
        PhotosSort.Newest -> RemoteMediaSort.TakenNewest.asLabel()
        PhotosSort.Oldest -> RemoteMediaSort.TakenOldest.asLabel()
        PhotosSort.RecentlyModified -> RemoteMediaSort.Newest.asLabel()
        PhotosSort.LeastRecentlyModified -> RemoteMediaSort.Oldest.asLabel()
        PhotosSort.Name -> RemoteMediaSort.Name.asLabel()
        PhotosSort.NameDescending -> RemoteMediaSort.NameDescending.asLabel()
        PhotosSort.NameExact -> RemoteMediaSort.NameExact.asLabel()
        PhotosSort.NameExactDescending -> RemoteMediaSort.NameExactDescending.asLabel()
        PhotosSort.Folder -> SortLabel(R.string.remote_sort_short_folder, PhotosR.string.photos_sort_folder_asc, false)
        PhotosSort.FolderDescending -> SortLabel(R.string.remote_sort_short_folder, PhotosR.string.photos_sort_folder_desc, true)
        PhotosSort.Largest -> RemoteMediaSort.Largest.asLabel()
        PhotosSort.Smallest -> RemoteMediaSort.Smallest.asLabel()
        PhotosSort.Random -> RemoteMediaSort.Random.asLabel()
    }

private fun RemoteMediaSort.shortLabel() =
    when (this) {
        RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest -> R.string.remote_sort_short_taken
        RemoteMediaSort.Newest, RemoteMediaSort.Oldest -> R.string.remote_sort_short_changed
        RemoteMediaSort.Name, RemoteMediaSort.NameDescending, RemoteMediaSort.NameExact, RemoteMediaSort.NameExactDescending -> R.string.remote_albums_sort_name
        RemoteMediaSort.Largest, RemoteMediaSort.Smallest -> R.string.remote_sort_short_size
        RemoteMediaSort.Random -> R.string.remote_sort_short_random
    }

/** From the newest, the largest or the last letter down; null when there is no direction. */
private fun RemoteMediaSort.goesDown(): Boolean? =
    when (this) {
        RemoteMediaSort.TakenNewest, RemoteMediaSort.Newest, RemoteMediaSort.Largest,
        RemoteMediaSort.NameDescending, RemoteMediaSort.NameExactDescending -> true
        RemoteMediaSort.TakenOldest, RemoteMediaSort.Oldest, RemoteMediaSort.Smallest, RemoteMediaSort.Name, RemoteMediaSort.NameExact -> false
        RemoteMediaSort.Random -> null
    }

private fun RemoteMediaSort.label() =
    when (this) {
        RemoteMediaSort.TakenNewest -> R.string.remote_sort_taken_newest
        RemoteMediaSort.TakenOldest -> R.string.remote_sort_taken_oldest
        RemoteMediaSort.Newest -> R.string.remote_albums_sort_newest
        RemoteMediaSort.Oldest -> R.string.remote_albums_sort_oldest
        RemoteMediaSort.Name -> R.string.remote_albums_sort_name
        RemoteMediaSort.NameDescending -> R.string.remote_albums_sort_name_desc
        RemoteMediaSort.NameExact -> R.string.remote_albums_sort_name_exact_asc
        RemoteMediaSort.NameExactDescending -> R.string.remote_albums_sort_name_exact_desc
        RemoteMediaSort.Largest -> R.string.remote_albums_sort_largest
        RemoteMediaSort.Smallest -> R.string.remote_albums_sort_smallest
        RemoteMediaSort.Random -> R.string.remote_albums_sort_random
    }

@Composable
private fun MediaTile(
    ref: RemoteMediaRef,
    pictures: RemotePictures,
    generation: Any?,
    edgePx: Int,
    selected: Boolean,
    selecting: Boolean,
    /** Not while folders are being selected. */
    enabled: Boolean,
    onClick: (MediaTileClick) -> Unit,
    onToggle: () -> Unit,
) {
    val picture = rememberRemotePicture(ref, pictures, generation, edgePx)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberMediaTilePress(source = interaction)
    val ratio = wholePictureRatio(picture.bitmap)
    val hovered by interaction.collectIsHoveredAsState()
    val video = ref.kind == MediaKind.Video
    val duration = if (picture.bitmap != null) pictures.durationMillis(ref) else 0
    val date = mediaTileDate(ref.modifiedMillis)
    val kind = stringResource(if (video) R.string.remote_albums_video else R.string.remote_albums_photo)
    val missing = if (picture.missing) stringResource(R.string.remote_albums_no_thumbnail) else null
    // By tile, so that only the one that starts or ends is drawn again.
    val arriving = video && remember(ref, pictures) { pictures.arriving.map { ref in it }.distinctUntilChanged() }
        .collectAsState(ref in pictures.arriving.value).value
    val preparing = if (arriving) stringResource(DesignR.string.video_start_arriving_description) else null
    MediaTileFrame(
        title = ref.name,
        supporting = {
            Text(date.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        modifier =
            Modifier.testTag("remote-media-${ref.name}")
                .mediaTileSemantics(
                    description = listOfNotNull(kind, ref.name, date, missing, preparing).joinToString(", "),
                    selected = selected,
                    selectionMode = selecting,
                    onOpen = { onClick(MediaTileClick.Open) },
                    onToggleSelection = onToggle,
                )
                .then(if (enabled) Modifier.mediaTileInput(interaction, { onClick(mediaTileClick(selecting, it)) }, { onToggle() }, press) else Modifier.alpha(0.5f)),
        pictureRatio = ratio,
        press = press,
    ) {
        RemotePictureBox(picture, placeholderFor(ref.kind), Modifier.matchParentSize(), ratio) {
            if (video && (duration > 0 || arriving)) {
                VideoDurationBadge(duration, Modifier.align(Alignment.BottomEnd).videoLengthPadding(ratio != null, marked = selected || selecting || hovered, edge = 4.dp), arriving = arriving)
            }
            if (video && duration <= 0 && picture.bitmap != null) {
                Icon(GalleryIcons.Play, null, Modifier.align(Alignment.Center).size(32.dp), com.librestatic.lightforge.core.designsystem.GalleryScrims.Content)
            }
        }
        if (selected) MediaSelectionOverlay(selected = true, modifier = Modifier.matchParentSize(), shape = mediaTileShape())
        else MediaSelectionAffordance(visible = selecting || hovered && enabled, onToggle = onToggle.takeIf { !selecting })
    }
}

@Composable
internal fun SelectionActions(
    selection: Set<RemoteMediaRef>,
    allowChanges: Boolean,
    actions: RemoteFolderActions,
    modifier: Modifier,
) {
    actions.whileSelecting()
    GallerySelectionBar(
        count = selection.size.toLong(),
        onClear = actions.onClearSelection,
        modifier = modifier.padding(bottom = galleryBottomContentPadding(16.dp)),
        actions =
            buildList {
                add(GallerySelectionAction(stringResource(R.string.remote_albums_download), GalleryIcons.Download, actions.onDownload))
                add(GallerySelectionAction(stringResource(R.string.remote_albums_share), GalleryIcons.Share, actions.onShare))
                if (allowChanges) {
                    add(GallerySelectionAction(stringResource(R.string.remote_albums_move), GalleryIcons.DriveFileMove, actions.onMove))
                    if (selection.size == 1) {
                        add(GallerySelectionAction(stringResource(R.string.remote_albums_rename), GalleryIcons.Rename, actions.onRename, inline = false))
                    }
                    add(GallerySelectionAction(stringResource(R.string.remote_albums_delete), GalleryIcons.Trash, actions.onDelete))
                }
                add(GallerySelectionAction(stringResource(R.string.remote_albums_select_all), GalleryIcons.SelectAll, actions.onSelectAll, inline = false))
            },
    )
}

@Composable
internal fun problemText(problem: RemoteProblem): String = stringResource(remoteProblemText(problem))

/** For a folder or server that did not open: there, "unsupported" is about how to connect. */
@Composable
internal fun connectionProblemText(problem: RemoteProblem): String =
    if (problem == RemoteProblem.Unsupported) stringResource(R.string.remote_albums_problem_no_secure) else problemText(problem)

/** What the button under a problem says. */
internal fun retryText(problem: RemoteProblem?): Int =
    when (problem) {
        RemoteProblem.PasswordMissing -> R.string.remote_restore_check_password
        RemoteProblem.KeyMissing -> R.string.remote_restore_choose_key
        RemoteProblem.ServerUnconfirmed, RemoteProblem.ServerChanged -> R.string.remote_identity_check
        else -> R.string.remote_albums_retry
    }

@androidx.annotation.StringRes
fun remoteProblemText(problem: RemoteProblem): Int =
        when (problem) {
            RemoteProblem.Password -> R.string.remote_albums_problem_password
            RemoteProblem.PasswordMissing, RemoteProblem.KeyMissing -> R.string.remote_albums_problem_no_password
            RemoteProblem.ServerUnconfirmed -> R.string.remote_albums_problem_unconfirmed
            RemoteProblem.ServerChanged -> R.string.remote_albums_problem_changed
            RemoteProblem.Permission -> R.string.remote_albums_problem_permission
            RemoteProblem.NotFound -> R.string.remote_albums_problem_not_found
            RemoteProblem.AlreadyExists -> R.string.remote_albums_problem_exists
            RemoteProblem.Connection -> R.string.remote_albums_problem_connection
            RemoteProblem.NoSpace -> R.string.remote_albums_problem_space
            RemoteProblem.ServerFull -> R.string.remote_albums_problem_server_full
            RemoteProblem.NotAllowedOnNetwork -> R.string.remote_albums_problem_network
            RemoteProblem.Unsupported -> R.string.remote_albums_problem_unsupported
            RemoteProblem.Other -> R.string.remote_albums_problem_other
        }
