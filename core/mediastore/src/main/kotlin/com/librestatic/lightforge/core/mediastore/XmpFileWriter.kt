package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class XmpSkipReason { NotJpeg, ExtendedXmp, PacketTooLarge, Malformed, FileTooLarge, ReadOnly, IoError }

sealed interface XmpWriteResult {
    /** [previousPacket] is the XMP packet the file held before (null: none), the undo payload. */
    data class Written(val previousPacket: ByteArray?) : XmpWriteResult

    /** The file is untouched (or was put back byte for byte). */
    data class Skipped(val reason: XmpSkipReason, val cause: Throwable? = null) : XmpWriteResult
}

/**
 * Writes tags, rating and caption into a JPEG's XMP through a write grant, with the same safety as
 * [ExifDateWriter]: the edit is made and verified on a cache copy and only then streamed over the original,
 * which is written back if that last step fails.
 */
object XmpFileWriter {
    fun classify(mimeType: String): Boolean = mimeType.trim().lowercase() == "image/jpeg"

    suspend fun embedToUri(
        resolver: ContentResolver,
        uri: Uri,
        annotations: XmpAnnotations,
        cacheDir: File,
    ): XmpWriteResult = embedToDescriptor({ mode -> resolver.openFileDescriptor(uri, mode) }, annotations, cacheDir, mediaPathOf(resolver, uri))

    /** Puts [previousPacket] back (null removes the XMP segment). */
    suspend fun restoreToUri(
        resolver: ContentResolver,
        uri: Uri,
        previousPacket: ByteArray?,
        cacheDir: File,
    ): XmpWriteResult = rewrite({ mode -> resolver.openFileDescriptor(uri, mode) }, cacheDir,
        transform = { bytes -> XmpJpeg.withPacket(bytes, previousPacket) },
        verify = { bytes -> XmpJpeg.packetOf(bytes).let { now -> if (previousPacket == null) now == null else now != null && now.contentEquals(previousPacket) } },
        path = mediaPathOf(resolver, uri),
    )

    internal suspend fun embedToDescriptor(
        open: (String) -> ParcelFileDescriptor?,
        annotations: XmpAnnotations,
        cacheDir: File,
        path: String? = null,
    ): XmpWriteResult = rewrite(open, cacheDir,
        path = path,
        transform = { bytes -> XmpJpeg.embed(bytes, annotations) },
        verify = { bytes ->
            val read = XmpJpeg.read(bytes)
            val expected = XmpAnnotations(
                annotations.rating,
                annotations.tags.map { it.trim() }.filter { it.isNotEmpty() },
                annotations.description.trim(),
            )
            if (expected.rating == 0 && expected.tags.isEmpty() && expected.description.isEmpty()) {
                read == null || (read.rating == 0 && read.tags.isEmpty() && read.description.isEmpty())
            } else read == expected
        },
    )

    private suspend fun rewrite(
        open: (String) -> ParcelFileDescriptor?,
        cacheDir: File,
        transform: (ByteArray) -> XmpEmbedResult,
        verify: (ByteArray) -> Boolean,
        path: String?,
    ): XmpWriteResult = withContext(Dispatchers.IO) {
        val token = UUID.randomUUID().toString()
        val backup = File(cacheDir, "xmp-edit-$token.orig")
        val work = File(cacheDir, "xmp-edit-$token.work")
        try {
            cacheDir.mkdirs()
            val source = try { open("r") } catch (e: IOException) { return@withContext XmpWriteResult.Skipped(XmpSkipReason.ReadOnly, e) }
                ?: return@withContext XmpWriteResult.Skipped(XmpSkipReason.IoError)
            val modified = source.use {
                val time = PreservedModifiedTime.of(it, path)
                FileInputStream(it.fileDescriptor).use { input -> backup.outputStream().use { out -> input.copyTo(out) } }
                time
            }
            ensureActive()
            if (backup.length() > XmpJpeg.MaximumFileBytes) return@withContext XmpWriteResult.Skipped(XmpSkipReason.FileTooLarge)
            val edited = when (val result = transform(backup.readBytes())) {
                is XmpEmbedResult.Refused -> return@withContext XmpWriteResult.Skipped(result.reason.toSkip())
                is XmpEmbedResult.Embedded -> result
            }
            ensureActive()
            if (!verify(edited.bytes)) return@withContext XmpWriteResult.Skipped(XmpSkipReason.IoError)
            work.writeBytes(edited.bytes)
            ensureActive()
            val target = try { open("rw") } catch (e: Exception) {
                if (e is CancellationException) throw e
                return@withContext XmpWriteResult.Skipped(XmpSkipReason.ReadOnly, e)
            } ?: return@withContext XmpWriteResult.Skipped(XmpSkipReason.ReadOnly)
            try {
                target.use { SafeExifRewrite.overwrite(it, work, modified) }
            } catch (e: Exception) {
                runCatching { open("rw")?.use { SafeExifRewrite.overwrite(it, backup, modified) } }
                return@withContext XmpWriteResult.Skipped(XmpSkipReason.IoError, e)
            }
            XmpWriteResult.Written(edited.previousPacket)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            XmpWriteResult.Skipped(XmpSkipReason.IoError, e)
        } finally {
            backup.delete()
            work.delete()
        }
    }

    private fun XmpRefusal.toSkip() = when (this) {
        XmpRefusal.NotJpeg -> XmpSkipReason.NotJpeg
        XmpRefusal.ExtendedXmp -> XmpSkipReason.ExtendedXmp
        XmpRefusal.PacketTooLarge -> XmpSkipReason.PacketTooLarge
        XmpRefusal.Malformed -> XmpSkipReason.Malformed
        XmpRefusal.FileTooLarge -> XmpSkipReason.FileTooLarge
    }
}
