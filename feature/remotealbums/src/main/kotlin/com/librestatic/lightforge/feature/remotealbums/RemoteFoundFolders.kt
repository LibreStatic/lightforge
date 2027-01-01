package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath

/** A folder of an album, at any depth, that has photos or videos of its own. */
data class RemoteFoundFolder(
    val path: RemotePath,
    /** The way from the folder of the album, for the ones that are not right inside it. */
    val below: String?,
    val count: Int,
    val bytes: Long,
    val newestMillis: Long,
    /** Its newest ones, for its picture. */
    val previews: List<RemoteMediaRef>,
)

/** The folders that hold [media], which is what "All files" found from [root] down, in the order of [sort]. */
internal fun foundFolders(root: RemotePath, media: List<RemoteMediaRef>, sort: RemoteMediaSort): List<RemoteFoundFolder> {
    val folders =
        media.groupBy { it.path.parent ?: RemotePath.Root }.map { (path, files) ->
            val newest = files.sortedWith(compareByDescending<RemoteMediaRef> { it.modifiedMillis }.thenBy(ExactNames) { it.name })
            val way = path.segments.drop(root.segments.size)
            RemoteFoundFolder(
                path = path,
                below = way.takeIf { it.size > 1 }?.joinToString(" / "),
                count = files.size,
                bytes = files.sumOf { it.size },
                newestMillis = newest.first().modifiedMillis,
                previews = newest.take(FolderPreviews),
            )
        }
    // Folders with the same name are common: the whole path keeps each one in its place.
    val name = compareBy<RemoteFoundFolder, String>(NaturalNames) { it.path.name }.thenBy(ExactNames) { it.path.toString() }
    val exact = compareBy<RemoteFoundFolder, String>(ExactNames) { it.path.name }.thenBy(ExactNames) { it.path.toString() }
    return folders.sortedWith(
        when (sort) {
            RemoteMediaSort.Newest, RemoteMediaSort.TakenNewest -> compareByDescending<RemoteFoundFolder> { it.newestMillis }.then(name)
            RemoteMediaSort.Oldest, RemoteMediaSort.TakenOldest -> compareBy<RemoteFoundFolder> { it.newestMillis }.then(name)
            RemoteMediaSort.Name -> name
            RemoteMediaSort.NameDescending -> name.reversed()
            RemoteMediaSort.NameExact -> exact
            RemoteMediaSort.NameExactDescending -> exact.reversed()
            RemoteMediaSort.Largest -> compareByDescending<RemoteFoundFolder> { it.bytes }.then(name)
            RemoteMediaSort.Smallest -> compareBy<RemoteFoundFolder> { it.bytes }.then(name)
            RemoteMediaSort.Random -> compareBy<RemoteFoundFolder> { RemoteShuffle.rank(it.path.toString()) }.then(name)
        }
    )
}

private const val FolderPreviews = 3
