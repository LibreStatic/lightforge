package com.librestatic.lightforge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.filter
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.collections.AlbumFolderActions
import com.librestatic.lightforge.feature.collections.AlbumFolderContent
import com.librestatic.lightforge.feature.collections.AlbumFolderDeleteDialog
import com.librestatic.lightforge.feature.collections.AlbumFolderNameDialog
import com.librestatic.lightforge.feature.collections.AlbumFolderPickerDialog
import com.librestatic.lightforge.feature.collections.AlbumFolderSection
import com.librestatic.lightforge.feature.collections.R
import com.librestatic.lightforge.feature.collections.flattenFolderPicker
import com.librestatic.lightforge.feature.collections.folderBreadcrumb
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull

/** Window width from which Collections shows its list beside the opened album (see CollectionsListDetailThresholds). */
private const val ListDetailMinWidthDp = 1100

/**
 * Album folders for the Collections home and All albums: folder tiles, the album lists without grouped albums,
 * selection, the open folder page and its dialogs, all driven by the activity-owned [AlbumFolderViewModel].
 * The wiring lives here, not in ProductionGalleryApp, whose method is at the JVM size limit.
 *
 * [appliesTopInset] is true on surfaces whose shell does not apply the status bar inset above the page (All albums).
 */
@Composable
internal fun rememberAlbumFolderSection(
    onAlbumClick: (AlbumSummary) -> Unit,
    thumbnails: ThumbnailLoader?,
    appliesTopInset: Boolean = false,
): AlbumFolderSection {
    val gallery = viewModel<GalleryViewModel>()
    val folders = viewModel<AlbumFolderViewModel>(
        factory = viewModelFactory { initializer { AlbumFolderViewModel(gallery.albumFolderRepository) } },
    )
    val selection by folders.selection.collectAsState()
    val top by folders.topFolders.collectAsState()
    val openId by folders.openFolderId.collectAsState()
    val page by folders.page.collectAsState()
    val selectedAlbum by gallery.selectedAlbum.collectAsState()
    // The grouped keys arrive before any list, so grouped albums never show up and vanish.
    val virtual = remember(gallery, folders) {
        combine(gallery.virtualAlbums, folders.grouped.filterNotNull()) { data, grouped -> data.filter { it.key !in grouped } }
    }.collectAsLazyPagingItems()
    val physical = remember(gallery, folders) {
        combine(gallery.physicalAlbums, folders.grouped.filterNotNull()) { data, grouped -> data.filter { it.key !in grouped } }
    }.collectAsLazyPagingItems()
    // Leaving the surface (another tab, an opened album) ends selection mode; a rotation keeps it.
    val activity = LocalContext.current.findActivity()
    DisposableEffect(folders) { onDispose { if (activity?.isChangingConfigurations != true) folders.clearSelection() } }
    // With an album open in the detail pane, the first Back closes the album (the shell handles it) before the folder.
    val paneAlbumOpen = selectedAlbum != null && LocalConfiguration.current.screenWidthDp >= ListDetailMinWidthDp
    BackHandler(enabled = selection.active || (openId != null && !paneAlbumOpen)) {
        if (selection.active) folders.clearSelection() else folders.up()
    }
    val actions = remember(selection, onAlbumClick, folders) {
        AlbumFolderActions(
            selection = selection,
            onOpenFolder = { folders.openFolder(it.id) },
            onToggleFolder = { folders.toggleFolder(it.id) },
            onToggleAlbum = { folders.toggleAlbum(it.key) },
        )
    }
    val dialogs: @Composable () -> Unit = { AlbumFolderDialogs(folders) }
    return AlbumFolderSection(
        folders = top,
        virtualAlbums = virtual,
        physicalAlbums = physical,
        actions = actions,
        onNewFolder = { folders.beginNewFolder(null) },
        onClearSelection = folders::clearSelection,
        onMoveSelection = folders::beginMoveSelection,
        page = if (openId == null) null else ({
            val current = page
            if (current == null || current.path.isEmpty()) {
                // Loading, or the folder is gone: leave it once the read says so.
                LaunchedEffect(current) { if (current != null) folders.openFolder(null) }
                Box(Modifier.fillMaxSize())
            } else {
                val folder = current.path.last()
                AlbumFolderContent(
                    title = folder.name,
                    breadcrumb = folderBreadcrumb(current.path),
                    folders = current.folders,
                    albums = current.albums,
                    selection = selection,
                    thumbnailLoader = thumbnails,
                    onBack = folders::up,
                    onFolderClick = actions.onOpenFolder,
                    onAlbumClick = onAlbumClick,
                    onToggleFolder = actions.onToggleFolder,
                    onToggleAlbum = actions.onToggleAlbum,
                    onNewFolder = { folders.beginNewFolder(folder.id) },
                    onRename = { folders.beginRename(folder.id, folder.name) },
                    onMove = { folders.beginMoveFolder(folder.id) },
                    onDelete = { folders.beginDelete(folder.id, folder.name, current.path.dropLast(1).lastOrNull()?.id) },
                    onClearSelection = folders::clearSelection,
                    onMoveSelection = folders::beginMoveSelection,
                    appliesTopInset = appliesTopInset,
                )
                AlbumFolderDialogs(folders)
            }
        }),
        dialogs = dialogs,
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** The dialog that is open, if any. */
@Composable
private fun AlbumFolderDialogs(folders: AlbumFolderViewModel) {
    val dialog by folders.dialog.collectAsState()
    val nodes by folders.folderNodes.collectAsState()
    when (val current = dialog) {
        null -> Unit
        is AlbumFolderDialog.Move -> AlbumFolderPickerDialog(
            entries = remember(nodes, current.request) { flattenFolderPicker(nodes, current.request.folders) },
            error = current.error,
            working = current.working,
            onPick = folders::pickTarget,
            onNewFolder = folders::beginNewFolderForMove,
            onDismiss = folders::dismissDialog,
        )
        is AlbumFolderDialog.NewFolder -> AlbumFolderNameDialog(
            title = stringResource(R.string.album_folder_new),
            confirmLabel = stringResource(R.string.album_folder_create),
            initialName = "",
            error = current.error,
            working = current.working,
            onConfirm = folders::confirmNewFolder,
            onDismiss = folders::dismissDialog,
            parentLabel = stringResource(R.string.album_folder_new_in, current.parentName ?: stringResource(R.string.album_folder_top_level)),
        )
        is AlbumFolderDialog.Rename -> AlbumFolderNameDialog(
            title = stringResource(R.string.album_folder_rename_title),
            confirmLabel = stringResource(R.string.album_folder_save),
            initialName = current.name,
            error = current.error,
            working = current.working,
            onConfirm = folders::confirmRename,
            onDismiss = folders::dismissDialog,
        )
        is AlbumFolderDialog.Delete -> AlbumFolderDeleteDialog(
            name = current.name,
            working = current.working,
            onConfirm = folders::confirmDelete,
            onDismiss = folders::dismissDialog,
        )
    }
}
