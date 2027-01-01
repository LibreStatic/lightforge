package com.librestatic.lightforge

import android.content.ContentResolver
import android.os.Bundle
import android.provider.MediaStore
import java.io.File

/** A file name the system lists; [setAside] files (trash, unfinished saves) have another name on disk meanwhile. */
internal data class ListedFileName(val name: String, val setAside: Boolean)

/**
 * Which names are taken in a folder now. The library's own table is not enough: right after a rename or an undo,
 * and for files that are gone, it can still hold the old name, and a new file would get "(2)" for no reason.
 * So a name counts when the folder has it on disk or the system lists it, and a name only the library remembers
 * counts when its file is really there.
 */
internal class FolderNameReader(
    /** Names on disk, or null when the folder cannot be read. */
    private val onDisk: (volumeName: String, relativePath: String) -> List<String>?,
    /** Names the system lists, or null when it cannot answer. */
    private val listed: (volumeName: String, relativePath: String) -> List<ListedFileName>?,
    private val indexed: suspend (volumeName: String, relativePath: String) -> Collection<String>,
    private val exists: (volumeName: String, relativePath: String, name: String) -> Boolean,
) {
    suspend fun takenNames(volumeName: String, relativePath: String): Set<String> {
        val disk = onDisk(volumeName, relativePath)
        val system = listed(volumeName, relativePath)
        val library = indexed(volumeName, relativePath)
        if (disk == null) return system?.mapTo(HashSet()) { it.name } ?: library.toSet()
        // A file in the trash gets its name back when it is restored, so the name stays reserved.
        val taken = disk.mapTo(HashSet()) { SetAside.matchEntire(it)?.groupValues?.get(1) ?: it }
        val known = taken.mapTo(HashSet()) { it.lowercase() }
        fun addIfReal(name: String) {
            if (known.add(name.lowercase()) && exists(volumeName, relativePath, name)) taken += name
        }
        system.orEmpty().filter { it.setAside }.forEach { if (known.add(it.name.lowercase())) taken += it.name }
        system.orEmpty().forEach { addIfReal(it.name) }
        library.forEach(::addIfReal)
        return taken
    }

    private companion object {
        /** How Android names files in the trash and files still being written. */
        val SetAside = Regex("""\.(?:trashed|pending)-\d+-(.+)""")
    }
}

/** The reader over the real device; [pathOf] is null when the volume cannot be reached by path. */
internal fun folderNameReader(
    resolver: () -> ContentResolver,
    pathOf: (volumeName: String, relativePath: String, name: String?) -> String?,
    indexed: suspend (volumeName: String, relativePath: String) -> Collection<String>,
) = FolderNameReader(
    onDisk = { volume, path -> pathOf(volume, path, null)?.let { File(it).list()?.asList() } },
    listed = { volume, path -> runCatching { resolver().listedNames(volume, path) }.getOrNull() },
    indexed = indexed,
    exists = { volume, path, name -> pathOf(volume, path, name)?.let { File(it).exists() } == true },
)

private fun ContentResolver.listedNames(volumeName: String, relativePath: String): List<ListedFileName>? = query(
    MediaStore.Files.getContentUri(volumeName),
    arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.IS_TRASHED, MediaStore.MediaColumns.IS_PENDING),
    Bundle().apply {
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.RELATIVE_PATH}=?")
        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(relativePath))
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
    },
    null,
)?.use { cursor ->
    buildList {
        while (cursor.moveToNext()) {
            val name = cursor.getString(0) ?: continue
            add(ListedFileName(name, setAside = cursor.getInt(1) == 1 || cursor.getInt(2) == 1))
        }
    }
}
