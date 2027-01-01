package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.data.AlbumFolderRules
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumFolderRef
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.NaturalOrder

// Pure decisions behind the album folder screens, kept free of Compose so they run on the JVM.

/** Albums and folders picked on the Collections list or a folder page. Albums are virtual or device-folder albums. */
data class AlbumFolderSelection(
    val albums: Set<AlbumKey> = emptySet(),
    val folders: Set<Long> = emptySet(),
) {
    val count: Int get() = albums.size + folders.size
    val active: Boolean get() = count > 0

    fun toggleAlbum(key: AlbumKey): AlbumFolderSelection =
        copy(albums = if (key in albums) albums - key else albums + key)

    fun toggleFolder(id: Long): AlbumFolderSelection =
        copy(folders = if (id in folders) folders - id else folders + id)

    /** Drops picks that no longer exist, e.g. after a folder was deleted elsewhere. */
    fun retain(existingFolders: Set<Long>): AlbumFolderSelection = copy(folders = folders.intersect(existingFolders))

    companion object {
        val None = AlbumFolderSelection()
    }
}

/** Albums that sit in a folder disappear from the top-level lists. */
fun List<AlbumSummary>.withoutGrouped(grouped: Set<AlbumKey>): List<AlbumSummary> =
    if (grouped.isEmpty()) this else filter { it.key !in grouped }

/** Folders by name (case-insensitive, stable) followed by the albums in their given order. */
fun foldersFirst(folders: List<AlbumFolder>, albums: List<AlbumSummary>): List<AlbumFolderEntryUi> =
    folders.sortedWith(compareBy<AlbumFolder, String>(NaturalOrder) { it.name }.thenBy { it.id }).map { AlbumFolderEntryUi.Folder(it) } +
        albums.map { AlbumFolderEntryUi.Album(it) }

sealed interface AlbumFolderEntryUi {
    data class Folder(val folder: AlbumFolder) : AlbumFolderEntryUi
    data class Album(val summary: AlbumSummary) : AlbumFolderEntryUi
}

/** How many folder and album tiles a one-row preview shows: folders take the first slots. */
data class PreviewSlots(val folders: Int, val albums: Int) {
    val total: Int get() = folders + albums
}

fun previewSlots(folderCount: Int, albumCount: Int, limit: Int): PreviewSlots {
    require(limit > 0)
    val folders = folderCount.coerceIn(0, limit)
    return PreviewSlots(folders, albumCount.coerceIn(0, limit - folders))
}

/** What a folder tile says under its name. */
sealed interface FolderSummary {
    data object Empty : FolderSummary
    data class Albums(val count: Int) : FolderSummary
    data class Folders(val count: Int) : FolderSummary
}

fun albumFolderSummary(albumCount: Int, childFolderCount: Int): FolderSummary = when {
    albumCount > 0 -> FolderSummary.Albums(albumCount)
    childFolderCount > 0 -> FolderSummary.Folders(childFolderCount)
    else -> FolderSummary.Empty
}

/** Breadcrumb of the folders above the open one ("Trips / 2026"), root first; long paths keep the last [maxSegments]. */
fun folderBreadcrumb(path: List<AlbumFolderRef>, maxSegments: Int = 3, separator: String = " / ", ellipsis: String = "…"): String? {
    val parents = path.dropLast(1).map { it.name }
    if (parents.isEmpty()) return null
    val shown = if (parents.size > maxSegments) listOf(ellipsis) + parents.takeLast(maxSegments) else parents
    return shown.joinToString(separator)
}

enum class FolderPickerDisabled { MovedItself, TooDeep }

/** One row of the move picker. [folderId] null is the top level; [depth] is 0 for it and 1 for a top-level folder. */
data class FolderPickerEntry(
    val folderId: Long?,
    val name: String,
    val depth: Int,
    val disabled: FolderPickerDisabled? = null,
) {
    val enabled: Boolean get() = disabled == null
}

/**
 * The whole folder tree as indented rows: the top level first, then folders depth first, siblings by name.
 * [movingFolders] are the folders being moved: they and their descendants cannot be targets, and a target is
 * [FolderPickerDisabled.TooDeep] when the tallest moved subtree would pass [AlbumFolderRules.MAX_FOLDER_DEPTH].
 * Moving only albums needs no subtree room beyond the cap itself (a folder at depth 8 is a valid target).
 */
fun flattenFolderPicker(nodes: List<AlbumFolderRules.Node>, movingFolders: Set<Long> = emptySet()): List<FolderPickerEntry> {
    val children = nodes.groupBy { it.parentId }
    fun sorted(parent: Long?) = children[parent].orEmpty().sortedWith(compareBy<AlbumFolderRules.Node, String>(NaturalOrder) { it.name }.thenBy { it.id })
    fun height(id: Long): Int = 1 + children[id].orEmpty().maxOfOrNull { height(it.id) }.let { it ?: 0 }
    val blocked = movingFolders.flatMapTo(mutableSetOf()) { AlbumFolderRules.subtree(it, nodes) }
    val movedHeight = movingFolders.maxOfOrNull { if (nodes.any { n -> n.id == it }) height(it) else 0 } ?: 0
    val out = mutableListOf(FolderPickerEntry(null, "", 0, if (movedHeight > AlbumFolderRules.MAX_FOLDER_DEPTH) FolderPickerDisabled.TooDeep else null))
    fun visit(parent: Long?, depth: Int, ancestorBlocked: Boolean) {
        sorted(parent).forEach { node ->
            val disabled = when {
                node.id in blocked || ancestorBlocked -> FolderPickerDisabled.MovedItself
                depth + movedHeight > AlbumFolderRules.MAX_FOLDER_DEPTH -> FolderPickerDisabled.TooDeep
                else -> null
            }
            out += FolderPickerEntry(node.id, node.name, depth, disabled)
            visit(node.id, depth + 1, ancestorBlocked || node.id in blocked)
        }
    }
    visit(null, 1, false)
    return out
}

/** Why a folder action was refused, shown inline in its dialog. */
enum class AlbumFolderError { Blank, TooLong, Duplicate, TooDeep, IntoItself, Failed }

/** Maps the message of the [IllegalArgumentException] thrown by the folder repository to an error. */
fun albumFolderError(message: String?): AlbumFolderError {
    val text = message.orEmpty()
    return when {
        text.contains("cannot be blank") -> AlbumFolderError.Blank
        text.contains("too long") -> AlbumFolderError.TooLong
        text.contains("already exists") -> AlbumFolderError.Duplicate
        text.contains("nested deeper") -> AlbumFolderError.TooDeep
        text.contains("into itself") || text.contains("own subfolder") -> AlbumFolderError.IntoItself
        else -> AlbumFolderError.Failed
    }
}
