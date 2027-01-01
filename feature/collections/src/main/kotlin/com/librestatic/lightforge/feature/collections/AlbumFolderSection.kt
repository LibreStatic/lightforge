package com.librestatic.lightforge.feature.collections

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumSummary

/**
 * Everything the Collections home and "All albums" need to show album folders: folder tiles, the album
 * lists without grouped albums, selection state with its callbacks, and, while a folder is open, the folder
 * [page] that replaces the list. Presentational: the app builds it from the folder repository.
 */
@Stable
class AlbumFolderSection(
    /** Top-level folders, sorted by name. */
    val folders: List<AlbumFolder>,
    /** Albums that sit in no folder. */
    val virtualAlbums: LazyPagingItems<AlbumSummary>,
    val physicalAlbums: LazyPagingItems<AlbumSummary>,
    val actions: AlbumFolderActions,
    val onNewFolder: () -> Unit,
    val onClearSelection: () -> Unit,
    val onMoveSelection: () -> Unit,
    /** The open folder's page; null shows the list. */
    val page: (@Composable () -> Unit)? = null,
    /** Dialogs (picker, name, delete) drawn over the list. */
    val dialogs: @Composable () -> Unit = {},
    /** Set while the library loads: the home shows the counts and memories it had last, like the lists above. */
    val saved: SavedCollections? = null,
)

/** Selection state and tap handling shared by every grid that shows folder and album tiles. */
@Stable
class AlbumFolderActions(
    val selection: AlbumFolderSelection,
    val onOpenFolder: (AlbumFolder) -> Unit,
    /** Long press, and a tap while selecting. */
    val onToggleFolder: (AlbumFolder) -> Unit,
    val onToggleAlbum: (AlbumSummary) -> Unit,
)
