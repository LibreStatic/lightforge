package com.librestatic.lightforge.core.model

/**
 * A virtual folder that groups albums. [albumCount] counts every album in the folder and its subfolders;
 * [childFolderCount] counts only the direct subfolders. [covers] holds up to four keys for the mosaic.
 */
data class AlbumFolder(
    val id: Long,
    val parentId: Long?,
    val name: String,
    val albumCount: Int,
    val childFolderCount: Int,
    val covers: List<MediaKey>,
)

/** One step of a breadcrumb path, root first. */
data class AlbumFolderRef(val id: Long, val name: String)

sealed interface AlbumFolderEntry {
    data class Folder(val folder: AlbumFolder) : AlbumFolderEntry
    data class Album(val summary: AlbumSummary) : AlbumFolderEntry
}
