package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.data.AlbumFolderRules
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader
import kotlinx.coroutines.flow.flowOf

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake folders and albums into the
// real CollectionsContent, AlbumFolderContent, AllAlbumsContent and folder dialog cards. State is local, so tapping,
// long pressing, opening a folder and the overflow menu work when driven. Dialogs are drawn as cards over a scrim
// (not in a Dialog window, which the driver cannot capture). Render the wide one with --qualifiers w1280dp-h800dp.

private val doneStates = LoadStates(LoadState.NotLoading(true), LoadState.NotLoading(true), LoadState.NotLoading(true))

private enum class PreviewDialog { Picker, NewFolderError, Delete }

private fun album(id: Long, name: String, count: Long = 20, physical: Boolean = false) = AlbumSummary(
    key = if (physical) AlbumKey.Physical("external_primary", id) else AlbumKey.Virtual(id),
    name = name,
    itemCount = count,
    latestSortMillis = 1_762_000_000_000L - id * 86_400_000L,
    cover = MediaKey("external_primary", 100 + id),
    availability = AlbumAvailability.Available,
)

private val tree = listOf(
    AlbumFolderRules.Node(1, null, "Trips"),
    AlbumFolderRules.Node(2, 1, "2026"),
    AlbumFolderRules.Node(3, 2, "Alps"),
    AlbumFolderRules.Node(4, null, "Family"),
    AlbumFolderRules.Node(5, null, "Work"),
    AlbumFolderRules.Node(6, null, "Archive 2020"),
    // "Backup" with "Old" below it is the folder the picker preview moves; the chain under Alps reaches depth 8.
    AlbumFolderRules.Node(7, null, "Backup"),
    AlbumFolderRules.Node(14, 7, "Old"),
    AlbumFolderRules.Node(9, 3, "Day 1"),
    AlbumFolderRules.Node(10, 9, "Morning"),
    AlbumFolderRules.Node(11, 10, "Hut"),
    AlbumFolderRules.Node(12, 11, "Attic"),
    AlbumFolderRules.Node(13, 12, "Box"),
)

private val albumsInFolder: Map<Long, List<AlbumSummary>> = mapOf(
    1L to listOf(album(11, "Road trip"), album(12, "Beach week")),
    2L to listOf(album(13, "Summer 2026"), album(14, "Italy with a long album name")),
    3L to listOf(album(15, "Hiking"), album(16, "Glacier day"), album(17, "Chalet", physical = true)),
    4L to listOf(album(18, "Family"), album(19, "Kids")),
    5L to listOf(album(20, "Work")),
    6L to emptyList(),
)

private fun previewFolder(node: AlbumFolderRules.Node): AlbumFolder {
    val subtree = AlbumFolderRules.subtree(node.id, tree)
    return AlbumFolder(
        id = node.id,
        parentId = node.parentId,
        name = node.name,
        albumCount = subtree.sumOf { albumsInFolder[it].orEmpty().size },
        childFolderCount = tree.count { it.parentId == node.id },
        covers = AlbumFolderRules.mosaicCovers(node.id, tree, albumsInFolder.mapValues { (_, list) -> list.mapNotNull { it.cover } }),
    )
}

private fun foldersUnder(parent: Long?) = tree.filter { it.parentId == parent }.map(::previewFolder)

private val ungroupedVirtual = listOf(album(30, "Recipes"), album(31, "Garden"), album(32, "Concerts"))
private val ungroupedPhysical = listOf(album(40, "Camera", 2480, true), album(41, "Screenshots", 310, true), album(42, "Downloads", 58, true))

