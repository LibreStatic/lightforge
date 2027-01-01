package com.librestatic.lightforge.feature.remotealbums

import kotlinx.coroutines.delay
import com.librestatic.lightforge.feature.folders.FolderListMenuItem
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.feature.photos.PhotosFilter
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryLoadingState
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.FolderGrid
import com.librestatic.lightforge.feature.photos.TimelineDensityState
import com.librestatic.lightforge.feature.photos.newTimelineDensityState
import com.librestatic.lightforge.feature.photos.rememberGridScrollLabels

/** Every folder of an album that has photos or videos, however deep it is, as the search of "All files" finds them. */
@Composable
fun remoteAllFoldersView(
    state: RemoteLibraryState,
    /** Null while the first ones are being put in order. */
    folders: List<RemoteFoundFolder>?,
    /** The name of the album. */
    title: String,
    serverName: String,
    pictures: RemotePictures,
    /** The shared ones; `onRetry` searches again and `onSort` is about the folders. */
    actions: RemoteFolderActions,
    filters: Set<PhotosFilter> = emptySet(),
    showHidden: Boolean = false,
    sort: RemoteMediaSort = RemoteMediaSort.Name,
    gridState: LazyGridState = remember { LazyGridState() },
    densityState: TimelineDensityState = remember { newTimelineDensityState() },
    notice: RemoteSearchNoticeState = remember(state.connectionId, state.root) { RemoteSearchNoticeState() },
    bottomCover: Dp = 0.dp,
    /** From the folder of the album to this one. */
    trail: List<RemotePath> = listOf(state.root),
    /** Every folder of the album, for the list on wide screens. */
    tree: RemoteTreeState? = null,
    treeState: LazyListState = rememberLazyListState(),
    list: RemoteFolderList = RemoteFolderList.Full,
    rootName: String = title,
    /** The orders to choose from. When [sort] is not one of them, the closest one is used. */
    sorts: List<RemoteMediaSort> = RemoteMediaSort.entries,
    /** Where [gridState] was left. */
    left: GridPlace? = null,
    asList: RemoteListChoice = RemoteListChoice(),
): RemoteAlbumView {
    val selection = remember(state.connectionId, state.root) { mutableStateOf<Set<RemotePath>>(emptySet()) }
    BackHandler { if (selection.value.isEmpty()) actions.onBack() else selection.value = emptySet() }
    var showLeftOut by rememberSaveable { mutableStateOf(false) }
    if (showLeftOut) LeftOutDialog(state) { showLeftOut = false }
    val nothing = folders.isNullOrEmpty() && state.media.isEmpty()
    val order = sort.nearest(sorts)
    val place = Triple("folders", state.connectionId, state.root)
    val returned = key(place) { rememberReturned(folders, state.running, left, densityState) }
    return RemoteAlbumView(
        key = place,
        header =
            RemoteAlbumHeader(
                title = title,
                subtitle = serverName,
                onBack = actions.onBack,
                refreshing = state.running,
                onRefresh = actions.onRetry,
                mode = RemoteAlbumMode.AllFolders,
                onMode = actions.onMode,
                trail = trail,
                onGoToFolder = actions.onGoToFolder,
                filters = filters,
                // It is about folders, not about the kinds of files in them.
                usable = emptySet(),
                onFilter = {},
                count = if (folders.isNullOrEmpty()) "" else pluralStringResource(R.plurals.remote_view_folders, folders.size, folders.size),
                updatedAtMillis = state.updatedAtMillis,
                sort = order.asLabel(),
                sorts = sorts.map { it.asLabel() },
                onSort = { actions.onSort(sorts[it]) },
                menu = { AllFoldersMenu(showHidden, asList.folders, actions) },
            ),
        ready = folders != null && returned || nothing && (state.problem != null || !state.running),
        grid = gridState.takeIf { returned && !folders.isNullOrEmpty() },
        folders = tree?.let { RemoteAlbumFolders(it, rootName, list, treeState, actions) },
        hasFolders = true,
        pulls = true,
        overlay = {
            if (selection.value.isNotEmpty()) {
                FolderSelectionActions(
                    selection.value, actions,
                    onClear = { selection.value = emptySet() },
                    onSelectAll = { selection.value = folders.orEmpty().mapTo(LinkedHashSet()) { it.path } },
                    Modifier.align(Alignment.BottomCenter),
                )
            } else {
                RemoteIndicators(16.dp, bottomCover, Modifier.align(Alignment.BottomStart)) {
                    RemoteSpaceStatus(pictures)
                    RemoteSearchStatus(state, serverName, notice, actions.onRetry, { showLeftOut = true })
                }
            }
        },
        // A lambda of its own for each place, or the one that is leaving would become the next one.
        body = key(place) {
            { top ->
                if (returned && !folders.isNullOrEmpty()) FoldersGrid(state, folders, pictures, actions, order, gridState, densityState, selection, top, asList.folders)
                if (nothing) {
                    Box(Modifier.fillMaxSize().padding(top = top)) { FoldersMessage(state, serverName, actions, Modifier.align(Alignment.Center)) }
                }
            }
        },
    )
}

/**
 * Whether the grid can be on screen: the folder where the person left it is among [folders], which come in parts. In a
 * shorter list, or in an empty one, the grid would go back to the top.
 */
