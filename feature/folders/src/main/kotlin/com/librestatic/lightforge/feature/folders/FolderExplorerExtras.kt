package com.librestatic.lightforge.feature.folders

import com.librestatic.lightforge.core.designsystem.LocalMediaTileWholeChange
import com.librestatic.lightforge.core.designsystem.MediaTileWholeMenuItemTag
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.labelRes
import com.librestatic.lightforge.feature.photos.R as PhotosR
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySelectionAction
import com.librestatic.lightforge.core.designsystem.GallerySelectionBar
import com.librestatic.lightforge.core.designsystem.LocalMediaTileDetailsChange
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsMenuItemTag
import com.librestatic.lightforge.core.designsystem.R as DesignR
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader

/**
 * What the explorer offers in every mode, with or without All files access: pinning, the folder rules
 * (exclude or include a folder and everything below it), the folder cover, a launcher shortcut and the
 * search field.
 */
class FolderBrowseActions(
    val onTogglePin: (FolderCardUi) -> Unit,
    /** Excludes ([excluded] true) or includes the folder at the location, together with everything below it. */
    val onSetExcluded: (FolderLocation, Boolean) -> Unit,
    val onQueryChange: (String) -> Unit,
    val onCloseSearch: () -> Unit,
    /** The search field is open. */
    val searching: Boolean = false,
    /** Opens the cover chooser of the folder. */
    val onChooseCover: (FolderCardUi) -> Unit = {},
    /** Goes back to the automatic cover. */
    val onResetCover: (FolderCardUi) -> Unit = {},
    /** Pins a launcher shortcut that opens the folder; null when the launcher cannot pin shortcuts. */
    val onCreateShortcut: ((FolderCardUi) -> Unit)? = null,
    /** Adds everything in the folders (and below them) to an album chosen next. */
    val onAddFoldersToAlbum: (List<FolderCardUi>) -> Unit = {},
    /** Starts a move or copy of the folders (and of the ticked files, which the host knows) to a picked folder. */
    val onTransfer: (List<FolderCardUi>, move: Boolean) -> Unit = { _, _ -> },
    /**
     * Moves what a drag carried into the folder it was dropped on (plan 7.11); null turns dragging off. The
     * host resolves the ticked files and runs the same move as the destination picker.
     */
    val onDrop: ((ExplorerDragPayload, FolderLocation) -> Unit)? = null,
)

/** The tree pane of the large-screen explorer: its [rows] and the open/close toggle of a row. */
class FolderTreeUi(
    val rows: List<TreeRowUi>,
    val onToggle: (TreeRowUi) -> Unit,
)

/**
 * Mixed selection of folder cards and files. Folder cards are selected here (by [FolderCardUi.key]); media
 * tiles are selected in the gallery's own selection, which the host reads through [mediaSelecting],
 * [fileCount] and [isMediaSelected]. While any folder is ticked this bar replaces the file bar, so one bar
 * serves both and the count is the sum.
 */
class ExplorerSelection(
    val folders: Set<String> = emptySet(),
    val mediaSelecting: Boolean = false,
    /** Files ticked in the gallery selection. */
    val fileCount: Long = 0,
    /** The advanced storage mode is active. */
    val advanced: Boolean = false,
    val isMediaSelected: (MediaKey) -> Boolean = { false },
    val onToggleFolder: (FolderCardUi) -> Unit = {},
    val onToggleMedia: (TimelineMedia) -> Unit = {},
    /** Ticks every folder card and every file of the level. */
    val onSelectAll: () -> Unit = {},
    /** Clears the folders and the files. */
    val onClear: () -> Unit = {},
    /** The bulk folder actions; each acts on the selected cards. */
    val onPinFolders: (Boolean) -> Unit = {},
    val onExcludeFolders: (Boolean) -> Unit = {},
    val onHideFolders: ((Boolean) -> Unit)? = null,
    /** The launcher can pin a shortcut. */
    val canPinShortcut: Boolean = false,
    /** Moves the ticked files to the Trash (Delete key with only files ticked). */
    val onTrashFiles: () -> Unit = {},
) {
    val selectingFolders: Boolean get() = folders.isNotEmpty()
    val selecting: Boolean get() = selectingFolders || mediaSelecting

    companion object {
        val None = ExplorerSelection()
    }
}

/** Remembers where each folder's grid was scrolled; the host keeps one so it also survives the process. */
interface ScrollMemory {
    fun get(key: String): Pair<Int, Int>?
    fun set(key: String, position: Pair<Int, Int>)
}

