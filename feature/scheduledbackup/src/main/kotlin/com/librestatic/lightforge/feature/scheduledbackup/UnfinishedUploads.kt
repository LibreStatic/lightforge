package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import java.io.File
import java.io.IOException

/**
 * Names this phone gave to files it began to write on a server and did not finish or remove. A name is
 * noted before the file exists there, so a run cut at any point leaves a trace of what to clean up.
 */
class UnfinishedUploads(private val file: File) {
    private val pending: MutableSet<String> =
        (try {
            if (file.isFile) file.readLines().filter(String::isNotBlank) else emptyList()
        } catch (_: IOException) {
            emptyList()
        }).toMutableSet()

    val names: List<String>
        @Synchronized get() = pending.toList()

    @Synchronized
    fun add(names: Collection<String>) {
        if (pending.addAll(names)) save()
    }

    @Synchronized
    fun remove(names: Collection<String>) {
        if (pending.removeAll(names.toSet())) save()
    }

    private fun save() {
        try {
            if (pending.isEmpty()) file.delete() else atomicWrite(file, pending.joinToString("\n"))
        } catch (_: IOException) {
            // Kept in memory; the next change writes the whole list again.
        }
    }
}

/** Removes exactly the given files from the folder of the copies and returns the ones that are no longer there. */
fun interface UnfinishedUploadsRemover {
    suspend fun remove(profile: RemoteProfile, names: List<String>): Collection<String>
}
