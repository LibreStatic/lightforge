package com.librestatic.lightforge.feature.folders

import com.librestatic.lightforge.feature.photos.GridDates
import com.librestatic.lightforge.feature.photos.GridDays
import com.librestatic.lightforge.feature.photos.ReturningHeader
import com.librestatic.lightforge.feature.photos.rememberDayActions
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import com.librestatic.lightforge.core.designsystem.ShowNavigationPanelFor
import com.librestatic.lightforge.core.designsystem.FolderTile
import com.librestatic.lightforge.feature.photos.rememberTimelineDensityState
import com.librestatic.lightforge.feature.photos.rememberGridScrollLabels
import com.librestatic.lightforge.feature.photos.hasEveryPlace
import com.librestatic.lightforge.feature.photos.GridScrollLabels
import com.librestatic.lightforge.feature.photos.FolderGridScope
import com.librestatic.lightforge.feature.photos.FolderGrid
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import com.librestatic.lightforge.core.designsystem.fadingHorizontalScroll
import com.librestatic.lightforge.core.designsystem.rememberCoverPicture
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusable
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.paging.LoadState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider

private const val PrimaryVolume = "external_primary"

/** Between the rows of a list. */
private val FolderRowGap = 8.dp

/** Of a file in the list. */

private const val TileThumbnailPx = 256

/**
 * What a folder card can do in the advanced storage mode (ADR-046). The explorer receives null when
 * the mode is off, and then renders no menu, badge or advanced entry at all.
 */
class FolderExplorerActions(
    val onHide: (FolderCardUi) -> Unit,
    val onUnhide: (FolderCardUi) -> Unit,
    val onRename: (FolderCardUi, String) -> Unit,
    /**
     * Deletes the folders with everything in them; only called after the user confirmed the dialog. The flag
     * says the selected files go to the Trash in the same step (the dialog told so).
     */
    val onDelete: (List<FolderCardUi>, alsoTrashFiles: Boolean) -> Unit,
    val onOpenHiddenItem: (HiddenItemUi) -> Unit,
    /** Opens the destination picker to move the folder. */
    val onMove: (FolderCardUi) -> Unit = {},
    /** Opens the destination picker to copy the folder with everything in it. */
    val onCopy: (FolderCardUi) -> Unit = {},
    /** Turns the "show in Photos even if hidden" rule of a hidden folder on or off. */
    val onToggleShowEvenIfHidden: (FolderCardUi) -> Unit = {},
    /** Counts what deleting the folders would remove from the disk; null when it cannot be read. */
    val summarizeDelete: suspend (List<FolderCardUi>) -> FolderDeleteSummary? = { null },
)

private sealed interface FolderDialog {
    data class Rename(val folder: FolderCardUi) : FolderDialog
    data class Delete(val folders: List<FolderCardUi>, val withFiles: Boolean = false) : FolderDialog
    data class Properties(val folder: FolderCardUi) : FolderDialog
    data class SelectionProperties(val folders: List<FolderCardUi>) : FolderDialog
    data class Exclude(val folder: FolderCardUi) : FolderDialog
    data class Include(val folder: FolderCardUi) : FolderDialog
}

/**
 * The device folder explorer: volumes, then folders with a breadcrumb and the folder's own files in an
 * inline grid. Stateless; the host owns the [FolderLocation] and feeds the matching [state] (see
 * [buildFolderExplorerUiState]). [actions] is null unless the advanced storage mode is on.
 */
/** The audio of the folder that is shown; the host lists it, plays it and says why there is none. */
class FolderAudio(
    val count: Int,
    val key: (Int) -> Any,
    /** In place of the files while there are none, such as when the audio of the device was not allowed yet. */
    val message: @Composable (Modifier) -> Unit,
    val scrollLabel: (Int) -> String?,
    val tile: @Composable (index: Int, edgePx: Int) -> Unit,
)

