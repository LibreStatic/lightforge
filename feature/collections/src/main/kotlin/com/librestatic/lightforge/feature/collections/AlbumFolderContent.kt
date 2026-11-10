package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LocalGalleryTopBarWindowInsets
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader

/**
 * One album folder as a page: its subfolders first, then its albums, under a bar with the folder's name,
 * the path of its parents as subtitle, a back arrow and an overflow menu (new folder, rename, move,
 * delete). While albums or folders are being picked the bar becomes the selection bar with "Move to folder".
 *
 * [appliesTopInset] is true when the shell has not applied the status bar inset above this page.
 */
@Composable
fun AlbumFolderContent(
    title: String,
    breadcrumb: String?,
    folders: List<AlbumFolder>,
    albums: List<AlbumSummary>,
    selection: AlbumFolderSelection,
    thumbnailLoader: ThumbnailLoader?,
    onBack: () -> Unit,
    onFolderClick: (AlbumFolder) -> Unit,
    onAlbumClick: (AlbumSummary) -> Unit,
    onToggleFolder: (AlbumFolder) -> Unit,
    onToggleAlbum: (AlbumSummary) -> Unit,
    onNewFolder: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onClearSelection: () -> Unit,
    onMoveSelection: () -> Unit,
    modifier: Modifier = Modifier,
    appliesTopInset: Boolean = false,
) {
    CompositionLocalProvider(
        LocalGalleryTopBarWindowInsets provides if (appliesTopInset) null else WindowInsets(0, 0, 0, 0),
    ) {
        Column(modifier.fillMaxSize()) {
            if (selection.active) {
                AlbumFolderSelectionBar(selection.count, onClearSelection, onMoveSelection)
            } else {
                GalleryTopAppBar(
                    title = title,
                    subtitle = breadcrumb,
                    onBack = onBack,
                    navigationContentDescription = stringResource(R.string.album_folder_back),
                    actions = { AlbumFolderOverflow(onNewFolder, onRename, onMove, onDelete) },
                )
            }
            if (folders.isEmpty() && albums.isEmpty()) {
                GalleryEmptyState(
                    title = stringResource(R.string.album_folder_empty_title),
                    body = stringResource(R.string.album_folder_empty_hint),
                    icon = GalleryIcons.Folder,
                    modifier = Modifier.weight(1f).fillMaxSize().padding(bottom = galleryBottomContentPadding(GallerySpacing.Lg)),
                )
            } else BoxWithConstraints(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val gap = 8.dp
                val entries = foldersFirst(folders, albums)
                val actions = remember(selection, onFolderClick, onToggleFolder, onToggleAlbum) {
                    AlbumFolderActions(selection, onFolderClick, onToggleFolder, onToggleAlbum)
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(collectionGridColumns(maxWidth - GallerySpacing.Lg * 2)),
                    modifier = Modifier.fillMaxSize().widthIn(max = 1_200.dp),
                    contentPadding = PaddingValues(
                        start = GallerySpacing.Lg, end = GallerySpacing.Lg, top = gap,
                        bottom = galleryBottomContentPadding(GallerySpacing.Lg),
                    ),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items(entries, key = { entry ->
                        when (entry) {
                            is AlbumFolderEntryUi.Folder -> "folder:${entry.folder.id}"
                            is AlbumFolderEntryUi.Album -> "album:${entry.summary.key}"
                        }
                    }) { entry ->
                        when (entry) {
                            is AlbumFolderEntryUi.Folder -> CollectionTile(entry.folder.asCollectionCard(actions), thumbnailLoader)
                            is AlbumFolderEntryUi.Album -> CollectionTile(entry.summary.asCollectionCard(onAlbumClick, actions), thumbnailLoader)
                        }
                    }
                }
            }
        }
    }
}

/** Selection bar of Collections and folder pages: close, "N selected" and the Move to folder action. */
@Composable
fun AlbumFolderSelectionBar(count: Int, onClear: () -> Unit, onMove: () -> Unit, modifier: Modifier = Modifier) {
    GalleryTopAppBar(
        title = pluralStringResource(R.plurals.album_folder_selected_count, count, count),
        modifier = modifier,
        navigation = {
            IconButton(onClick = onClear) {
                Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.album_folder_clear_selection))
            }
        },
        actions = {
            IconButton(onClick = onMove) {
                Icon(GalleryIcons.DriveFileMove, contentDescription = stringResource(R.string.album_folder_move))
            }
        },
    )
}

/** Overflow menu of an open folder. */
@Composable
private fun AlbumFolderOverflow(onNewFolder: () -> Unit, onRename: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }) {
        Icon(GalleryIcons.More, contentDescription = stringResource(R.string.album_folder_more))
    }
    GalleryDropdownMenu(expanded, { expanded = false }) {
        GalleryMenuItem(stringResource(R.string.album_folder_new), { expanded = false; onNewFolder() }, icon = GalleryIcons.CreateNewFolder)
        GalleryMenuItem(stringResource(R.string.album_folder_rename), { expanded = false; onRename() }, icon = GalleryIcons.Rename)
        GalleryMenuItem(stringResource(R.string.album_folder_move), { expanded = false; onMove() }, icon = GalleryIcons.DriveFileMove)
        GalleryMenuItem(stringResource(R.string.album_folder_delete), { expanded = false; onDelete() }, icon = GalleryIcons.Trash, destructive = true)
    }
}

/** Overflow of the Collections Albums section header: where "New folder" lives. */
@Composable
internal fun AlbumSectionOverflow(onNewFolder: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }) {
        Icon(GalleryIcons.More, contentDescription = stringResource(R.string.album_folder_section_options))
    }
    GalleryDropdownMenu(expanded, { expanded = false }) {
        GalleryMenuItem(stringResource(R.string.album_folder_new), { expanded = false; onNewFolder() }, icon = GalleryIcons.CreateNewFolder)
    }
}

@Composable
internal fun AlbumFolder.asCollectionCard(actions: AlbumFolderActions): CollectionCardSpec {
    val summary = when (val s = albumFolderSummary(albumCount, childFolderCount)) {
        FolderSummary.Empty -> stringResource(R.string.album_folder_summary_empty)
        is FolderSummary.Albums -> pluralStringResource(R.plurals.album_folder_album_count, s.count, s.count)
        is FolderSummary.Folders -> pluralStringResource(R.plurals.album_folder_subfolder_count, s.count, s.count)
    }
    return CollectionCardSpec(
        key = "folder:$id",
        title = name,
        body = summary,
        icon = GalleryIcons.Folder,
        mosaic = covers,
        folder = true,
        description = stringResource(R.string.album_folder_tile_description, name, summary),
        onClick = { if (actions.selection.active) actions.onToggleFolder(this) else actions.onOpenFolder(this) },
        onLongClick = { actions.onToggleFolder(this) },
        selected = actions.selection.takeIf { it.active }?.let { id in it.folders },
    )
}
