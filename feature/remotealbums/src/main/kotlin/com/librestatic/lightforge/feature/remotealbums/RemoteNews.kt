package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.util.concurrent.atomic.AtomicInteger

/** What an answer of the server brought. It is said once and goes away by itself. */
data class RemoteNews(
    /** Photos, videos and folders that were not there the last time. Zero is only said to who asked. */
    val added: Int,
    /** Tells one answer from the next, also when both brought the same. */
    val id: Int = ids.incrementAndGet(),
) {
    companion object {
        private val ids = AtomicInteger()

        private fun orNull(added: Int, asked: Boolean) = if (added > 0 || asked) RemoteNews(added) else null

        /** A photo that changed on the server is not new. */
        fun of(before: RemoteFolder, now: RemoteFolder, asked: Boolean): RemoteNews? {
            val files = before.media.mapTo(HashSet()) { it.path }
            val folders = (before.folders + before.links).mapTo(HashSet()) { it.name }
            return orNull(now.media.count { it.path !in files } + (now.folders + now.links).count { it.name !in folders }, asked)
        }

        internal fun of(before: RemoteKnown, root: RemotePath, now: Map<RemotePath, List<RemoteMediaRef>>, asked: Boolean): RemoteNews? =
            if (before.folders.isEmpty()) null else orNull(before.newIn(root, now), asked)
    }
}

/** What "All files" knew of an album before asking the server again. */
internal class RemoteKnown(
    val files: Map<RemotePath, List<RemoteMediaRef>>,
    /** The names of the folders inside each one that had been read. */
    val folders: Map<RemotePath, Set<String>>,
) {
    /**
     * How many photos and videos of [now] are new. The ones of a folder that nobody had read are not: they may have
     * been there for years. Unless the folder itself is new, because the one that holds it did not have it.
     */
    fun newIn(root: RemotePath, now: Map<RemotePath, List<RemoteMediaRef>>): Int =
        now.entries.sumOf { (folder, media) ->
            when {
                folder in folders -> {
                    val before = files[folder].orEmpty().mapTo(HashSet()) { it.path }
                    media.count { it.path !in before }
                }
                isNew(root, folder) -> media.size
                else -> 0
            }
        }

    private fun isNew(root: RemotePath, folder: RemotePath): Boolean {
        val way = root.downTo(folder)
        val last = way.indexOfLast { it in folders }
        return last in 0 until way.lastIndex && way[last + 1].name !in folders.getValue(way[last])
    }
}