@Composable
fun FolderExplorerContent(
    state: FolderExplorerUiState,
    thumbnails: ThumbnailLoader?,
    onEnter: (FolderLocation) -> Unit,
    onOpenFiles: (AlbumSummary) -> Unit,
    modifier: Modifier = Modifier,
    actions: FolderExplorerActions? = null,
    media: LazyPagingItems<TimelineMedia>? = null,
    onMediaClick: (TimelineMedia, FolderMediaScope) -> Unit = { _, _ -> },
    onRetry: () -> Unit = {},
    revokedWithHidden: Int = 0,
    onUnhideFolders: () -> Unit = {},
    mode: ExplorerMode = ExplorerMode.Browse,
    browse: FolderBrowseActions? = null,
    selection: ExplorerSelection = ExplorerSelection.None,
    scrollMemory: ScrollMemory = remember { InMemoryScrollMemory() },
    /** The tree pane rows; shown beside the content once the width allows it (plan 7.11). */
    tree: FolderTreeUi? = null,
    /** Folders on the user's servers, below the ones of the device at the first level. */
    servers: ServerFolderSection? = null,
    audio: FolderAudio? = null,
    /** The dates of the files of the folder that is open. */
    dates: GridDates? = null,
) {
    // Each folder starts with the navigation panel in view, also one too short to scroll.
    ShowNavigationPanelFor((state as? FolderExplorerUiState.Folder)?.crumbs?.last()?.location)
    val picking = mode as? ExplorerMode.PickDestination
    val drag = remember { ExplorerDragState() }
    var treeDialog by remember { mutableStateOf<FolderDialog?>(null) }
    Column(modifier.fillMaxSize()) {
        if (revokedWithHidden > 0 && picking == null) RevokedNotice(revokedWithHidden, onUnhideFolders)
        // Placeholders sit in this weighted box, never in a list item, so they centre in what is left.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val treeShown = tree != null && picking == null && maxWidth >= TreePaneMinWidthDp.dp &&
                (state is FolderExplorerUiState.Folder || state is FolderExplorerUiState.Volumes)
            Row(Modifier.fillMaxSize()) {
                if (treeShown && tree != null) {
                    val filesIn = (state as? FolderExplorerUiState.Folder)?.crumbs?.last()?.location
                    FolderTreePane(
                        rows = tree.rows,
                        onEnter = onEnter,
                        onToggle = tree.onToggle,
                        drag = drag,
                        accepts = { payload, destination -> payload.canDropOn(destination, filesIn, selection.advanced) },
                        onDrop = browse?.onDrop,
                        modifier = Modifier.width(TreePaneWidth).fillMaxHeight(),
                        menu = browse?.let { { folder -> FolderMenuButton(folder, actions, it) { treeDialog = it } } },
                    )
                    treeDialog?.let { current ->
                        FolderDialogs(
                            current,
                            close = { treeDialog = null },
                            // The ones beside it, which have the same folder above them.
                            siblings = { folder ->
                                tree.rows.filter { it.card != null && it.key != folder.key && parentPath(it.location) == parentPath(folder.location) }
                                    .mapNotNull { it.name }
                            },
                            volumeLabel = { volume -> tree.rows.firstOrNull { it.volumeName == volume && it.card == null }?.volumeLabel },
                            actions = actions,
                            browse = browse,
                            fileCount = 0,
                        )
                    }
                    VerticalDivider()
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (state) {
                        FolderExplorerUiState.Loading -> {
                            val description = stringResource(R.string.folders_loading)
                            Box(Modifier.fillMaxSize().semantics { contentDescription = description }, Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        FolderExplorerUiState.Empty -> GalleryStateContent(
                            title = stringResource(R.string.folders_empty_title),
                            body = stringResource(R.string.folders_empty_body),
                            illustrationDescription = stringResource(R.string.folders_empty_title),
                            modifier = Modifier.fillMaxSize().testTag("folder-explorer-empty"),
                            heroIcon = GalleryIcons.Folder,
                        )
                        FolderExplorerUiState.Error -> GalleryStateContent(
                            title = stringResource(R.string.folders_error_title),
                            body = stringResource(R.string.folders_error_body),
                            illustrationDescription = stringResource(R.string.folders_error_title),
                            modifier = Modifier.fillMaxSize().testTag("folder-explorer-error"),
                            heroIcon = GalleryIcons.Warning,
                            action = {
                                Button(onClick = onRetry, modifier = Modifier.testTag("folder-explorer-retry")) {
                                    Text(stringResource(R.string.folders_retry))
                                }
                            },
                        )
                        is FolderExplorerUiState.Volumes -> FolderGrid(
                            gridState = rememberLazyGridState(),
                            densityState = rememberTimelineDensityState(),
                            tileCount = state.volumes.size,
                            tag = "folder-explorer-grid",
                            narrowWhenFew = false,
                            topPadding = 8.dp,
                            bottomPadding = 24.dp,
                        ) {
                            rows(state.volumes.size, key = { state.volumes[it].volumeName }) { index ->
                                val volume = state.volumes[index]
                                Box(inset.padding(bottom = FolderRowGap)) { VolumeRow(volume, thumbnails) { onEnter(volume.location) } }
                            }
                            if (picking == null) serverFolders(servers)
                        }
                        is FolderExplorerUiState.Folder -> FolderLevel(
                            state = state,
                            thumbnails = thumbnails,
                            onEnter = onEnter,
                            onOpenFiles = onOpenFiles,
                            actions = actions,
                            media = media,
                            onMediaClick = onMediaClick,
                            picking = picking,
                            browse = browse,
                            selection = selection,
                            scrollMemory = scrollMemory,
                            drag = drag,
                            servers = servers?.takeIf { state.isStart && picking == null && state.query.isEmpty() },
                            audio = audio,
                            dates = dates,
                        )
                    }
                }
            }
        }
    }
}

private val TreePaneWidth = 280.dp

@Composable
private fun FolderLevel(
    state: FolderExplorerUiState.Folder,
    thumbnails: ThumbnailLoader?,
    onEnter: (FolderLocation) -> Unit,
    onOpenFiles: (AlbumSummary) -> Unit,
    actions: FolderExplorerActions?,
    media: LazyPagingItems<TimelineMedia>?,
    onMediaClick: (TimelineMedia, FolderMediaScope) -> Unit,
    picking: ExplorerMode.PickDestination?,
    browse: FolderBrowseActions?,
    selection: ExplorerSelection,
    scrollMemory: ScrollMemory,
    drag: ExplorerDragState,
    servers: ServerFolderSection?,
    audio: FolderAudio?,
    dates: GridDates?,
) {
    var dialog by remember { mutableStateOf<FolderDialog?>(null) }
    var pathEntryOpen by remember { mutableStateOf(false) }
    val up = state.crumbs.getOrNull(state.crumbs.lastIndex - 1)?.location
    val upLabel = stringResource(R.string.folders_up_one_level)
    val upActions = if (up == null) emptyList() else listOf(CustomAccessibilityAction(upLabel) { onEnter(up); true })
    val selectedCards = state.folders.filter { it.key in selection.folders }
    val here = state.crumbs.last().location
    val currentDrop = browse?.onDrop?.takeIf { picking == null }
    val accepts: (ExplorerDragPayload, FolderLocation) -> Boolean =
        { payload, destination -> payload.canDropOn(destination, here, selection.advanced) }
    // Keyboard: the focus system moves between folders and files and Enter opens the focused one; these keys
    // are the explorer's own. They reach this column from the focused item, or from the column itself.
    val focus = remember { FocusRequester() }
    val searching = browse?.searching == true
    LaunchedEffect(here, searching) { if (!searching) runCatching { focus.requestFocus() } }
    Column(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (picking != null || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val shortcut = explorerShortcutFor(event.key, event.isCtrlPressed, event.isAltPressed, selection.selecting)
                when (shortcut) {
                    ExplorerShortcut.Up -> up?.let { onEnter(it); true } ?: false
                    ExplorerShortcut.SelectAll -> { selection.onSelectAll(); true }
                    ExplorerShortcut.ClearSelection -> { selection.onClear(); true }
                    ExplorerShortcut.Delete -> when {
                        selectedCards.isNotEmpty() -> {
                            val allowed = selectionCapabilities(selectedCards, selection.fileCount, selection.advanced, selection.canPinShortcut).delete
                            if (allowed) dialog = FolderDialog.Delete(selectedCards, selection.fileCount > 0)
                            allowed
                        }
                        selection.fileCount > 0 -> { selection.onTrashFiles(); true }
                        else -> false
                    }
                    null -> false
                }
            },
    ) {
        if (browse != null && browse.searching && picking == null) {
            FolderSearchField(state.query, browse.onQueryChange, browse.onCloseSearch)
        }
        val page = MaterialTheme.colorScheme.background
        val path: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().background(page), verticalAlignment = Alignment.CenterVertically) {
                Breadcrumb(
                    state.crumbs, onEnter, upActions, Modifier.weight(1f), onEditPath = { pathEntryOpen = true },
                    drag = drag, accepts = accepts, onDrop = currentDrop,
                )
                state.rootSpace?.let { space ->
                    val free = space.freeBytes
                    val total = space.totalBytes
                    if (free != null && total != null) {
                        val context = LocalContext.current
                        Text(
                            stringResource(
                                R.string.folders_storage_space,
                                Formatter.formatShortFileSize(context, free),
                                Formatter.formatShortFileSize(context, total),
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(end = 16.dp).testTag("folder-volume-space"),
                        )
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val message = when {
                picking != null -> state.folders.none { it.location !in picking.sourceFolders }
                state.query.isNotBlank() -> state.folders.isEmpty()
                else -> state.isEmpty && servers?.folders.isNullOrEmpty()
            }
            // Each folder keeps its own scroll position: entering one starts at its top, going back restores the parent.
            // The host owns the memory, so it also survives leaving the screen and the process.
            val locationKey = here.let { "${it.volumeName}|${it.relativePath}" }
            val saved = remember(locationKey) { scrollMemory.get(locationKey) }
            val gridState = remember(locationKey) {
                saved?.let { (index, offset) -> LazyGridState(index, offset) } ?: LazyGridState()
            }
            ReturningHeader(
                grid = gridState.takeIf { !message },
                key = locationKey,
                header = path,
                // What is dragged can be left on any part of the path.
                held = drag.dragging,
            ) { top ->
            if (picking != null && message) {
                // Nothing to open below this level; the destination can still be chosen or created here.
                GalleryStateContent(
                    title = stringResource(R.string.folders_picker_no_subfolders_title),
                    body = stringResource(R.string.folders_picker_no_subfolders_body),
                    illustrationDescription = stringResource(R.string.folders_picker_no_subfolders_title),
                    modifier = Modifier.fillMaxSize().padding(top = top).testTag("folder-picker-no-subfolders"),
                    heroIcon = GalleryIcons.Folder,
                )
            } else if (message && state.query.isNotBlank()) {
                GalleryStateContent(
                    title = stringResource(R.string.folders_search_empty_title),
                    body = stringResource(R.string.folders_search_empty_body, state.query),
                    illustrationDescription = stringResource(R.string.folders_search_empty_title),
                    modifier = Modifier.fillMaxSize().padding(top = top).testTag("folder-search-empty"),
                    heroIcon = GalleryIcons.Search,
                )
            } else if (message) {
                GalleryStateContent(
                    title = stringResource(R.string.folders_folder_empty_title),
                    body = stringResource(R.string.folders_folder_empty_body),
                    illustrationDescription = stringResource(R.string.folders_folder_empty_title),
                    modifier = Modifier.fillMaxSize().padding(top = top).testTag("folder-explorer-folder-empty"),
                    heroIcon = GalleryIcons.Folder,
                )
            } else {
                FolderLevelGrid(
                    state = state,
                    thumbnails = thumbnails,
                    onEnter = onEnter,
                    onOpenFiles = onOpenFiles,
                    actions = actions,
                    media = media,
                    onMediaClick = onMediaClick,
                    onDialog = { dialog = it },
                    upActions = upActions,
                    picking = picking,
                    browse = browse,
                    selection = selection,
                    scrollMemory = scrollMemory,
                    drag = drag,
                    accepts = accepts,
                    onDrop = currentDrop,
                    servers = servers,
                    audio = audio,
                    dates = dates,
                    top = top,
                    locationKey = locationKey,
                    saved = saved,
                    gridState = gridState,
                )
            }
            }
            if (picking == null && selection.selectingFolders) {
                val selected = selectedCards
                val capabilities = selectionCapabilities(selected, selection.fileCount, selection.advanced, selection.canPinShortcut)
                val withFiles = selection.fileCount > 0
                FolderSelectionBar(
                    selection = selection,
                    selected = selected,
                    capabilities = capabilities,
                    onCopy = { browse?.onTransfer?.invoke(selected, false) },
                    onMove = { browse?.onTransfer?.invoke(selected, true) },
                    onRename = { selected.singleOrNull()?.let { dialog = FolderDialog.Rename(it) } },
                    // Delete only asks: the dialog counts what is inside and the folders go after it is confirmed.
                    onDelete = { dialog = FolderDialog.Delete(selected, withFiles) },
                    onProperties = {
                        dialog = if (selected.size == 1 && !withFiles) FolderDialog.Properties(selected.single()) else FolderDialog.SelectionProperties(selected)
                    },
                    onAddToAlbum = { browse?.onAddFoldersToAlbum?.invoke(selected) },
                    onChooseCover = { selected.singleOrNull()?.let { browse?.onChooseCover?.invoke(it) } },
                    onResetCover = { selected.singleOrNull()?.let { browse?.onResetCover?.invoke(it) } },
                    onShowEvenIfHidden = {
                        selected.singleOrNull()?.let { actions?.onToggleShowEvenIfHidden?.invoke(it) }
                        selection.onClear()
                    },
                    onShortcut = { selected.singleOrNull()?.let { browse?.onCreateShortcut?.invoke(it) } },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
    if (pathEntryOpen) {
        val current = state.crumbs.last().location
        PathEntryDialog(
            currentPath = current.relativePath?.trim('/').orEmpty(),
            onDismiss = { pathEntryOpen = false },
            onGo = { text ->
                pathEntryOpen = false
                parseTypedPath(text, current.volumeName ?: return@PathEntryDialog)?.let(onEnter)
            },
        )
    }
    dialog?.let { current ->
        FolderDialogs(
            current,
            close = { dialog = null },
            siblings = { folder -> state.folders.filter { it.key != folder.key }.map { it.name } },
            volumeLabel = { state.crumbs.firstOrNull()?.volumeLabel },
            actions = actions,
            browse = browse,
            fileCount = selection.fileCount,
        )
    }
}

/** The folder that holds the one at [location], in the same storage. */
private fun parentPath(location: FolderLocation): Pair<String?, String?> =
    location.volumeName to location.relativePath?.trimEnd('/')?.substringBeforeLast('/', "")

/** Whatever was asked about a folder, from the grid or from the list beside it. */
@Composable
private fun FolderDialogs(
    dialog: FolderDialog,
    close: () -> Unit,
    /** The names beside a folder, which it cannot take. */
    siblings: (FolderCardUi) -> List<String>,
    volumeLabel: (volumeName: String) -> String?,
    actions: FolderExplorerActions?,
    browse: FolderBrowseActions?,
    /** The files that are selected too. */
    fileCount: Long,
) {
    when (dialog) {
        is FolderDialog.Rename -> RenameDialog(
            folder = dialog.folder,
            siblings = siblings(dialog.folder),
            onDismiss = close,
            onConfirm = { name -> close(); actions?.onRename?.invoke(dialog.folder, name) },
        )
        is FolderDialog.Delete -> DeleteDialog(
            folders = dialog.folders,
            summarize = actions?.summarizeDelete ?: { null },
            alsoFiles = if (dialog.withFiles) fileCount else 0L,
            onDismiss = close,
            onConfirm = { close(); actions?.onDelete?.invoke(dialog.folders, dialog.withFiles) },
        )
        is FolderDialog.Properties -> PropertiesDialog(dialog.folder, volumeLabel, close)
        is FolderDialog.SelectionProperties -> SelectionPropertiesDialog(dialog.folders, fileCount, close)
        is FolderDialog.Exclude -> ExcludeDialog(
            folder = dialog.folder,
            onDismiss = close,
            onConfirm = { target -> close(); browse?.onSetExcluded?.invoke(target, true) },
        )
        is FolderDialog.Include -> IncludeDialog(
            folder = dialog.folder,
            onDismiss = close,
            onConfirm = { close(); browse?.onSetExcluded?.invoke(dialog.folder.location, false) },
        )
    }
}

@Composable
private fun FolderLevelGrid(
    state: FolderExplorerUiState.Folder,
    thumbnails: ThumbnailLoader?,
    onEnter: (FolderLocation) -> Unit,
    onOpenFiles: (AlbumSummary) -> Unit,
    actions: FolderExplorerActions?,
    media: LazyPagingItems<TimelineMedia>?,
    onMediaClick: (TimelineMedia, FolderMediaScope) -> Unit,
    onDialog: (FolderDialog) -> Unit,
    upActions: List<CustomAccessibilityAction>,
    picking: ExplorerMode.PickDestination?,
    browse: FolderBrowseActions?,
    selection: ExplorerSelection,
    scrollMemory: ScrollMemory,
    drag: ExplorerDragState,
    accepts: (ExplorerDragPayload, FolderLocation) -> Boolean,
    onDrop: ((ExplorerDragPayload, FolderLocation) -> Unit)?,
    servers: ServerFolderSection?,
    audio: FolderAudio?,
    dates: GridDates?,
    /** What the path takes above the first row. */
    top: Dp,
    locationKey: String,
    /** Where the list was the last time. */
    saved: Pair<Int, Int>?,
    gridState: LazyGridState,
) {
    // After a process death the folders are there before the paged files are, and a grid that is too short
    // clamps the saved index. Until the saved place exists, the grid is not recorded and is moved there once
    // enough items have loaded (or the files have finished loading and the place is gone).
    var restored by remember(locationKey) { mutableStateOf(saved == null) }
    val filesLoading by rememberUpdatedState(media?.loadState?.refresh is LoadState.Loading)
    LaunchedEffect(gridState, locationKey, restored) {
        if (restored) {
            snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
                .collect { scrollMemory.set(locationKey, it) }
        }
    }
    LaunchedEffect(gridState, locationKey, restored) {
        val target = saved ?: return@LaunchedEffect
        if (restored) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.totalItemsCount to filesLoading }.collect { (total, loading) ->
            if (total > target.first || !loading) {
                gridState.scrollToItem(target.first.coerceAtMost((total - 1).coerceAtLeast(0)), target.second)
                restored = true
            }
        }
    }
    val listMode = state.options.view == FolderViewMode.List && picking == null
    val filesAsList = state.options.fileView == FolderViewMode.List
    // Hidden files join the library files in one grid, in the same order, instead of a block of their own.
    val pagedMedia = if (state.media != null) media else null
    val pagedCount = pagedMedia?.itemCount ?: 0
    val pagedLoaded = pagedMedia == null ||
        (pagedMedia.loadState.refresh !is LoadState.Loading && pagedMedia.loadState.append.endOfPaginationReached)
    val placements = if (picking != null || state.hiddenItems.isEmpty()) {
        emptyList()
    } else {
        placeHiddenItems(
            filterHiddenItems(state.hiddenItems, state.options.fileFilter),
            state.options.fileSort,
            pagedCount,
            pagedLoaded,
            read = pagedMedia?.itemSnapshotList?.let { it.placeholdersBefore until it.placeholdersBefore + it.items.size } ?: (0 until pagedCount),
        ) { index ->
            pagedMedia?.peek(index)?.orderKey()
        }
    }
    val hiddenSlots = remember(placements) { IntArray(placements.size) { placements[it].mergedIndex } }
    val cards = if (picking == null) state.folders else state.folders.filter { it.location !in picking.sourceFolders }
    val pathLines = remember(cards) { cards.any { it.pathLabel != null } }
    val scope = state.media
    val hasFiles = picking == null && (scope != null && media != null || placements.isNotEmpty())
    val fileCount = if (hasFiles) pagedCount + placements.size else 0
    val sounds = audio?.takeIf { picking == null && state.sounds != null }
    val soundCount = sounds?.count ?: 0
    val labels = rememberGridScrollLabels()
    val counted = LocalContext.current.resources
    val scrollLabel: (Int) -> String? = { tile ->
        if (soundCount > 0) {
            sounds?.scrollLabel?.invoke(tile)
        } else if (hasFiles) {
            val slot = hiddenSlots.binarySearch(tile)
            if (slot >= 0) state.options.fileSort.scrollLabel(placements[slot].item.orderKey(), labels)
            else pagedMedia?.let { files ->
                (tile - (-slot - 1)).takeIf { it in 0 until files.itemCount }?.let(files::peek)
                    ?.let { state.options.fileSort.scrollLabel(it.orderKey(), labels) }
            }
        } else {
            cards.getOrNull(tile)?.let { folder ->
                state.options.sort.scrollLabel(folder, labels) {
                    counted.getQuantityString(R.plurals.folders_item_count, it.toIntClamped(), it.toIntClamped())
                }
            }
        }
    }
    val days = dates?.takeIf { hasFiles && !filesAsList }
    val gridDays = remember(days?.days, days?.grouping, placements) {
        days?.takeIf { it.days.isNotEmpty() }?.let { GridDays.of(daysWithHidden(it.days, placements, state.options.fileSort), it.grouping) }
    }
    // The titles count the hidden files too, which cannot be selected.
    val libraryDays = remember(days, hiddenSlots) {
        days?.let { all ->
            GridDates(all.days, all.grouping, all.onGroupingChange) { places ->
                val from = places.first - hiddenSlots.count { it < places.first }
                val until = places.last + 1 - hiddenSlots.count { it <= places.last }
                if (until > from) all.photosAt(from until until) else emptyList()
            }
        }
    }
    val dayActions = libraryDays.rememberDayActions(
        selecting = selection.selecting,
        photoAt = { place ->
            val slot = hiddenSlots.binarySearch(place)
            if (slot >= 0) null else (place + slot + 1).takeIf { it in 0 until pagedCount }?.let { pagedMedia?.peek(it) }
        },
        isSelected = { selection.isMediaSelected(it.key) },
        onSelect = { item, _ -> selection.onToggleMedia(item) },
    )
    FolderGrid(
        gridState = gridState,
        densityState = key(locationKey) { rememberTimelineDensityState() },
        tileCount = cards.size + fileCount + soundCount,
        tag = "folder-explorer-grid",
        // The folders and the files are two parts, each with its heading.
        narrowWhenFew = false,
        pinches = soundCount > 0 || !(listMode && (filesAsList || fileCount == 0)),
        gridModifier = Modifier.semantics { customActions = upActions },
        scrollLabel = scrollLabel.takeIf { !hasFiles || pagedMedia == null || pagedMedia.hasEveryPlace() },
        topPadding = top + 8.dp,
        // Room for the selection bar so the last row stays reachable.
        bottomPadding = if (selection.selecting) 96.dp else 24.dp,
    ) {
        val folderKey = { index: Int -> cards[index].key }
        val folderItem: @Composable LazyGridItemScope.(Int) -> Unit = { index ->
            val folder = cards[index]
            val open = {
                when (val action = folder.action) {
                    is FolderAction.Enter -> onEnter(action.location)
                    // A picker only navigates: a folder without sub-folders is entered, not opened as an album.
                    is FolderAction.OpenFiles -> if (picking != null) onEnter(folder.location) else onOpenFiles(action.album)
                }
            }
            val dnd = if (picking == null && onDrop != null) {
                Modifier
                    .explorerDragSource(
                        state = drag,
                        touchArmed = folder.key in selection.folders,
                        payload = { dragPayloadForFolder(folder, state.folders, selection).takeIf { selection.advanced } },
                    )
                    .explorerDropTarget(drag, folder.location, { accepts(it, folder.location) }, onDrop)
            } else {
                Modifier
            }
            Box((if (listMode) inset.padding(bottom = FolderRowGap) else Modifier).then(dnd), propagateMinConstraints = true) {
                FolderEntry(
                    folder = folder,
                    pathLines = pathLines,
                    loader = thumbnails,
                    actions = if (picking == null) actions else null,
                    browse = if (picking == null) browse else null,
                    onDialog = onDialog,
                    picking = picking != null,
                    listMode = listMode,
                    selection = if (picking == null) selection else ExplorerSelection.None,
                    onClick = open,
                )
            }
        }
        if (listMode) rows(cards.size, folderKey, content = folderItem) else tiles(cards.size, folderKey, content = folderItem)
        if (picking != null) return@FolderGrid
        serverFolders(servers)
        if (hasFiles) {
            sectionHeader("files-header", R.string.folders_files_in_folder)
            val pagedKey = pagedMedia?.itemKey { "media:${it.key.volumeName}:${it.key.mediaStoreId}" }
            val fileKey = { index: Int ->
                val slot = hiddenSlots.binarySearch(index)
                if (slot >= 0) {
                    placements[slot].item.let { "hidden:${it.volumeName}:${it.mediaStoreId}" }
                } else {
                    val paged = index - (-slot - 1)
                    // The paged list can shrink between composition and measure (a trash, a refresh).
                    if (pagedMedia != null && pagedKey != null && paged in 0 until pagedMedia.itemCount) pagedKey(paged) else "gap:$index"
                }
            }
            val fileItem: @Composable LazyGridItemScope.(Int) -> Unit = file@{ index ->
                val slot = hiddenSlots.binarySearch(index)
                val place = if (filesAsList) inset.padding(bottom = FolderRowGap) else Modifier
                if (slot >= 0) {
                    val item = placements[slot].item
                    val open: () -> Unit = { if (!selection.selecting) actions?.onOpenHiddenItem?.invoke(item) }
                    Box(place, propagateMinConstraints = true) {
                        if (filesAsList) HiddenRow(item, thumbnails, open) else FolderHiddenTile(item, thumbnails, tileEdgePx, open)
                    }
                    return@file
                }
                val paged = index - (-slot - 1)
                val loaded = pagedMedia?.takeIf { paged in 0 until it.itemCount }?.get(paged)
                if (loaded == null) {
                    // As tall as the ones that are here, so that the place in the list does not change.
                    if (filesAsList) Box(place.height(FolderListRowHeight)) else MediaGridTilePlaceholder(supportingLines = FileSupportingLines)
                }
                loaded?.let { item ->
                    val tileSelected = selection.isMediaSelected(item.key)
                    val dnd = if (onDrop != null) {
                        Modifier.explorerDragSource(
                            state = drag,
                            touchArmed = tileSelected,
                            payload = { dragPayloadForFile(item.key, state.folders, selection) },
                        )
                    } else {
                        Modifier
                    }
                    Box(place.then(dnd), propagateMinConstraints = true) {
                        // A ticked tile's long press starts a touch drag, so it must not untick it.
                        val longClick = { if (!tileSelected || onDrop == null) selection.onToggleMedia(item) }
                        val click: () -> Unit = { if (selection.selecting) selection.onToggleMedia(item) else if (scope != null) onMediaClick(item, scope) }
                        if (filesAsList) {
                            FolderMediaRow(item, thumbnails, selection.selecting, tileSelected, longClick, click)
                        } else {
                            FolderMediaTile(item, thumbnails, tileEdgePx, selection.selecting, tileSelected, longClick, click, dragOut = onDrop == null)
                        }
                    }
                }
            }
            if (filesAsList) rows(fileCount, fileKey, media = true, content = fileItem)
            else tiles(fileCount, fileKey, media = true, days = gridDays, dayActions = dayActions, content = fileItem)
        } else if (sounds == null) {
            state.files?.let { files ->
                line("files") {
                    Box(inset) { FilesCard(files) { (files.action as? FolderAction.OpenFiles)?.let { onOpenFiles(it.album) } } }
                }
            }
        }
        if (sounds != null && (soundCount > 0 || state.media == null)) {
            sectionHeader("audio-header", R.string.folders_audio_in_folder)
            if (soundCount > 0) tiles(soundCount, sounds.key, media = true) { index -> sounds.tile(index, tileEdgePx) }
            else line("audio-message") { sounds.message(inset) }
        }
    }
}

internal fun FolderGridScope.sectionHeader(key: String, title: Int) = line(key) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = inset.padding(top = 12.dp, bottom = 8.dp).semantics { heading() }.testTag("folder-$key"),
    )
}

private fun TimelineMedia.orderKey() = FileOrderKey(
    timelineSortMillis, displayName.orEmpty(), sizeBytes, dateModifiedSeconds * 1_000, relativePath.orEmpty(),
)

/** What the handle says of a file, by the order of the files. */
private fun FolderFileSort.scrollLabel(file: FileOrderKey, labels: GridScrollLabels): String? = when (this) {
    FolderFileSort.NewestFirst, FolderFileSort.OldestFirst -> labels.date(file.sortMillis)
    FolderFileSort.ModifiedNewest, FolderFileSort.ModifiedOldest -> labels.date(file.modifiedMillis)
    FolderFileSort.NameAscending, FolderFileSort.NameDescending,
    FolderFileSort.NameExactAscending, FolderFileSort.NameExactDescending -> labels.name(file.name)
    FolderFileSort.PathAscending, FolderFileSort.PathDescending -> file.folder.trimEnd('/').substringAfterLast('/').ifEmpty { null }
    FolderFileSort.SizeAscending, FolderFileSort.SizeDescending -> labels.size(file.sizeBytes)
    FolderFileSort.Random -> null
}

/** What the handle says of a folder, by the order of the folders. */
private fun FolderSortKey.scrollLabel(folder: FolderCardUi, labels: GridScrollLabels, count: (Long) -> String): String? = when (this) {
    FolderSortKey.Name, FolderSortKey.NameExact -> labels.name(folder.name)
    FolderSortKey.Changed -> folder.maxModifiedMillis?.let(labels::date)
    FolderSortKey.Date -> folder.maxSortMillis?.let(labels::date)
    FolderSortKey.Items -> count(folder.itemCount)
    FolderSortKey.Size -> labels.size(folder.sizeBytes)
    FolderSortKey.Random -> null
}

@Composable
internal fun volumeName(volumeName: String, label: String?): String =
    if (volumeName == PrimaryVolume) stringResource(R.string.folders_internal_storage) else label ?: volumeName

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Breadcrumb(
    crumbs: List<CrumbUi>,
    onEnter: (FolderLocation) -> Unit,
    upActions: List<CustomAccessibilityAction>,
    modifier: Modifier = Modifier,
    onEditPath: () -> Unit = {},
    drag: ExplorerDragState? = null,
    accepts: (ExplorerDragPayload, FolderLocation) -> Boolean = { _, _ -> false },
    onDrop: ((ExplorerDragPayload, FolderLocation) -> Unit)? = null,
) {
    val scroll = rememberScrollState()
    val editPathLabel = stringResource(R.string.folders_path_edit_action)
    // Deep paths overflow: keep the current folder in view.
    LaunchedEffect(crumbs) { scroll.scrollTo(scroll.maxValue) }
    val pathLabel = stringResource(R.string.folders_path_label)
    val currentLabel = stringResource(R.string.folders_current_folder)
    Row(
        modifier
            .fadingHorizontalScroll(scroll)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("folder-breadcrumb")
            .semantics {
                contentDescription = pathLabel
                collectionInfo = CollectionInfo(rowCount = 1, columnCount = crumbs.size)
                customActions = upActions + CustomAccessibilityAction(editPathLabel) { onEditPath(); true }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { index, crumb ->
            if (index > 0) {
                Icon(GalleryIcons.ChevronForward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val title = crumb.title ?: volumeName(crumb.volumeName, crumb.volumeLabel)
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(if (crumb.isCurrent) colors.secondaryContainer else colors.surface)
                    .then(
                        if (drag != null && onDrop != null) {
                            Modifier.explorerDropTarget(drag, crumb.location, { accepts(it, crumb.location) }, onDrop)
                        } else {
                            Modifier
                        },
                    )
                    .combinedClickable(
                        role = Role.Button,
                        onLongClickLabel = editPathLabel,
                        onLongClick = onEditPath,
                    ) { onEnter(crumb.location) }
                    .padding(horizontal = 12.dp)
                    .testTag("folder-crumb-$index")
                    .semantics {
                        collectionItemInfo = CollectionItemInfo(0, 1, index, 1)
                        selected = crumb.isCurrent
                        if (crumb.isCurrent) stateDescription = currentLabel
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (crumb.isCurrent) colors.onSecondaryContainer else colors.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RevokedNotice(count: Int, onUnhide: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.errorContainer,
        contentColor = colors.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("folder-revoked-notice"),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                pluralStringResource(R.plurals.folders_revoked_notice, count, count),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(
                onClick = onUnhide,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onErrorContainer),
                modifier = Modifier.align(Alignment.End).testTag("folder-revoked-unhide"),
            ) { Text(stringResource(R.string.folders_revoked_action)) }
        }
    }
}

@Composable
internal fun Cover(cover: MediaKey?, loader: ThumbnailLoader?, modifier: Modifier) {
    val (bitmap, failed) = rememberCoverPicture(loader, cover)
    Box(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } ?: if (failed) BrokenMediaPlate(isVideo = false)
        else Icon(GalleryIcons.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun countText(count: Long): String {
    val clamped = count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    return pluralStringResource(R.plurals.folders_item_count, clamped, clamped)
}

@Composable
private fun summaryText(count: Long, bytes: Long): String =
    stringResource(R.string.folders_card_summary, countText(count), Formatter.formatShortFileSize(LocalContext.current, bytes))

@Composable
private fun dateRangeText(min: Long?, max: Long?): String? {
    if (min == null || max == null) return null
    return DateUtils.formatDateRange(
        LocalContext.current,
        min,
        max,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
    )
}

private fun Long.toIntClamped(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

/** The actions of one folder, in a row of a list. */
@Composable
private fun FolderMenuButton(folder: FolderCardUi, actions: FolderExplorerActions?, browse: FolderBrowseActions?, onDialog: (FolderDialog) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("folder-card-menu-${folder.key}")) {
            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.folders_more_options_for, folder.name))
        }
        FolderMenu(folder, actions, browse, open, { open = false }, onDialog)
    }
}

/** A folder as a card or, in list view, a row; owns its overflow menu and its selection look. */
@Composable
private fun FolderEntry(
    folder: FolderCardUi,
    /** Some folder of the grid says where it is, so all of them keep room for it. */
    pathLines: Boolean,
    loader: ThumbnailLoader?,
    actions: FolderExplorerActions?,
    browse: FolderBrowseActions?,
    onDialog: (FolderDialog) -> Unit,
    picking: Boolean,
    listMode: Boolean,
    selection: ExplorerSelection,
    onClick: () -> Unit,
) {
    val isAndroidTree = folder.location.relativePath?.let { isAndroidAppTree(it) } == true
    val hasMenu = !picking && (browse != null || (actions != null && !isAndroidTree))
    val selecting = selection.selecting
    val selected = folder.key in selection.folders
    val canSelect = !picking && browse != null
    val menu: (@Composable () -> Unit)? = if (hasMenu) ({ FolderMenuButton(folder, actions, browse, onDialog) }) else null
    val click = { if (selecting) selection.onToggleFolder(folder) else onClick() }
    val longClick = if (canSelect) ({ if (!(selected && browse?.onDrop != null && selection.advanced)) selection.onToggleFolder(folder) }) else null
    // The dimmed card's badge is a shortcut back to the library: it opens the Include dialog.
    val include: (() -> Unit)? = if (browse != null && !picking && !selecting && folder.location.relativePath != null) {
        { onDialog(FolderDialog.Include(folder)) }
    } else {
        null
    }
    if (listMode) {
        FolderRow(folder, loader, selecting, selected, picking, click, longClick, menu, include)
    } else {
        FolderCardTile(folder, pathLines, loader, picking, selecting, selected, click, longClick, include)
    }
}

/** A folder of the device in the grid. Its actions are in the bar that a long press opens. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderCardTile(
    folder: FolderCardUi,
    pathLines: Boolean,
    loader: ThumbnailLoader?,
    picking: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onInclude: (() -> Unit)?,
) {
    val selectedState = stringResource(R.string.folders_selected_state)
    val selectLabel = stringResource(R.string.folders_select_action)
    val includeLabel = stringResource(R.string.folders_excluded_badge_include)
    val counts = cardCountText(folder)
    val dates = shortDateRangeText(folder.minSortMillis, folder.maxSortMillis)
    val hidden = folder.isHidden && !picking
    val description = listOfNotNull(
        folder.name, folder.pathLabel, counts, dates,
        if (folder.isPinned) stringResource(R.string.folders_pinned_description) else null,
        if (hidden) stringResource(R.string.folders_hidden_badge) else null,
        if (folder.isExcluded) stringResource(R.string.folders_excluded_badge) else null,
    ).joinToString(", ")
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    FolderTile(
        name = folder.name,
        previews = folder.pictures,
        picture = { rememberCoverPicture(loader, it).bitmap },
        identity = folder.key,
        dimmed = folder.isExcluded,
        below = folder.pathLabel,
        facts = listOfNotNull(counts, dates).joinToString("\n"),
        supportingLines = if (pathLines) 3 else 2,
        selected = selected,
        selecting = selecting,
        hovered = hovered && onLongClick != null,
        onAffordanceToggle = onLongClick,
        overlay = {
            Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (folder.isPinned) FolderMark(GalleryIcons.Pin, "folder-pinned-badge")
                if (hidden) FolderMark(GalleryIcons.VisibilityOff, "folder-hidden-badge")
                if (folder.isExcluded) FolderMark(GalleryIcons.Block, "folder-excluded-badge")
            }
        },
        modifier = Modifier
            .testTag("folder-card-${folder.key}")
            .hoverable(interaction)
            .combinedClickable(role = Role.Button, onLongClickLabel = selectLabel, onLongClick = onLongClick, onClick = onClick)
            .semantics {
                contentDescription = description
                if (selecting) { this.selected = selected; if (selected) stateDescription = selectedState }
                if (folder.isExcluded && onInclude != null) customActions = listOf(CustomAccessibilityAction(includeLabel) { onInclude(); true })
            },
    )
}

/** What is special about a folder, as a small mark on its tile; the tile says it in words. */
@Composable
internal fun FolderMark(icon: ImageVector, tag: String) {
    Box(
        Modifier.size(20.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(12.dp))
    }
}

/** The first line of a folder card: "15 items · 7.3 MB", "2 folders" for a folder without media, or "Empty folder". */
@Composable
internal fun cardCountText(folder: FolderCardUi): String = when (val line = cardCountLine(folder)) {
    CardCountLine.Empty -> stringResource(R.string.folders_empty_directory)
    is CardCountLine.Items -> summaryText(line.count, line.bytes)
    is CardCountLine.Folders -> pluralStringResource(R.plurals.folders_subfolder_count, line.count, line.count)
}

/** A short, localized date range such as "Jul 3 – 9, 2026", "Jun – Oct 2026" or "2023 – 2026"; null without dates. */
@Composable
internal fun shortDateRangeText(min: Long?, max: Long?): String? {
    if (min == null || max == null) return null
    val locale = LocalConfiguration.current.locales[0]
    return remember(min, max, locale) {
        runCatching {
            val skeleton = dateRangeSkeleton(min, max, java.time.ZoneId.systemDefault())
            android.icu.text.DateIntervalFormat.getInstance(skeleton, locale)
                .format(android.icu.util.DateInterval(minOf(min, max), maxOf(min, max)))
        }.getOrNull()
    }
}

@Composable
internal fun HiddenBadge(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.testTag("folder-hidden-badge"),
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(GalleryIcons.VisibilityOff, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(stringResource(R.string.folders_hidden_badge), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun FolderMenu(
    folder: FolderCardUi,
    actions: FolderExplorerActions?,
    browse: FolderBrowseActions?,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onDialog: (FolderDialog) -> Unit,
) {
    val isAndroidTree = folder.location.relativePath?.let { isAndroidAppTree(it) } == true
    GalleryDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (browse != null) {
            GalleryMenuItem(
                text = stringResource(if (folder.isPinned) R.string.folders_menu_unpin else R.string.folders_menu_pin),
                onClick = { onDismiss(); browse.onTogglePin(folder) },
                icon = GalleryIcons.Pin,
                testTag = "folder-menu-pin",
            )
            if (folder.location.relativePath != null) {
                GalleryMenuItem(
                    text = stringResource(if (folder.isExcluded) R.string.folders_menu_include else R.string.folders_menu_exclude),
                    onClick = {
                        onDismiss()
                        onDialog(if (folder.isExcluded) FolderDialog.Include(folder) else FolderDialog.Exclude(folder))
                    },
                    icon = GalleryIcons.Block,
                    testTag = "folder-menu-exclude",
                )
            }
            if (folder.itemCount > 0) {
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_add_to_album),
                    onClick = { onDismiss(); browse.onAddFoldersToAlbum(listOf(folder)) },
                    icon = GalleryIcons.Album,
                    testTag = "folder-menu-album",
                )
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_cover),
                    onClick = { onDismiss(); browse.onChooseCover(folder) },
                    icon = GalleryIcons.Photo,
                    testTag = "folder-menu-cover",
                )
            }
            if (folder.hasCustomCover) {
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_cover_reset),
                    onClick = { onDismiss(); browse.onResetCover(folder) },
                    icon = GalleryIcons.Undo,
                    testTag = "folder-menu-cover-reset",
                )
            }
            browse.onCreateShortcut?.let { shortcut ->
                if (folder.location.relativePath != null) {
                    GalleryMenuItem(
                        text = stringResource(R.string.folders_menu_shortcut),
                        onClick = { onDismiss(); shortcut(folder) },
                        icon = GalleryIcons.OpenInNew,
                        testTag = "folder-menu-shortcut",
                    )
                }
            }
        }
        if (browse != null && actions != null && !isAndroidTree) GalleryMenuDivider()
        if (actions != null && !isAndroidTree) {
            // Hide does nothing in a standard top-level folder: the system removes a .nomedia placed there.
            if (!folder.isHidden && !folder.isEmptyDirectory && !isStandardFolder(folder.location.relativePath)) {
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_hide),
                    onClick = { onDismiss(); actions.onHide(folder) },
                    icon = GalleryIcons.VisibilityOff,
                    testTag = "folder-menu-hide",
                )
            }
            if (folder.isHidden && folder.isHiddenByApp) {
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_unhide),
                    onClick = { onDismiss(); actions.onUnhide(folder) },
                    icon = GalleryIcons.Visibility,
                    testTag = "folder-menu-unhide",
                )
            }
            if (folder.isHidden && folder.location.relativePath != null) {
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_show_even_if_hidden),
                    onClick = { onDismiss(); actions.onToggleShowEvenIfHidden(folder) },
                    icon = GalleryIcons.Visibility,
                    checked = folder.showEvenIfHidden,
                    checkedDescription = stringResource(R.string.folders_menu_checked),
                    testTag = "folder-menu-show-even-if-hidden",
                )
            }
            if (!folder.isEmptyDirectory) {
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_copy),
                    onClick = { onDismiss(); actions.onCopy(folder) },
                    icon = GalleryIcons.ContentCopy,
                    testTag = "folder-menu-copy",
                )
            }
            if (!isStandardFolder(folder.location.relativePath)) {
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_move),
                    onClick = { onDismiss(); actions.onMove(folder) },
                    icon = GalleryIcons.DriveFileMove,
                    testTag = "folder-menu-move",
                )
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_rename),
                    onClick = { onDismiss(); onDialog(FolderDialog.Rename(folder)) },
                    icon = GalleryIcons.Rename,
                    testTag = "folder-menu-rename",
                )
                GalleryMenuDivider()
                GalleryMenuItem(
                    text = stringResource(R.string.folders_menu_delete),
                    destructive = true,
                    onClick = { onDismiss(); onDialog(FolderDialog.Delete(listOf(folder))) },
                    icon = GalleryIcons.Trash,
                    testTag = "folder-menu-delete",
                )
            }
        }
        if (browse != null || (actions != null && !isAndroidTree)) GalleryMenuDivider()
        GalleryMenuItem(
            text = stringResource(R.string.folders_menu_properties),
            onClick = { onDismiss(); onDialog(FolderDialog.Properties(folder)) },
            icon = GalleryIcons.Info,
            testTag = "folder-menu-properties",
        )
    }
}

