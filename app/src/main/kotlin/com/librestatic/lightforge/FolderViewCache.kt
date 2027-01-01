package com.librestatic.lightforge

import android.util.Log
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineMedia
import java.io.File
import java.io.IOException

/** The top of a folder as it was last seen, in one filter and order: its first photos and the counts by day. */
internal data class FolderView(val rows: List<TimelineMedia>, val days: List<TimelineDayBucket>)

/**
 * What each folder showed last, so that opening it again shows that at once while it is read again, as Photos does at
 * launch with [LaunchView]. Only folders of the phone: albums the user makes reuse their numbers, and locked photos are
 * in no folder. Kept outside the app's cache and out of backups; a missing or unreadable file only means a short wait.
 */
internal class FolderViewCache(
    directory: File,
    /** Without access to the photos nothing is shown, and what was kept is removed. */
    private val usable: () -> Boolean,
    private val connectedVolumes: () -> Set<String> = { emptySet() },
) {
    private val directory = File(directory, "folder-views")
    private val lock = Any()
    /** Removed, or on the way out, in this run: a screen may still hold them and try to keep them again. */
    private val forgotten = HashSet<MediaKey>()

    fun read(request: AlbumRequest): FolderView? {
        if (!usable()) {
            clear()
            return null
        }
        val view = synchronized(lock) { fileOf(request)?.let(::read)?.takeUnless { view -> view.rows.any { it.key in forgotten } } }
            ?: return null
        val away = view.rows.mapTo(HashSet()) { it.key.volumeName }
        away.remove("external_primary")
        return view.takeIf { away.isEmpty() || connectedVolumes().containsAll(away) }
    }

    /** Keeps the first [MaxRows] of [rows]; a folder with nothing is forgotten. */
    fun save(request: AlbumRequest, rows: List<TimelineMedia>, days: List<TimelineDayBucket>) = synchronized(lock) {
        val file = fileOf(request) ?: return
        // Held by a screen from before they left: none of it is written.
        if (rows.any { it.key in forgotten }) return
        val view = FolderView(
            rows.filter { it.pendingSaveId == null && !it.isHiddenOverlay }.take(MaxRows),
            days.map { it.copy(cover = null) },
        )
        if (view.rows.isEmpty()) {
            file.delete()
            return
        }
        if (read(file) == view) {
            file.setLastModified(System.currentTimeMillis())
            return
        }
        // Written apart and renamed, so a half-written file is never read.
        val pending = File(directory, file.name + ".pending")
        try {
            directory.mkdirs()
            pending.writeBytes(LaunchViewCodec.encode(view))
            if (!pending.renameTo(file)) pending.delete()
        } catch (failure: IOException) {
            pending.delete()
            Log.w(Tag, "Could not save a folder view", failure)
        }
        directory.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MaxFolders).forEach { it.delete() }
    }

    /**
     * Drops every kept view that shows one of [keys], which are being removed, as after a move to the private album,
     * and keeps them out until [allow].
     */
    fun forget(keys: Set<MediaKey>) = synchronized(lock) {
        forgotten += keys
        drop(keys)
    }

    /** [keys] stayed after all: the removal was refused or undone. */
    fun allow(keys: Set<MediaKey>) {
        synchronized(lock) { forgotten.removeAll(keys) }
    }

    /** Drops every kept view that shows one of [keys]; a later reading may keep them again. */
    fun drop(keys: Set<MediaKey>): Unit = synchronized(lock) {
        if (keys.isEmpty()) return
        for (file in directory.listFiles().orEmpty()) {
            if (read(file)?.rows?.any { it.key in keys } != false) file.delete()
        }
    }

    /** Drops the views of folders that are no longer among [folders]: hidden, emptied or removed, by anyone. */
    fun retainFolders(folders: Set<Pair<String, Long>>): Unit = synchronized(lock) {
        val kept = folders.mapTo(HashSet()) { (volume, bucket) -> "$volume.$bucket." }
        for (file in directory.listFiles().orEmpty()) {
            if (kept.none { file.name.startsWith(it) }) file.delete()
        }
    }

    fun clear(): Unit = synchronized(lock) { directory.listFiles()?.forEach { it.delete() } }

    private fun read(file: File): FolderView? = if (!file.exists()) null else
        runCatching { LaunchViewCodec.decodeFolder(file.readBytes()) }
            .onFailure { Log.w(Tag, "Ignoring a folder view", it) }.getOrNull()

    /** One file per folder, filter and order, so one can never stand in for another. Null for what is not kept. */
    private fun fileOf(request: AlbumRequest): File? {
        val key = request.key as? AlbumKey.Physical ?: return null
        // A shuffle is another one each time.
        if (request.sort.name == "Random") return null
        return File(directory, "${key.volumeName}.${key.bucketId}.${request.filter.name}.${request.sort.name}")
    }

    companion object {
        /** For who has no cache at hand when a folder is hidden. */
        fun clearAll(directory: File) = FolderViewCache(directory, usable = { true }).clear()

        /** No more than the first reading of a folder brings, so the update never has fewer. */
        const val MaxRows = 180
        const val MaxFolders = 40
        private const val Tag = "FolderViewCache"
    }
}