@Composable
private fun FoldersFixture(
    initialOpen: Long? = null,
    initialSelection: AlbumFolderSelection = AlbumFolderSelection.None,
    initialDialog: PreviewDialog? = null,
    wide: Boolean = false,
    allAlbums: Boolean = false,
) {
    var open by remember { mutableStateOf(initialOpen) }
    var selection by remember { mutableStateOf(initialSelection) }
    var dialog by remember { mutableStateOf(initialDialog) }
    val loader = remember { fakeThumbnailLoader() }
    val virtual = remember { flowOf(PagingData.from(ungroupedVirtual, sourceLoadStates = doneStates)) }.collectAsLazyPagingItems()
    val physical = remember { flowOf(PagingData.from(ungroupedPhysical, sourceLoadStates = doneStates)) }.collectAsLazyPagingItems()
    val actions = AlbumFolderActions(
        selection = selection,
        onOpenFolder = { open = it.id },
        onToggleFolder = { selection = selection.toggleFolder(it.id) },
        onToggleAlbum = { selection = selection.toggleAlbum(it.key) },
    )
    val pageContent: (@Composable () -> Unit)? = open?.let { id ->
        {
            val path = AlbumFolderRules.path(id, tree)
            AlbumFolderContent(
                title = path.last().name,
                breadcrumb = folderBreadcrumb(path),
                folders = foldersUnder(id),
                albums = albumsInFolder[id].orEmpty(),
                selection = selection,
                thumbnailLoader = loader,
                onBack = { open = path.dropLast(1).lastOrNull()?.id },
                onFolderClick = actions.onOpenFolder,
                onAlbumClick = {},
                onToggleFolder = actions.onToggleFolder,
                onToggleAlbum = actions.onToggleAlbum,
                onNewFolder = {},
                onRename = {},
                onMove = { dialog = PreviewDialog.Picker },
                onDelete = { dialog = PreviewDialog.Delete },
                onClearSelection = { selection = AlbumFolderSelection.None },
                onMoveSelection = { dialog = PreviewDialog.Picker },
                appliesTopInset = false,
            )
        }
    }
    val section = AlbumFolderSection(
        folders = foldersUnder(null),
        virtualAlbums = virtual,
        physicalAlbums = physical,
        actions = actions,
        onNewFolder = { dialog = PreviewDialog.NewFolderError },
        onClearSelection = { selection = AlbumFolderSelection.None },
        onMoveSelection = { dialog = PreviewDialog.Picker },
        page = pageContent,
    )
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                val list: @Composable () -> Unit = {
                    if (allAlbums) AllAlbumsContent(virtual, loader, onAlbumClick = {}, onBack = {}, albumFolders = section)
                    else CollectionsContent(
                        physicalAlbums = physical, virtualAlbums = virtual, trashCount = 14, archiveCount = 230,
                        momentSummaries = emptyList(), onMomentClick = {}, onAlbumClick = {}, onCreateAlbum = {},
                        onTrashClick = {}, onArchiveClick = {}, onLocalAnalysisClick = {}, peopleEnabled = false, peopleCount = 0,
                        onPeopleClick = {}, petCollectionsEnabled = false, dogCount = 0, catCount = 0, onPetCollectionClick = {},
                        thumbnailLoader = loader, onSeeAllAlbums = {}, onSeeAllFolders = {}, albumFolders = section,
                    )
                }
                if (wide) CollectionsListDetailLayout(
                    listWidth = 384.dp,
                    list = list,
                    detail = { AlbumDetailFixture() },
                ) else list()
                dialog?.let { shown ->
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)), contentAlignment = Alignment.Center) {
                        Box(Modifier.padding(24.dp).widthIn(max = 360.dp)) {
                            when (shown) {
                                PreviewDialog.Picker -> AlbumFolderPickerCard(
                                    entries = flattenFolderPicker(tree, movingFolders = setOf(7)),
                                    error = null, working = false, onPick = { dialog = null }, onNewFolder = {}, onDismiss = { dialog = null },
                                )
                                PreviewDialog.NewFolderError -> AlbumFolderNameCard(
                                    title = "New folder", confirmLabel = "Create", initialName = "Trips",
                                    error = AlbumFolderError.Duplicate, working = false, onConfirm = {}, onDismiss = { dialog = null },
                                    parentLabel = "In: Top level", requestFocus = false,
                                )
                                PreviewDialog.Delete -> AlbumFolderDeleteCard("Trips", working = false, onConfirm = { dialog = null }, onDismiss = { dialog = null })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Collections home: folder tiles first (mosaic covers, "N albums"), then ungrouped albums and device folders. */
@Composable
fun AlbumFoldersHomePreview() = FoldersFixture()

/** A nested folder page (Trips / 2026 / Alps's parent path in the subtitle) with subfolders then albums. */
@Composable
fun AlbumFolderPagePreview() = FoldersFixture(initialOpen = 2)

/** A folder with no albums or subfolders: the empty state with its hint. */
@Composable
fun AlbumFolderEmptyPreview() = FoldersFixture(initialOpen = 6)

/** Selection mode on Collections: a folder and an album picked, selection bar with Move to folder. */
@Composable
fun AlbumFoldersSelectionPreview() = FoldersFixture(
    initialSelection = AlbumFolderSelection(albums = setOf(AlbumKey.Virtual(30)), folders = setOf(4)),
)

/** The Move to folder picker moving "Backup" (two levels): it and "Old" are disabled, as are targets too deep for it. */
@Composable
fun AlbumFolderPickerPreview() = FoldersFixture(
    initialSelection = AlbumFolderSelection(folders = setOf(7)), initialDialog = PreviewDialog.Picker,
)

/** The new-folder name dialog with the "already exists" inline error. */
@Composable
fun AlbumFolderNewFolderErrorPreview() = FoldersFixture(initialDialog = PreviewDialog.NewFolderError)

/** The delete confirmation of an open folder. */
@Composable
fun AlbumFolderDeletePreview() = FoldersFixture(initialOpen = 1, initialDialog = PreviewDialog.Delete)

/** All albums with folders first. */
@Composable
fun AlbumFoldersAllAlbumsPreview() = FoldersFixture(allAlbums = true)

/** Wide list-detail (render at w1280dp-h800dp): a folder open inside the list pane, an album in the detail pane. */
@Composable
fun AlbumFoldersListDetailPreview() = FoldersFixture(initialOpen = 1, wide = true)
