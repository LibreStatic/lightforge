package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/**
 * Opens [uri] for reading through [MediaStore.setRequireOriginal] so Android's GPS redaction is never written
 * back; other modes use the plain uri. Without ACCESS_MEDIA_LOCATION, opening for reading throws
 * [UnsupportedOperationException] (what MediaProvider does) or [SecurityException].
 */
internal fun originalOpener(resolver: ContentResolver, uri: Uri): (String) -> ParcelFileDescriptor? = { mode ->
    if (mode == "r") {
        val source = try { MediaStore.setRequireOriginal(uri) } catch (_: UnsupportedOperationException) { uri }
        resolver.openFileDescriptor(source, mode)
    } else {
        resolver.openFileDescriptor(uri, mode)
    }
}

internal enum class SafeRewriteFailure { UnsupportedFormat, ReadOnly, IoError, LocationAccess }

internal sealed interface SafeRewriteResult<out T> {
    /** [original] is whatever the transform returned (what the file held before the edit). */
    data class Written<T>(val original: T) : SafeRewriteResult<T>

    /** The file is untouched (or was put back byte for byte). */
    data class Failed(val reason: SafeRewriteFailure, val cause: Throwable? = null) : SafeRewriteResult<Nothing>
}

/**
 * Edits a file behind a descriptor without ever leaving it half-written: the bytes are copied to a cache
 * backup, the transform runs on a work copy, the result is verified, and only then streamed over the
 * original; if that last step fails the backup is written back. Cancellation is honoured between steps
 * (never mid-overwrite).
 *
 * [open] is supplied by the caller and receives `"r"` for the read step and `"rw"` for the write step, so a
 * caller can read a different view of the file than it writes (e.g. the unredacted original).
 *
 * The file keeps its last-modified time (see [PreservedModifiedTime]): every in-place edit of an original goes
 * through [overwrite], so none of them moves the photo to today. [path] is the file's path when it is known.
 */
internal object SafeExifRewrite {
    suspend fun <T> rewrite(
        open: (String) -> ParcelFileDescriptor?,
        cacheDir: File,
        cachePrefix: String,
        transform: (File) -> T,
        verify: (File, T) -> Boolean,
        path: String? = null,
    ): SafeRewriteResult<T> = withContext(Dispatchers.IO) {
        val token = UUID.randomUUID().toString()
        val backup = File(cacheDir, "$cachePrefix-$token.orig")
        val work = File(cacheDir, "$cachePrefix-$token.work")
        try {
            cacheDir.mkdirs()
            val source = try { open("r") } catch (e: SecurityException) {
                // The unredacted original is not readable (no ACCESS_MEDIA_LOCATION): writing the redacted bytes would strip the GPS.
                return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.LocationAccess, e)
            } catch (e: UnsupportedOperationException) {
                // The same refusal, as MediaProvider reports it for a file this app does not own.
                return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.LocationAccess, e)
            } catch (e: IOException) { return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.ReadOnly, e) }
                ?: return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.IoError)
            val modified = source.use {
                val time = PreservedModifiedTime.of(it, path)
                FileInputStream(it.fileDescriptor).use { input -> backup.outputStream().use { out -> input.copyTo(out) } }
                time
            }
            ensureActive()
            backup.copyTo(work, overwrite = true)
            val original = try { transform(work) } catch (e: Exception) {
                if (e is CancellationException) throw e
                return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.UnsupportedFormat, e)
            }
            ensureActive()
            if (!verify(work, original)) return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.IoError)
            ensureActive()
            val target = try { open("rw") } catch (e: Exception) {
                if (e is CancellationException) throw e
                return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.ReadOnly, e)
            } ?: return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.ReadOnly)
            try {
                target.use { overwrite(it, work, modified) }
            } catch (e: Exception) {
                // Best effort: put the original bytes back so a half-written file is not left behind.
                runCatching { open("rw")?.use { overwrite(it, backup, modified) } }
                return@withContext SafeRewriteResult.Failed(SafeRewriteFailure.IoError, e)
            }
            SafeRewriteResult.Written(original)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeRewriteResult.Failed(SafeRewriteFailure.IoError, e)
        } finally {
            backup.delete()
            work.delete()
        }
    }

    /** Replaces the contents behind [descriptor] and gives the file its old time back while it is still open. */
    internal fun overwrite(descriptor: ParcelFileDescriptor, bytes: File, modified: PreservedModifiedTime) {
        FileOutputStream(descriptor.fileDescriptor).use { out ->
            val channel = out.channel
            channel.truncate(0)
            channel.position(0)
            bytes.inputStream().use { it.copyTo(out) }
            out.flush()
            out.fd.sync()
        }
        // Before the caller closes the descriptor: MediaProvider scans the file when it is closed.
        modified.restore(descriptor, bytes.length())
    }
}