@Composable
private fun RenameDialog(
    folder: FolderCardUi,
    siblings: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) = RenameFolderDialog(
    currentName = folder.location.leafName().orEmpty(),
    // A compacted card ("A/B") stands for the deepest folder, whose real siblings are not listed here.
    siblings = if ('/' in folder.name) emptyList() else siblings,
    onDismiss = onDismiss,
    onConfirm = onConfirm,
)

/** Asks for the new name of the folder called [currentName]; [siblings] are the names already next to it. */
@Composable
fun RenameFolderDialog(
    currentName: String,
    siblings: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    val problem = validateFolderName(name, siblings)
    val unchanged = name.trim() == currentName
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folders_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.folders_rename_label)) },
                singleLine = true,
                isError = problem != null && !unchanged,
                supportingText = {
                    if (problem != null && !unchanged) Text(stringResource(problem.messageRes()))
                },
                modifier = Modifier.fillMaxWidth().testTag("folder-rename-field"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = problem == null && !unchanged,
                modifier = Modifier.testTag("folder-rename-confirm"),
            ) { Text(stringResource(R.string.folders_rename_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.folders_cancel)) } },
    )
}

/** Asks for the name of a new folder inside the current one; [siblings] are the names already there. */
@Composable
fun NewFolderDialog(siblings: List<String>, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val problem = validateFolderName(name, siblings)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folders_new_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.folders_rename_label)) },
                singleLine = true,
                isError = problem != null && name.isNotEmpty(),
                supportingText = {
                    if (problem != null && name.isNotEmpty()) Text(stringResource(problem.messageRes()))
                },
                modifier = Modifier.fillMaxWidth().testTag("folder-new-field"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name.trim()) },
                enabled = problem == null,
                modifier = Modifier.testTag("folder-new-confirm"),
            ) { Text(stringResource(R.string.folders_new_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.folders_cancel)) } },
    )
}

