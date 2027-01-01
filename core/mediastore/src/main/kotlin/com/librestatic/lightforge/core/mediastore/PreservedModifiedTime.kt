package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The last-modified time of a file that is about to be rewritten in place, to give it back afterwards.
 *
 * It matters because a photo whose EXIF date has no time zone is dated by MediaProvider with the help of the
 * file's time: when that time is more than a day away from the EXIF date, the provider stores no capture date at
 * all and the photo would move to another day in every gallery.
 */
internal class PreservedModifiedTime private constructor(
    private val millis: Long,
    private val sizeBytes: Long,
    private val path: String?,
) {
    /** Call it once the new bytes are written and before [descriptor] is closed. False when the system refused. */
    fun restore(descriptor: ParcelFileDescriptor, newSizeBytes: Long): Boolean {
        if (millis <= 0L) return false
        val target = restoredModifiedMillis(millis, sizeBytes, newSizeBytes)
        return candidates(descriptor, path).any { file -> runCatching { file.setLastModified(target) }.getOrDefault(false) }
    }

    companion object {
        fun of(descriptor: ParcelFileDescriptor, path: String?): PreservedModifiedTime {
            val file = candidates(descriptor, path).firstOrNull { modifiedOf(it) > 0L }
            return PreservedModifiedTime(
                millis = file?.let(::modifiedOf) ?: 0L,
                sizeBytes = runCatching { descriptor.statSize }.getOrDefault(-1L),
                path = path,
            )
        }

        private fun modifiedOf(file: File): Long = runCatching { file.lastModified() }.getOrDefault(0L)

        // The path is served by MediaProvider's own file system, which honours the write access the app was
        // given. The descriptor can point below it, where only the owner may change times, so it comes second.
        private fun candidates(descriptor: ParcelFileDescriptor, path: String?): List<File> = listOfNotNull(
            path?.let(::File),
            runCatching { File("/proc/self/fd/${descriptor.fd}") }.getOrNull(),
        )
    }
}

/**
 * MediaProvider skips a file whose size and time are both unchanged, so an edit that keeps the size gets a time two
 * seconds later (the coarsest step of the file systems on cards and USB drives).
 */
internal fun restoredModifiedMillis(originalMillis: Long, oldSizeBytes: Long, newSizeBytes: Long): Long =
    if (oldSizeBytes == newSizeBytes) originalMillis + 2_000L else originalMillis

/** [queryMediaPath] off the caller's thread. */
internal suspend fun mediaPathOf(resolver: ContentResolver, uri: Uri): String? =
    withContext(Dispatchers.IO) { queryMediaPath(resolver, uri) }

/** Where the media item behind [uri] lives, or null when the provider does not say. */
@Suppress("DEPRECATION")
internal fun queryMediaPath(resolver: ContentResolver, uri: Uri): String? = runCatching {
    resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
    }
}.getOrNull()