class InMemoryScrollMemory : ScrollMemory {
    private val positions = HashMap<String, Pair<Int, Int>>()
    override fun get(key: String) = positions[key]
    override fun set(key: String, position: Pair<Int, Int>) {
        positions[key] = position
    }
}

/** Encodes scroll positions as "key\tindex\toffset" lines for saved state. */
fun encodeScrollPositions(positions: Map<String, Pair<Int, Int>>): List<String> =
    positions.entries.toList().takeLast(MaxRememberedScrolls).map { (key, value) -> "$key\t${value.first}\t${value.second}" }

fun decodeScrollPositions(lines: List<String>?): Map<String, Pair<Int, Int>> =
    lines.orEmpty().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size != 3) return@mapNotNull null
        val index = parts[1].toIntOrNull() ?: return@mapNotNull null
        val offset = parts[2].toIntOrNull() ?: return@mapNotNull null
        parts[0] to (index to offset)
    }.toMap()

private const val MaxRememberedScrolls = 64

/** A ring and check that mark a selected card or tile. Uses the primary pair only. */
@Composable
internal fun SelectionCheck(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (selected) colors.primary else colors.surfaceContainerHighest,
        contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        modifier = modifier.size(24.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                if (selected) GalleryIcons.Check else GalleryIcons.Unchecked,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
internal fun ExcludedBadge(modifier: Modifier = Modifier, onInclude: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val includeLabel = stringResource(R.string.folders_excluded_badge_include)
    Surface(
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        modifier = modifier
            .testTag("folder-excluded-badge")
            .then(if (onInclude != null) Modifier.clickable(onClickLabel = includeLabel, role = Role.Button, onClick = onInclude) else Modifier),
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(GalleryIcons.Block, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(stringResource(R.string.folders_excluded_badge), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun PinnedBadge(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.folders_pinned_description)
    Surface(
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shape = CircleShape,
        modifier = modifier.size(24.dp).testTag("folder-pinned-badge").semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(GalleryIcons.Pin, contentDescription = null, modifier = Modifier.size(14.dp))
        }
    }
}

/** The quick folder-name filter above the breadcrumb: a labelled field with a clear button. */
@Composable
internal fun FolderSearchField(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        label = { Text(stringResource(R.string.folders_search_label)) },
        leadingIcon = { Icon(GalleryIcons.Search, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = onClose, modifier = Modifier.testTag("folder-search-close")) {
                Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.folders_search_close))
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus).testTag("folder-search-field"),
    )
}

/** Type or paste a path to jump to; the host clamps it to the nearest existing folder. */
@Composable
internal fun PathEntryDialog(currentPath: String, onDismiss: () -> Unit, onGo: (String) -> Unit) {
    var text by remember { mutableStateOf(currentPath) }
    val parsed = parseTypedPath(text, "x")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folders_path_dialog_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.folders_path_field)) },
                supportingText = { Text(stringResource(R.string.folders_path_example)) },
                singleLine = true,
                isError = text.isNotBlank() && parsed == null,
                modifier = Modifier.fillMaxWidth().testTag("folder-path-field"),
            )
        },
        confirmButton = {
            TextButton(onClick = { onGo(text) }, enabled = parsed != null, modifier = Modifier.testTag("folder-path-go")) {
                Text(stringResource(R.string.folders_path_go))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.folders_cancel)) } },
    )
}

/** Which of the folder and its ancestors to exclude (the user's "exclude the parent?" choice). */
@Composable
internal fun ExcludeDialog(folder: FolderCardUi, onDismiss: () -> Unit, onConfirm: (FolderLocation) -> Unit) {
    val chain = remember(folder.location) { excludableChain(folder.location) }
    var chosen by remember(folder.location) { mutableStateOf(chain.firstOrNull()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folders_exclude_title)) },
        text = {
            Column {
                Text(stringResource(R.string.folders_exclude_body), style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup().padding(top = 8.dp)) {
                    chain.forEachIndexed { index, location ->
                        val label = location.relativePath.orEmpty().trim('/')
                        ListItem(
                            headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(stringResource(if (index == 0) R.string.folders_exclude_this else R.string.folders_exclude_parent))
                            },
                            leadingContent = { RadioButton(selected = chosen == location, onClick = null) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            modifier = Modifier
                                .selectable(selected = chosen == location, role = Role.RadioButton) { chosen = location }
                                .testTag("folder-exclude-option-$index"),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { chosen?.let(onConfirm) },
                enabled = chosen != null,
                modifier = Modifier.testTag("folder-exclude-confirm"),
            ) { Text(stringResource(R.string.folders_exclude_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.folders_cancel)) } },
    )
}

@Composable
internal fun IncludeDialog(folder: FolderCardUi, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folders_include_title)) },
        text = { Text(stringResource(R.string.folders_include_body, folder.name)) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("folder-include-confirm")) {
                Text(stringResource(R.string.folders_include_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.folders_cancel)) } },
    )
}

