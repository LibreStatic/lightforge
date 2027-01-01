package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.librestatic.lightforge.core.designsystem.FolderTile
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath

/** A folder of a server, in the same tile as the ones of the device. */
@Composable
internal fun RemoteFolderTile(
    name: String,
    link: Boolean,
    connectionId: String,
    path: RemotePath,
    pictures: RemotePictures,
    generation: Any?,
    /** Not while photos are being selected: opening a folder would lose them. */
    enabled: Boolean,
    onClick: () -> Unit,
    /** Where it is, when that is not plain to see. */
    below: String? = null,
    /** Its newest photos, or null while nothing is known about what the folder has. */
    previews: List<RemoteMediaRef>?,
    facts: RemoteFolderFacts? = null,
    /** The same number in every tile of a grid. */
    supportingLines: Int = 1,
    selected: Boolean = false,
    /** Whether folders are being selected. */
    selecting: Boolean = false,
    /** Null where a folder cannot be selected. */
    onSelect: (() -> Unit)? = null,
) {
    val label = stringResource(if (link) R.string.remote_albums_link else R.string.remote_view_folder, name)
    val about = facts?.text()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    FolderTile(
        name = name,
        previews = previews,
        picture = { rememberRemotePicture(it, pictures, generation).bitmap },
        identity = connectionId to path,
        link = link,
        dimmed = !enabled,
        below = below,
        facts = about,
        supportingLines = supportingLines,
        selected = selected,
        selecting = selecting,
        hovered = hovered && enabled && onSelect != null,
        onAffordanceToggle = onSelect,
        modifier =
            Modifier.testTag("remote-folder-$name")
                .hoverable(interaction)
                .combinedClickable(enabled = enabled, role = Role.Button, onLongClick = onSelect, onClick = if (selecting && onSelect != null) onSelect else onClick)
                .semantics {
                    contentDescription = listOfNotNull(label, below, about).joinToString(", ")
                    if (selecting) this.selected = selected
                },
    )
}

/** What is known of a folder without asking the server: how many photos, videos and sounds, and the date of the newest. */
data class RemoteFolderFacts(val count: Int, val folders: Int, val newestMillis: Long)

internal fun RemoteFolder.facts() =
    RemoteFolderFacts(media.size + sounds.size, folders.size, maxOf(newestMillis(media), newestMillis(sounds)))

/** They can be in any order, and there can be a hundred thousand. */
private fun newestMillis(media: List<RemoteMediaRef>): Long =
    if (media is RemoteMediaRows) media.picked.maxOfOrNull { media.table.rows.modified(it) } ?: 0 else media.maxOfOrNull { it.modifiedMillis } ?: 0

@Composable
internal fun RemoteFolderFacts.text(): String {
    // A folder of folders has no photos of its own, and "0" would say that there is nothing.
    val many =
        if (count == 0 && folders > 0) pluralStringResource(R.plurals.remote_view_folders, folders, folders)
        else pluralStringResource(R.plurals.remote_albums_items, count, count)
    return listOfNotNull(many, if (newestMillis > 0) mediaTileDate(newestMillis) else null).joinToString(" · ")
}

/** Known at once from what is saved, and again after the previews, which read the folder. */
@Composable
internal fun rememberFolderFacts(link: Boolean, connectionId: String, path: RemotePath, pictures: RemotePictures, again: Any?): RemoteFolderFacts? =
    key(connectionId, path) {
        val facts by produceState<RemoteFolderFacts?>(null, connectionId, path, again) {
            if (!link) value = pictures.facts(connectionId, path) ?: value
        }
        facts
    }

/** The newest photos of a folder of the album of [root]; null until something is known about what it has. */
@Composable
internal fun rememberFolderPreviews(
    link: Boolean,
    connectionId: String,
    root: RemotePath,
    path: RemotePath,
    pictures: RemotePictures,
    generation: Any?,
): List<RemoteMediaRef>? =
    key(connectionId, path) {
        val paused by pictures.paused.collectAsState()
        val refs by produceState<List<RemoteMediaRef>?>(if (link) emptyList() else null, connectionId, path, generation, paused) {
            if (link) return@produceState
            if (value.isNullOrEmpty()) pictures.previews(connectionId, root, path, mayRead = false, link).ifEmpty { null }?.let { value = it }
            value = pictures.previews(connectionId, root, path, mayRead = true, link).ifEmpty { value.orEmpty() }
        }
        refs
    }
