package com.librestatic.lightforge.core.database

/** How many of some given items one album (a bucket id or an album id) still lists. */
data class ListedPerAlbumRow(val albumRef: Long, val itemCount: Long)

/** What some given items still add to one folder of the folder browser. */
data class ListedPerFolderRow(
    val relativePath: String?,
    val bucketId: Long?,
    val itemCount: Long,
    val imageCount: Long,
    val videoCount: Long,
    val totalBytes: Long,
)