/**
 * Sort key, direction and grid or list for the folder cards, and the sort, type filter and grid or list for the
 * folder's own files; every change applies at once and is stored per folder.
 */
@Composable
fun FolderViewOptionsDialog(options: FolderViewOptions, onChange: (FolderViewOptions) -> Unit, onDismiss: () -> Unit) {
    val transparent = androidx.compose.ui.graphics.Color.Transparent
    @Composable
    fun <T> RadioRow(value: T, current: T, label: Int, tag: String, onSelect: (T) -> Unit) {
        ListItem(
            headlineContent = { Text(stringResource(label)) },
            leadingContent = { RadioButton(selected = current == value, onClick = null) },
            colors = ListItemDefaults.colors(containerColor = transparent),
            modifier = Modifier
                .selectable(selected = current == value, role = Role.RadioButton) { onSelect(value) }
                .testTag(tag),
        )
    }
    @Composable
    fun SwitchRow(checked: Boolean, label: Int, supporting: Int, tag: String, onToggle: () -> Unit) {
        ListItem(
            headlineContent = { Text(stringResource(label)) },
            supportingContent = { Text(stringResource(supporting)) },
            trailingContent = { Switch(checked = checked, onCheckedChange = null) },
            colors = ListItemDefaults.colors(containerColor = transparent),
            modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = { onToggle() }).testTag(tag),
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folders_view_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.folders_view_sort_header),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Column(Modifier.selectableGroup()) {
                    FolderSortKey.entries.forEach { key ->
                        RadioRow(key, options.sort, key.labelRes(), "folder-sort-${key.name}") {
                            onChange(options.copy(sort = it).shuffledWhen(it == FolderSortKey.Random))
                        }
                    }
                }
                SwitchRow(
                    options.descending, R.string.folders_view_descending, R.string.folders_view_descending_supporting,
                    "folder-sort-descending",
                ) { onChange(options.copy(descending = !options.descending)) }
                SwitchRow(
                    options.view == FolderViewMode.List, R.string.folders_view_as_list, R.string.folders_view_as_list_supporting,
                    "folder-view-list",
                ) { onChange(options.copy(view = if (options.view == FolderViewMode.List) FolderViewMode.Grid else FolderViewMode.List)) }
                HorizontalDivider()
                Text(
                    stringResource(R.string.folders_view_files_sort_header),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
                Column(Modifier.selectableGroup()) {
                    FolderFileSort.entries.forEach { sort ->
                        RadioRow(sort, options.fileSort, sort.labelRes(), "folder-file-sort-${sort.name}") {
                            onChange(options.copy(fileSort = it).shuffledWhen(it == FolderFileSort.Random))
                        }
                    }
                }
                HorizontalDivider()
                if (options.fileSort.byDate && options.fileView == FolderViewMode.Grid && options.fileFilter != FolderFileFilter.Audio) {
                    Text(
                        stringResource(PhotosR.string.photos_menu_group),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    )
                    Column(Modifier.selectableGroup()) {
                        PhotosGrouping.entries.forEach { grouping ->
                            RadioRow(grouping, options.grouping, grouping.labelRes, "folder-file-group-${grouping.name}") {
                                onChange(options.copy(grouping = it))
                            }
                        }
                    }
                    HorizontalDivider()
                }
                Text(
                    stringResource(R.string.folders_view_files_filter_header),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
                Column(Modifier.selectableGroup()) {
                    FolderFileFilter.entries.forEach { filter ->
                        RadioRow(filter, options.fileFilter, filter.labelRes(), "folder-file-filter-${filter.name}") { onChange(options.copy(fileFilter = it)) }
                    }
                }
                SwitchRow(
                    options.fileView == FolderViewMode.List, R.string.folders_view_files_as_list, R.string.folders_view_files_as_list_supporting,
                    "folder-file-view-list",
                ) { onChange(options.copy(fileView = if (options.fileView == FolderViewMode.List) FolderViewMode.Grid else FolderViewMode.List)) }
                val whole = !LocalThumbnailTileSettings.current.cropToFill
                val changeWhole = LocalMediaTileWholeChange.current
                if (changeWhole != null && options.fileView == FolderViewMode.Grid) {
                    SwitchRow(
                        whole, DesignR.string.media_tile_whole, DesignR.string.media_tile_whole_supporting, MediaTileWholeMenuItemTag,
                    ) { changeWhole(!whole) }
                }
                // The app-wide choice; the list always shows the name, so it only matters for the grid.
                val showDetails = LocalThumbnailTileSettings.current.showDetails
                val changeDetails = LocalMediaTileDetailsChange.current
                if (changeDetails != null && options.fileView == FolderViewMode.Grid) {
                    SwitchRow(
                        showDetails, DesignR.string.media_tile_show_details, R.string.folders_view_details_supporting,
                        MediaTileDetailsMenuItemTag,
                    ) { changeDetails(!showDetails) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("folder-view-done")) { Text(stringResource(R.string.folders_view_done)) } },
    )
}

/** A new shuffle when a random order was just chosen, even again. */
private fun FolderViewOptions.shuffledWhen(random: Boolean) =
    if (random) copy(shuffleSeed = kotlin.random.Random.nextLong(1, Long.MAX_VALUE)) else this

private fun FolderFileSort.labelRes(): Int = when (this) {
    FolderFileSort.NewestFirst -> R.string.folders_file_sort_newest
    FolderFileSort.OldestFirst -> R.string.folders_file_sort_oldest
    FolderFileSort.NameAscending -> R.string.folders_file_sort_name_asc
    FolderFileSort.NameDescending -> R.string.folders_file_sort_name_desc
    FolderFileSort.ModifiedNewest -> R.string.folders_file_sort_modified_newest
    FolderFileSort.ModifiedOldest -> R.string.folders_file_sort_modified_oldest
    FolderFileSort.NameExactAscending -> R.string.folders_file_sort_name_exact_asc
    FolderFileSort.NameExactDescending -> R.string.folders_file_sort_name_exact_desc
    FolderFileSort.PathAscending -> R.string.folders_file_sort_folder_asc
    FolderFileSort.PathDescending -> R.string.folders_file_sort_folder_desc
    FolderFileSort.Random -> R.string.folders_file_sort_random
    FolderFileSort.SizeAscending -> R.string.folders_file_sort_size_asc
    FolderFileSort.SizeDescending -> R.string.folders_file_sort_size_desc
}

private fun FolderFileFilter.labelRes(): Int = when (this) {
    FolderFileFilter.All -> R.string.folders_file_filter_all
    FolderFileFilter.Images -> R.string.folders_file_filter_images
    FolderFileFilter.Videos -> R.string.folders_file_filter_videos
    FolderFileFilter.Audio -> R.string.folders_file_filter_audio
}

private fun FolderSortKey.labelRes(): Int = when (this) {
    FolderSortKey.Name -> R.string.folders_sort_name
    FolderSortKey.NameExact -> R.string.folders_sort_name_exact
    FolderSortKey.Changed -> R.string.folders_sort_changed
    FolderSortKey.Random -> R.string.folders_sort_random
    FolderSortKey.Items -> R.string.folders_sort_items
    FolderSortKey.Size -> R.string.folders_sort_size
    FolderSortKey.Date -> R.string.folders_sort_date
}

/** The bar shown over the folder list while cards are selected, with or without files ticked next to them. */
@Composable
internal fun FolderSelectionBar(
    selection: ExplorerSelection,
    selected: List<FolderCardUi>,
    capabilities: SelectionCapabilities,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onProperties: () -> Unit,
    onAddToAlbum: () -> Unit,
    onChooseCover: () -> Unit,
    onResetCover: () -> Unit,
    onShortcut: () -> Unit,
    onShowEvenIfHidden: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actions = buildList {
        if (capabilities.copy) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_copy), GalleryIcons.ContentCopy, onCopy, testTag = "folder-selection-copy"))
        }
        if (capabilities.move) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_move), GalleryIcons.DriveFileMove, onMove, testTag = "folder-selection-move"))
        }
        if (capabilities.delete) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_delete), GalleryIcons.Trash, onDelete, testTag = "folder-selection-delete"))
        }
        add(
            GallerySelectionAction(
                stringResource(if (capabilities.unpin) R.string.folders_menu_unpin else R.string.folders_menu_pin),
                GalleryIcons.Pin, { selection.onPinFolders(capabilities.pin) }, inline = false, testTag = "folder-selection-pin",
            ),
        )
        if (capabilities.include || capabilities.exclude) {
            add(
                GallerySelectionAction(
                    stringResource(if (capabilities.include) R.string.folders_menu_include else R.string.folders_menu_exclude),
                    GalleryIcons.Block, { selection.onExcludeFolders(capabilities.exclude) }, inline = false, testTag = "folder-selection-exclude",
                ),
            )
        }
        val hide = selection.onHideFolders
        if (hide != null && (capabilities.hide || capabilities.unhide)) {
            add(
                GallerySelectionAction(
                    stringResource(if (capabilities.unhide) R.string.folders_menu_unhide else R.string.folders_menu_hide),
                    GalleryIcons.VisibilityOff, { hide(capabilities.hide) }, inline = false, testTag = "folder-selection-hide",
                ),
            )
        }
        if (capabilities.showEvenIfHidden) {
            val shown = selected.single().showEvenIfHidden
            add(
                GallerySelectionAction(
                    stringResource(if (shown) R.string.folders_stop_showing_in_photos else R.string.folders_menu_show_even_if_hidden),
                    if (shown) GalleryIcons.VisibilityOff else GalleryIcons.Visibility, onShowEvenIfHidden,
                    inline = false, testTag = "folder-selection-show-even-if-hidden",
                ),
            )
        }
        if (capabilities.addToAlbum) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_add_to_album), GalleryIcons.Album, onAddToAlbum, inline = false, testTag = "folder-selection-album"))
        }
        if (capabilities.rename) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_rename), GalleryIcons.Rename, onRename, inline = false, testTag = "folder-selection-rename"))
        }
        if (capabilities.cover) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_cover), GalleryIcons.Photo, onChooseCover, inline = false, testTag = "folder-selection-cover"))
        }
        if (capabilities.resetCover) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_cover_reset), GalleryIcons.Undo, onResetCover, inline = false, testTag = "folder-selection-cover-reset"))
        }
        if (capabilities.shortcut) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_shortcut), GalleryIcons.OpenInNew, onShortcut, inline = false, testTag = "folder-selection-shortcut"))
        }
        if (capabilities.properties) {
            add(GallerySelectionAction(stringResource(R.string.folders_menu_properties), GalleryIcons.Info, onProperties, inline = false, testTag = "folder-selection-properties"))
        }
        add(
            GallerySelectionAction(
                stringResource(R.string.folders_select_all), GalleryIcons.SelectAll, selection.onSelectAll,
                inline = false, testTag = "folder-selection-all",
            ),
        )
    }
    GallerySelectionBar(
        count = selection.folders.size.toLong() + selection.fileCount,
        onClear = selection.onClear,
        actions = actions,
        modifier = modifier.padding(bottom = 16.dp),
        clearLabel = stringResource(R.string.folders_select_clear),
        clearTestTag = "folder-selection-clear",
    )
}

