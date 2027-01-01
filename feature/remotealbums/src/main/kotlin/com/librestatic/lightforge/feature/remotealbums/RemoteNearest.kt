package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath

/**
 * The newest photos and videos of the folder at [path]. When it has none of its own, the ones of the nearest folders
 * below that do, level by level, so that a folder of folders shows something all the way up. [folder] reads one, or
 * gives null when it cannot. It never goes through links, because they are not among the folders.
 */
internal fun nearestPictures(path: RemotePath, count: Int, folder: (RemotePath) -> RemoteFolder?): List<RemoteMediaRef> {
    var reads = 0
    var level = listOf(path)
    while (level.isNotEmpty()) {
        val found = ArrayList<RemoteMediaRef>()
        val below = ArrayList<RemotePath>()
        for (at in level) {
            // Each one can be a question for the server, and this is only for the picture of a tile.
            if (found.size >= count || reads >= MaxReads) break
            reads++
            val read = folder(at) ?: continue
            for (index in 0 until minOf(count, read.media.size)) found += read.media[index]
            if (found.isEmpty() && below.size < MaxReads) read.folders.mapTo(below) { at.child(it.name) }
        }
        if (found.isNotEmpty()) return found.sortedByDescending { it.modifiedMillis }.take(count)
        level = below
    }
    return emptyList()
}

private const val MaxReads = 24