private fun FolderNameProblem.messageRes(): Int = when (this) {
    FolderNameProblem.Blank -> R.string.folders_name_blank
    FolderNameProblem.InvalidCharacters -> R.string.folders_name_invalid
    FolderNameProblem.Reserved -> R.string.folders_name_reserved
    FolderNameProblem.TooLong -> R.string.folders_name_too_long
    FolderNameProblem.AlreadyExists -> R.string.folders_name_exists
}

/** What the delete dialog knows about the folders: still counting, counted, or not readable. */
private sealed interface DeleteScan {
    data object Counting : DeleteScan
    data object Unreadable : DeleteScan
    data class Counted(val summary: FolderDeleteSummary) : DeleteScan
}

/** Whether the folder can be deleted from the explorer (not a volume root, a standard folder or the Android tree). */
internal fun FolderCardUi.isDeletable(): Boolean {
    val path = location.relativePath ?: return false
    return !isStandardFolder(path) && !isAndroidAppTree(path)
}

/**
 * Confirms deleting [folders] with everything on the disk below them. The dialog counts the real
 * contents first (every file, not only the indexed photos and videos) and cannot be confirmed before
 * the count is known, or while the folders hold items of the Trash.
 */
@Composable
internal fun DeleteDialog(
    folders: List<FolderCardUi>,
    summarize: suspend (List<FolderCardUi>) -> FolderDeleteSummary?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    /** Files ticked next to the folders; they move to the Trash in the same step. */
    alsoFiles: Long = 0,
) {
    val context = LocalContext.current
    val allEmpty = folders.all { it.isEmptyDirectory && it.subfolderCount == 0 }
    val scan by produceState<DeleteScan>(DeleteScan.Counting, folders) {
        value = if (allEmpty) {
            DeleteScan.Counted(FolderDeleteSummary())
        } else {
            summarize(folders)?.let { DeleteScan.Counted(it) } ?: DeleteScan.Unreadable
        }
    }
    val counted = (scan as? DeleteScan.Counted)?.summary
    val blockedByTrash = counted != null && counted.trashedFiles > 0
    val title = when {
        allEmpty && folders.size == 1 -> stringResource(R.string.folders_delete_title)
        folders.size == 1 -> stringResource(R.string.folders_delete_all_title)
        else -> pluralStringResource(R.plurals.folders_delete_many_title, folders.size, folders.size)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.testTag("folder-delete-dialog"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (allEmpty) {
                    Text(
                        if (folders.size == 1) {
                            stringResource(R.string.folders_delete_body, folders.single().name)
                        } else {
                            pluralStringResource(R.plurals.folders_delete_intro_many, folders.size, folders.size)
                        },
                    )
                    if (alsoFiles > 0) {
                        val files = alsoFiles.toIntClamped()
                        Text(
                            pluralStringResource(R.plurals.folders_delete_also_files, files, files),
                            modifier = Modifier.testTag("folder-delete-also-files"),
                        )
                    }
                    return@Column
                }
                Text(
                    if (folders.size == 1) {
                        stringResource(R.string.folders_delete_intro, folders.single().name)
                    } else {
                        pluralStringResource(R.plurals.folders_delete_intro_many, folders.size, folders.size)
                    },
                )
                when (val current = scan) {
                    DeleteScan.Counting -> Text(
                        stringResource(R.string.folders_delete_counting),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("folder-delete-counting"),
                    )
                    DeleteScan.Unreadable -> Text(
                        stringResource(R.string.folders_delete_count_failed),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("folder-delete-unreadable"),
                    )
                    is DeleteScan.Counted -> DeleteSummaryLines(current.summary, Formatter.formatFileSize(context, current.summary.bytes))
                }
                if (alsoFiles > 0) {
                    val files = alsoFiles.toIntClamped()
                    Text(
                        pluralStringResource(R.plurals.folders_delete_also_files, files, files),
                        modifier = Modifier.testTag("folder-delete-also-files"),
                    )
                }
                if (counted != null && !blockedByTrash) {
                    Text(
                        stringResource(R.string.folders_delete_irreversible),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.testTag("folder-delete-irreversible"),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = counted != null && !blockedByTrash,
                modifier = Modifier.testTag("folder-delete-confirm"),
            ) { Text(stringResource(R.string.folders_delete_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("folder-delete-cancel")) {
                Text(stringResource(R.string.folders_cancel))
            }
        },
    )
}

@Composable
private fun DeleteSummaryLines(summary: FolderDeleteSummary, size: String) {
    val bullet = MaterialTheme.typography.bodyMedium
    @Composable
    fun line(text: String, tag: String, error: Boolean = false) = Text(
        "• $text",
        style = bullet,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag(tag),
    )
    val files = summary.files.toIntClamped()
    line(pluralStringResource(R.plurals.folders_delete_files, files, files) + " · " + size, "folder-delete-files")
    if (summary.folders > 0) {
        val folders = summary.folders.toIntClamped()
        line(pluralStringResource(R.plurals.folders_delete_subfolders, folders, folders), "folder-delete-subfolders")
    }
    if (summary.otherFiles > 0) {
        val other = summary.otherFiles.toIntClamped()
        line(pluralStringResource(R.plurals.folders_delete_other, other, other), "folder-delete-other")
    }
    if (summary.hiddenMedia > 0) {
        val hidden = summary.hiddenMedia.toIntClamped()
        line(pluralStringResource(R.plurals.folders_delete_hidden, hidden, hidden), "folder-delete-hidden")
    }
    if (summary.trashedFiles > 0) {
        val trashed = summary.trashedFiles.toIntClamped()
        line(pluralStringResource(R.plurals.folders_delete_has_trash, trashed, trashed), "folder-delete-trash", error = true)
    }
}

@Composable
private fun PropertiesDialog(folder: FolderCardUi, volumeLabel: (String) -> String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val path = buildString {
        append(folder.location.volumeName?.let { volumeName(it, volumeLabel(it)) }.orEmpty())
        folder.location.relativePath?.trim('/')?.takeIf { it.isNotEmpty() }?.let { append('/').append(it) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(folder.name) },
        text = {
            Column(Modifier.testTag("folder-properties"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PropertyRow(stringResource(R.string.folders_prop_path), path)
                PropertyRow(
                    stringResource(R.string.folders_prop_items),
                    stringResource(R.string.folders_here_total, folder.directCount.toIntClamped(), folder.itemCount.toIntClamped()),
                )
                PropertyRow(stringResource(R.string.folders_prop_subfolders), folder.subfolderCount.toString())
                PropertyRow(stringResource(R.string.folders_prop_size), Formatter.formatFileSize(context, folder.sizeBytes))
                dateRangeText(folder.minSortMillis, folder.maxSortMillis)?.let {
                    PropertyRow(stringResource(R.string.folders_prop_dates), it)
                }
                PropertyRow(
                    stringResource(R.string.folders_prop_status),
                    stringResource(if (folder.isHidden) R.string.folders_prop_hidden else R.string.folders_prop_visible),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.folders_close)) } },
    )
}

/** Properties of several ticked folders (and the number of files ticked with them) added up. */
@Composable
private fun SelectionPropertiesDialog(folders: List<FolderCardUi>, fileCount: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val totals = selectionTotals(folders)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.folders_selection_properties_title, folders.size, folders.size)) },
        text = {
            Column(Modifier.testTag("folder-selection-properties-dialog"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PropertyRow(stringResource(R.string.folders_prop_items), countText(totals.items))
                PropertyRow(stringResource(R.string.folders_prop_subfolders), totals.subfolders.toString())
                PropertyRow(stringResource(R.string.folders_prop_size), Formatter.formatFileSize(context, totals.bytes))
                if (fileCount > 0) {
                    val files = fileCount.toIntClamped()
                    PropertyRow(stringResource(R.string.folders_prop_selected_files), pluralStringResource(R.plurals.folders_item_count, files, files))
                }
                PropertyRow(stringResource(R.string.folders_prop_names), folders.joinToString(", ") { it.name })
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.folders_close)) } },
    )
}

