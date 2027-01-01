package com.librestatic.lightforge.core.thumbnail

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Keeps thumbnails the app has to decode by itself. MediaProvider stores the ones it makes, but for a
 * format it does not know (JPEG XL) every app start would decode the whole picture again. Files live in the
 * app's private cache directory, least recently used ones go first once [maxBytes] is exceeded.
 */
internal class ThumbnailDiskCache(
    private val directory: File,
    private val maxBytes: Long = DefaultMaxBytes,
) {
    /**
     * Names the thumbnail of the file as it is now, so an edited file gets a new one. Null when the file
     * cannot be identified, or is not a library item (nothing is stored for content other apps share).
     */
    fun keyFor(resolver: ContentResolver, uri: Uri, width: Int, height: Int): String? {
        if (uri.authority != MediaStore.AUTHORITY) return null
        return try {
            resolver.openFileDescriptor(uri, "r")?.use {
                val stat = Os.fstat(it.fileDescriptor)
                key(uri.toString(), stat.st_size, stat.st_mtime, width, height)
            }
        } catch (_: IOException) {
            null
        } catch (_: ErrnoException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    fun get(key: String): Bitmap? {
        val file = File(directory, key)
        if (!file.isFile) return null
        val bitmap = BitmapFactory.decodeFile(file.path)
        if (bitmap == null) file.delete() else file.setLastModified(System.currentTimeMillis())
        return bitmap
    }

    /** Best effort: a full disk only means the thumbnail is decoded again next time. */
    fun put(key: String, bitmap: Bitmap) {
        try {
            directory.mkdirs()
            val pending = File.createTempFile("pending", null, directory)
            val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val written = pending.outputStream().use { bitmap.compress(format, JpegQuality, it) }
            if (!written || !pending.renameTo(File(directory, key))) pending.delete()
            trim()
        } catch (_: IOException) {
            // Not stored; see above.
        }
    }

    internal fun trim() = synchronized(TrimLock) {
        val files = directory.listFiles().orEmpty().filter(File::isFile).sortedBy(File::lastModified)
        var total = files.sumOf(File::length)
        for (file in files) {
            if (total <= maxBytes) break
            total -= file.length()
            file.delete()
        }
    }

    companion object {
        const val DefaultMaxBytes = 32L * 1024 * 1024
        private const val JpegQuality = 92
        private val TrimLock = Any()

        internal fun key(uri: String, fileBytes: Long, modifiedSeconds: Long, width: Int, height: Int): String =
            MessageDigest.getInstance("SHA-256")
                .digest("$uri|$fileBytes|$modifiedSeconds|$width|$height".toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}