@Composable
private fun rememberReturned(folders: List<RemoteFoundFolder>?, running: Boolean, left: GridPlace?, densityState: TimelineDensityState): Boolean {
    val key = remember { left?.key }
    var returned by remember { mutableStateOf(key == null) }
    if (returned) return true
    val at = folders.orEmpty().indexOfFirst { it.path.toString() == key }
    if (at >= 0 || folders != null && !running) {
        if (at >= 0) left?.returnTo(densityState, at)
        returned = true
    }
    LaunchedEffect(Unit) {
        // A slow server can take minutes to find it again.
        delay(ReturnMillis)
        returned = true
    }
    return returned
}

private const val ReturnMillis = 1_500L

@Composable
private fun FoldersMessage(state: RemoteLibraryState, serverName: String, actions: RemoteFolderActions, modifier: Modifier) =
    when {
        state.problem != null ->
            GalleryErrorState(
                title = stringResource(R.string.remote_albums_all_failed),
                body = connectionProblemText(state.problem),
                retryLabel = stringResource(retryText(state.problem)),
                onRetry = actions.onRetry,
                modifier = modifier,
            )
        state.running ->
            GalleryLoadingState(
                title =
                    if (state.folders == 0) stringResource(R.string.remote_albums_connecting, serverName)
                    else stringResource(R.string.remote_albums_all_looking),
                body =
                    if (state.folders == 0) stringResource(R.string.remote_albums_connecting_body)
                    else pluralStringResource(R.plurals.remote_albums_all_so_far, state.folders, state.folders),
                modifier = modifier,
            )
        else ->
            GalleryEmptyState(
                title = stringResource(R.string.remote_albums_all_empty_title),
                body = stringResource(R.string.remote_albums_all_empty_body),
                modifier = modifier,
            )
    }

@Composable
private fun AllFoldersMenu(showHidden: Boolean, asList: Boolean, actions: RemoteFolderActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("remote-folders-menu")) {
            Icon(GalleryIcons.More, stringResource(R.string.remote_albums_more))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.onFoldersAsList?.let { FolderListMenuItem(files = false, asList, it, onDone = { open = false }) }
            actions.onTogether?.let {
                GalleryMenuItem(
                    text = stringResource(R.string.remote_together_open),
                    icon = GalleryIcons.Collections,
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
                text = stringResource(R.string.remote_albums_server_settings),
                icon = GalleryIcons.Settings,
                onClick = {
                    open = false
                    actions.onServerSettings()
                },
            )
        }
    }
}

@Composable
private fun FoldersGrid(
    state: RemoteLibraryState,
    folders: List<RemoteFoundFolder>,
    pictures: RemotePictures,
    actions: RemoteFolderActions,
    sort: RemoteMediaSort,
    gridState: LazyGridState,
    densityState: TimelineDensityState,
    selection: MutableState<Set<RemotePath>>,
    /** Room for the header. */
    top: Dp,
    asList: Boolean,
) {
    var chosen by selection
    val labels = rememberGridScrollLabels()
    FolderGrid(
        gridState = gridState,
        densityState = densityState,
        tileCount = folders.size,
        tag = "remote-folders-grid",
        onColumns = actions.onColumns,
        pinches = !asList,
        topPadding = top,
        bottomPadding = galleryBottomContentPadding(if (chosen.isEmpty()) 80.dp else 112.dp),
        scrollLabel = { index ->
            folders.getOrNull(index)?.let {
                when (sort) {
                    RemoteMediaSort.Newest, RemoteMediaSort.Oldest, RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest -> labels.date(it.newestMillis)
                    RemoteMediaSort.Largest, RemoteMediaSort.Smallest -> labels.size(it.bytes)
                    RemoteMediaSort.Random -> null
                    else -> labels.name(it.path.name)
                }
            }
        },
    ) {
        val item: @Composable LazyGridItemScope.(Int) -> Unit = item@{ index ->
            val folder = folders[index]
            if (asList) {
                Box(inset.padding(bottom = 8.dp)) {
                    RemoteFolderRow(
                        name = if (folder.path == state.root) folder.path.name.ifEmpty { "/" } else folder.path.name,
                        link = false,
                        connectionId = state.connectionId,
                        path = folder.path,
                        pictures = pictures,
                        generation = state.generation,
                        enabled = true,
                        onClick = { actions.onOpenFolder(folder.path) },
                        below = folder.below,
                        previews = folder.previews,
                        facts = RemoteFolderFacts(folder.count, 0, folder.newestMillis),
                        selected = folder.path in chosen,
                        selecting = chosen.isNotEmpty(),
                        onSelect = ({ chosen = if (folder.path in chosen) chosen - folder.path else chosen + folder.path }).takeIf { actions.folderEntries != null },
                    )
                }
                return@item
            }
            RemoteFolderTile(
                name = if (folder.path == state.root) folder.path.name.ifEmpty { "/" } else folder.path.name,
                link = false,
                connectionId = state.connectionId,
                path = folder.path,
                pictures = pictures,
                generation = state.generation,
                enabled = true,
                onClick = { actions.onOpenFolder(folder.path) },
                below = folder.below,
                previews = folder.previews,
                facts = RemoteFolderFacts(folder.count, 0, folder.newestMillis),
                // Each one with a line for where it is, whether it needs it or not, so that the rows are even.
                supportingLines = 2,
                selected = folder.path in chosen,
                selecting = chosen.isNotEmpty(),
                onSelect = ({ chosen = if (folder.path in chosen) chosen - folder.path else chosen + folder.path }).takeIf { actions.folderEntries != null },
            )
        }
        val key = { index: Int -> folders[index].path.toString() }
        if (asList) rows(folders.size, key, content = item) else tiles(folders.size, key, content = item)
    }
}