@Composable
private fun PropertyRow(label: String, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}


/** The thumbnail of a hidden item: the shared loader first, then the file itself. Failed when neither works. */
@Composable
internal fun hiddenThumbnail(item: HiddenItemUi, loader: ThumbnailLoader?, sizePx: Int = TileThumbnailPx): MediaTilePicture {
    val request = remember(item.volumeName, item.mediaStoreId, sizePx) {
        ThumbnailRequest(MediaKey(item.volumeName, item.mediaStoreId), 1L, sizePx, sizePx)
    }
    val picture by produceState(MediaTilePicture(loader?.cached(request)), request, loader, item.absolutePath) {
        val path = item.absolutePath
        if (value.bitmap != null || (loader == null && path == null)) return@produceState
        val bitmap = try { loader?.load(request) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
            ?: path?.let { withContext(Dispatchers.IO) { decodeFileThumbnail(it, item.isVideo, sizePx) } }
        value = MediaTilePicture(bitmap, failed = bitmap == null)
    }
    return picture
}

/** What TalkBack says for a hidden file: its name first, because the grid does not show it. */
@Composable
internal fun hiddenDescription(item: HiddenItemUi, sizeShown: Boolean): String {
    val date = DateUtils.formatDateTime(
        LocalContext.current,
        item.dateMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
    )
    val type = stringResource(if (item.isVideo) R.string.folders_hidden_video_description else R.string.folders_hidden_photo_description, date)
    val size = if (sizeShown) Formatter.formatShortFileSize(LocalContext.current, item.sizeBytes) else null
    return listOfNotNull(item.name.takeIf { it.isNotBlank() }, type, size).joinToString(", ")
}

/** The small "hidden" marker on the corner of a hidden file: a container chip with the crossed-out eye. */
@Composable
internal fun HiddenFileChip(modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.testTag("folder-hidden-file-badge"),
    ) {
        Icon(GalleryIcons.VisibilityOff, contentDescription = null, modifier = Modifier.padding(4.dp).size(14.dp))
    }
}