/** One folder as a row for the list view: small cover, name and summary, badges and the menu slot. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FolderRow(
    folder: FolderCardUi,
    loader: ThumbnailLoader?,
    selecting: Boolean,
    selected: Boolean,
    picking: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    menu: (@Composable () -> Unit)?,
    onInclude: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val selectedState = stringResource(R.string.folders_selected_state)
    val counts = cardCountText(folder)
    val dates = shortDateRangeText(folder.minSortMillis, folder.maxSortMillis)
    val supporting = buildString {
        append(counts)
        dates?.let { append(" · ").append(it) }
        folder.pathLabel?.let { append(" · ").append(it) }
    }
    FolderListRow(
        title = folder.name,
        supporting = supporting,
        selected = selected,
        selecting = selecting,
        modifier = Modifier
            .testTag("folder-card-${folder.key}")
            .combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
            .semantics { if (selecting) { this.selected = selected; if (selected) stateDescription = selectedState } },
        dimmed = folder.isExcluded,
        lead = if (folder.isPinned) ({ PinnedBadge() }) else null,
        below = {
            if ((folder.isHidden && !picking) || folder.isExcluded) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (folder.isHidden && !picking) HiddenBadge(Modifier)
                    if (folder.isExcluded) ExcludedBadge(onInclude = onInclude)
                }
            }
        },
        trailing = menu,
    ) { Cover(folder.cover, loader, Modifier.fillMaxSize()) }
}
