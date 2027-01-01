package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.flow.first

/** On wide screens: every folder of the album beside the photos. Opening one leaves the others where they are. */
@Composable
internal fun RemoteFolderPane(
    tree: RemoteTreeState,
    /** The name of the album, which is what its folder is called here. */
    rootName: String,
    compact: Boolean,
    listState: LazyListState,
    actions: RemoteFolderActions,
    modifier: Modifier = Modifier,
) {
    val rows = tree.rows
    val selected = rows.indexOfFirst { it.path == tree.selected }
    // Only when the open folder is out of sight: a tap on a line that is there moves nothing.
    LaunchedEffect(tree.selected, selected >= 0) {
        if (selected < 0) return@LaunchedEffect
        val at = selected + if (actions.onTogether == null) 0 else 1
        val layout = snapshotFlow { listState.layoutInfo }.first { it.totalItemsCount > at }
        val seen =
            layout.visibleItemsInfo.any {
                it.index == at && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset
            }
        if (!seen) listState.scrollToItem((at - 2).coerceAtLeast(0))
    }
    Surface(
        modifier.width(if (compact) 200.dp else 280.dp).testTag("remote-folder-pane"),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(horizontal = if (compact) 4.dp else 8.dp, vertical = 8.dp),
        ) {
            actions.onTogether?.let { together -> item(key = "together") { TogetherRow(compact, together) } }
            items(rows, key = { it.path.toString() }) { row ->
                val name = if (row.path == tree.root) rootName else row.path.name.ifEmpty { "/" }
                val inside =
                    when {
                        row.depth == 0 -> null
                        row.path.parent == tree.root -> rootName
                        else -> row.path.parent?.name
                    }
                TreeRow(row, name, inside, row.path == tree.selected, compact, actions)
            }
        }
    }
}

/** Above the folders of this album: all the albums of the server as one. */
@Composable
private fun TogetherRow(compact: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = GalleryShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp).testTag("remote-tree-together").semantics { role = Role.Button },
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!compact) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(GalleryIcons.Collections, null, Modifier.size(20.dp)) }
            else Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.remote_together_open), Modifier.weight(1f).padding(vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TreeRow(
    row: RemoteTreeRow,
    name: String,
    /** The folder that holds it: who does not see the indentation needs to hear it. */
    inside: String?,
    selected: Boolean,
    compact: Boolean,
    actions: RemoteFolderActions,
) {
    val colors = MaterialTheme.colorScheme
    val place = if (inside == null) name else stringResource(R.string.remote_tree_inside, name, inside)
    val label = if (row.link) stringResource(R.string.remote_albums_link, place) else place
    Surface(
        selected = selected,
        onClick = { if (row.link) actions.onOpenLink(row.path) else actions.onGoToFolder(row.path) },
        shape = GalleryShapes.Pill,
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        modifier =
            Modifier.fillMaxWidth()
                .padding(start = (minOf(row.depth, 6) * if (compact) 8 else 16).dp)
                .testTag("remote-tree-${row.path}")
                .semantics { role = Role.Button },
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(end = if (compact || row.link) 12.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                when {
                    row.link -> Icon(GalleryIcons.Link, null, Modifier.size(20.dp))
                    row.loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    row.canExpand -> ExpandButton(row, name, actions)
                }
            }
            if (!compact && !row.link) {
                Icon(GalleryIcons.Folder, null, Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
            }
            val about = if (compact) null else row.facts?.text()
            Column(Modifier.weight(1f).padding(vertical = 6.dp).semantics(mergeDescendants = true) { contentDescription = listOfNotNull(label, about).joinToString(", ") }) {
                Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (about != null) {
                    Text(
                        about,
                        color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!compact && !row.link) RowMenu(row.path, name, actions)
        }
    }
}

/** The same that can be done after selecting the folder in the grid. */
@Composable
private fun RowMenu(path: RemotePath, name: String, actions: RemoteFolderActions) {
    val entries = actions.folderEntries ?: return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("remote-tree-menu-$path")) {
            Icon(GalleryIcons.More, stringResource(R.string.remote_folder_actions, name), Modifier.size(20.dp))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entries(listOf(path)).forEach { entry ->
                GalleryMenuItem(
                    text = stringResource(entry.text),
                    icon = entry.icon,
                    destructive = entry.destructive,
                    onClick = {
                        open = false
                        entry.onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun ExpandButton(row: RemoteTreeRow, name: String, actions: RemoteFolderActions) {
    IconButton(onClick = { actions.onToggleFolder(row.path) }, modifier = Modifier.testTag("remote-expand-${row.path}")) {
        when {
            row.failed -> Icon(GalleryIcons.Refresh, stringResource(R.string.remote_tree_failed, name), Modifier.size(20.dp))
            row.expanded -> Icon(GalleryIcons.ExpandMore, stringResource(R.string.remote_tree_collapse, name))
            else -> Icon(GalleryIcons.ChevronForward, stringResource(R.string.remote_tree_expand, name))
        }
    }
}

/** How much room the list of folders takes. Always in the bar at the top, so that a hidden list is one tap away. */
@Composable
internal fun FolderListMenu(
    /** Null while the folders are not known. */
    list: RemoteFolderList?,
    onList: (RemoteFolderList) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("remote-list-menu"), enabled = list != null) {
            Icon(GalleryIcons.SidePanel, stringResource(R.string.remote_tree_list))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            RemoteFolderList.entries.forEach {
                GalleryMenuItem(
                    text =
                        stringResource(
                            when (it) {
                                RemoteFolderList.Full -> R.string.remote_tree_full
                                RemoteFolderList.Compact -> R.string.remote_tree_compact
                                RemoteFolderList.Hidden -> R.string.remote_tree_hidden
                            }
                        ),
                    checked = it == list,
                    radio = true,
                    testTag = "remote-list-${it.name}",
                    onClick = {
                        open = false
                        onList(it)
                    },
                )
            }
        }
    }
}