/** A hidden file as a row of the list view, shaped like the rows of the other files. */
@Composable
private fun HiddenRow(item: HiddenItemUi, loader: ThumbnailLoader?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (bitmap, failed) = hiddenThumbnail(item, loader)
    val description = hiddenDescription(item, sizeShown = true)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("folder-hidden-item-${item.mediaStoreId}")
            .clip(MaterialTheme.shapes.medium)
            .clearAndSetSemantics {
                contentDescription = description
                this.onClick { onClick(); true }
            }
            .clickable(role = Role.Button, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.small).background(colors.surfaceContainerHighest)) {
                bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Box(Modifier.fillMaxSize().background(colors.surface.copy(alpha = HiddenFileScrimAlpha)))
                if (failed) BrokenMediaPlate(item.isVideo, Modifier.align(Alignment.Center))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    fileSummaryText(item.sizeBytes, item.dateMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HiddenFileChip()
        }
    }
}

/** How much of the surface colour covers a hidden file's thumbnail. */
internal const val HiddenFileScrimAlpha = 0.6f

@Composable
private fun FilesCard(files: FolderCardUi, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("folder-files-card"),
        colors = CardDefaults.cardColors(containerColor = colors.secondaryContainer),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(GalleryIcons.Image, contentDescription = null, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.folders_files_in_folder), style = MaterialTheme.typography.titleMedium)
                Text(summaryText(files.itemCount, files.sizeBytes), style = MaterialTheme.typography.bodyMedium)
            }
            Icon(GalleryIcons.ChevronForward, contentDescription = null)
        }
    }
}

/** A storage of the device: how much it has and how much room is left are why somebody picks one. */
@Composable
private fun VolumeRow(volume: VolumeCardUi, loader: ThumbnailLoader?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("folder-volume-${volume.volumeName}"),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Cover(volume.cover, loader, Modifier.size(72.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(volumeName(volume.volumeName, volume.label), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(summaryText(volume.itemCount, volume.sizeBytes), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                val free = volume.freeBytes
                val total = volume.totalBytes
                if (free != null && total != null) {
                    Text(
                        stringResource(
                            R.string.folders_storage_space,
                            Formatter.formatShortFileSize(context, free),
                            Formatter.formatShortFileSize(context, total),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
