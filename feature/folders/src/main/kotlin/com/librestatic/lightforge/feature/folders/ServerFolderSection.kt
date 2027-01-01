package com.librestatic.lightforge.feature.folders

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import com.librestatic.lightforge.core.designsystem.rememberCoverPicture
import com.librestatic.lightforge.core.designsystem.FolderTile
import com.librestatic.lightforge.feature.photos.FolderGridScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader

/** A folder of the user's own server that was added as an album. */
data class ServerFolderUi(val id: String, val name: String, val serverName: String, val cover: MediaKey?)

/** The folders on servers, listed at the first level of the explorer. [covers] belong to them, not to the device. */
class ServerFolderSection(
    val folders: List<ServerFolderUi>,
    val covers: ThumbnailLoader?,
    val onOpen: (ServerFolderUi) -> Unit,
)

/** Nothing without folders. */
internal fun FolderGridScope.serverFolders(section: ServerFolderSection?) {
    if (section == null || section.folders.isEmpty()) return
    sectionHeader("servers-header", R.string.folders_on_servers)
    tiles(section.folders.size, key = { "server-folder:${section.folders[it].id}" }) { index ->
        val folder = section.folders[index]
        ServerFolderTile(folder, section.covers) { section.onOpen(folder) }
    }
}

/** The same tile as a folder of the device, with the mark of a server. */
@Composable
private fun ServerFolderTile(folder: ServerFolderUi, covers: ThumbnailLoader?, onClick: () -> Unit) {
    val where = stringResource(R.string.folders_on_server, folder.serverName)
    FolderTile(
        name = folder.name,
        previews = folder.cover?.let(::listOf),
        picture = { rememberCoverPicture(covers, it).bitmap },
        identity = folder.id,
        below = folder.serverName,
        supportingLines = 2,
        overlay = { Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) { FolderMark(GalleryIcons.Server, "folder-server-badge") } },
        modifier = Modifier
            .testTag("folder-server-${folder.name}")
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "${folder.name}, $where" },
    )
}
