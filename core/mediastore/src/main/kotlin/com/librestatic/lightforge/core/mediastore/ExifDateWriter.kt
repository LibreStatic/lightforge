package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.TimeZone
import java.util.UUID

/** The six EXIF date/offset tags a date edit touches, exactly as stored (null = tag absent). */
data class ExifDateSnapshot(
    val dateTimeOriginal: String?,
    val dateTimeDigitized: String?,
    val dateTime: String?,
    val offsetTimeOriginal: String?,
    val offsetTimeDigitized: String?,
    val offsetTime: String?,
)

enum class DateEditSkipReason { UnsupportedFormat, ReadOnly, IoError }

/** What a date edit does with one item. */
sealed interface DateEditTarget {
    /** The date is embedded in the file's EXIF and the library override is updated too. */
    data object Exif : DateEditTarget

    /** Only the library override changes; the file is never opened (videos). Not a failure. */
    data object IndexOnly : DateEditTarget

    data class Skip(val reason: DateEditSkipReason) : DateEditTarget
}

sealed interface DateEditWriteResult {
    /** [original] is what the file held before the edit (or before the restore). */
    data class Written(val original: ExifDateSnapshot) : DateEditWriteResult

    /** The file is untouched (or was put back byte for byte). */
    data class Failed(val reason: DateEditSkipReason, val cause: Throwable? = null) : DateEditWriteResult
}

object ExifDateWriter {
    /** Formats the installed ExifInterface can both read and write. Everything else (HEIC, AVIF, GIF, RAW...) is skipped. */
    private val writableMimeTypes = setOf("image/jpeg", "image/png", "image/webp")

    fun classify(mimeType: String, kind: MediaKind): DateEditTarget = when {
        kind == MediaKind.Video -> DateEditTarget.IndexOnly
        mimeType.trim().lowercase() in writableMimeTypes -> DateEditTarget.Exif
        else -> DateEditTarget.Skip(DateEditSkipReason.UnsupportedFormat)
    }

    fun snapshotOf(exif: ExifInterface): ExifDateSnapshot = ExifDateSnapshot(
        dateTimeOriginal = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
        dateTimeDigitized = exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED),
        dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME),
        offsetTimeOriginal = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
        offsetTimeDigitized = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED),
        offsetTime = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME),
    )

    fun read(file: File): ExifDateSnapshot = snapshotOf(ExifInterface(file))

    /**
     * The tag values that represent [newMillis]. The wall clock is rendered in the item's existing
     * OffsetTimeOriginal when it parses, otherwise in [fallbackZone]. DateTimeOriginal is always set;
     * DateTimeDigitized and DateTime only when already present; OffsetTimeOriginal is always set (the
     * offset used is known), the other offset tags only when already present.
     */
    fun targetSnapshot(current: ExifDateSnapshot, newMillis: Long, fallbackZone: TimeZone): ExifDateSnapshot {
        val existing = parseOffset(current.offsetTimeOriginal)
        val zone = existing ?: fallbackZone
        val wall = exifDateTime(newMillis, zone)
        val offset = if (existing != null) current.offsetTimeOriginal!!.trim() else exifOffsetTime(newMillis, zone)
        return ExifDateSnapshot(
            dateTimeOriginal = wall,
            dateTimeDigitized = if (current.dateTimeDigitized != null) wall else null,
            dateTime = if (current.dateTime != null) wall else null,
            offsetTimeOriginal = offset,
            offsetTimeDigitized = if (current.offsetTimeDigitized != null) offset else null,
            offsetTime = if (current.offsetTime != null) offset else null,
        )
    }

    /** Writes the new date into [file] and returns the snapshot it held before. Throws on IO failure. */
    fun apply(file: File, newMillis: Long, fallbackZone: TimeZone): ExifDateSnapshot {
        require(newMillis > 0L) { "The capture date must be valid" }
        val exif = ExifInterface(file)
        val original = snapshotOf(exif)
        val target = targetSnapshot(original, newMillis, fallbackZone)
        // Only tags the target sets are touched; absent ones stay absent.
        target.dateTimeOriginal?.let { exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, it) }
        target.dateTimeDigitized?.let { exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, it) }
        target.dateTime?.let { exif.setAttribute(ExifInterface.TAG_DATETIME, it) }
        target.offsetTimeOriginal?.let { exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, it) }
        target.offsetTimeDigitized?.let { exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, it) }
        target.offsetTime?.let { exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, it) }
        exif.saveAttributes()
        return original
    }

    /** Writes [snapshot] back exactly; a null value removes the tag. Returns the snapshot it replaced. */
    fun restore(file: File, snapshot: ExifDateSnapshot): ExifDateSnapshot {
        val exif = ExifInterface(file)
        val before = snapshotOf(exif)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, snapshot.dateTimeOriginal)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, snapshot.dateTimeDigitized)
        exif.setAttribute(ExifInterface.TAG_DATETIME, snapshot.dateTime)
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, snapshot.offsetTimeOriginal)
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, snapshot.offsetTimeDigitized)
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, snapshot.offsetTime)
        exif.saveAttributes()
        return before
    }

    /**
     * Embeds [newMillis] into the file behind [uri]. The edit is made on a cache copy, verified, and only
     * then streamed over the original; if that last step fails the original bytes are written back.
     * Cancellation is honoured between steps (never mid-overwrite).
     */
    suspend fun applyToUri(
        resolver: ContentResolver,
        uri: Uri,
        newMillis: Long,
        fallbackZone: TimeZone,
        cacheDir: File,
    ): DateEditWriteResult = applyToDescriptor({ mode -> resolver.openFileDescriptor(uri, mode) }, newMillis, fallbackZone, cacheDir)

    /** Writes [snapshot] back into the file behind [uri], with the same safety as [applyToUri]. */
    suspend fun restoreToUri(
        resolver: ContentResolver,
        uri: Uri,
        snapshot: ExifDateSnapshot,
        cacheDir: File,
    ): DateEditWriteResult = restoreToDescriptor({ mode -> resolver.openFileDescriptor(uri, mode) }, snapshot, cacheDir)

    internal suspend fun applyToDescriptor(
        open: (String) -> ParcelFileDescriptor?,
        newMillis: Long,
        fallbackZone: TimeZone,
        cacheDir: File,
    ): DateEditWriteResult {
        if (newMillis <= 0L) return DateEditWriteResult.Failed(DateEditSkipReason.IoError, IllegalArgumentException("invalid date"))
        return rewrite(open, cacheDir,
            transform = { file -> apply(file, newMillis, fallbackZone) },
            verify = { file, original ->
                read(file).dateTimeOriginal == targetSnapshot(original, newMillis, fallbackZone).dateTimeOriginal
            },
        )
    }

    internal suspend fun restoreToDescriptor(
        open: (String) -> ParcelFileDescriptor?,
        snapshot: ExifDateSnapshot,
        cacheDir: File,
    ): DateEditWriteResult = rewrite(open, cacheDir,
        transform = { file -> restore(file, snapshot) },
        verify = { file, _ -> read(file) == snapshot },
    )

    private suspend fun rewrite(
        open: (String) -> ParcelFileDescriptor?,
        cacheDir: File,
        transform: (File) -> ExifDateSnapshot,
        verify: (File, ExifDateSnapshot) -> Boolean,
    ): DateEditWriteResult = withContext(Dispatchers.IO) {
        val token = UUID.randomUUID().toString()
        val backup = File(cacheDir, "date-edit-$token.orig")
        val work = File(cacheDir, "date-edit-$token.work")
        try {
            cacheDir.mkdirs()
            val source = try { open("r") } catch (e: IOException) { return@withContext DateEditWriteResult.Failed(DateEditSkipReason.ReadOnly, e) }
                ?: return@withContext DateEditWriteResult.Failed(DateEditSkipReason.IoError)
            source.use { FileInputStream(it.fileDescriptor).use { input -> backup.outputStream().use { out -> input.copyTo(out) } } }
            ensureActive()
            backup.copyTo(work, overwrite = true)
            val original = try { transform(work) } catch (e: Exception) {
                if (e is CancellationException) throw e
                return@withContext DateEditWriteResult.Failed(DateEditSkipReason.UnsupportedFormat, e)
            }
            ensureActive()
            if (!verify(work, original)) return@withContext DateEditWriteResult.Failed(DateEditSkipReason.IoError)
            ensureActive()
            val target = try { open("rw") } catch (e: Exception) {
                if (e is CancellationException) throw e
                return@withContext DateEditWriteResult.Failed(DateEditSkipReason.ReadOnly, e)
            } ?: return@withContext DateEditWriteResult.Failed(DateEditSkipReason.ReadOnly)
            try {
                target.use { overwrite(it, work) }
            } catch (e: Exception) {
                // Best effort: put the original bytes back so a half-written file is not left behind.
                runCatching { open("rw")?.use { overwrite(it, backup) } }
                return@withContext DateEditWriteResult.Failed(DateEditSkipReason.IoError, e)
            }
            DateEditWriteResult.Written(original)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DateEditWriteResult.Failed(DateEditSkipReason.IoError, e)
        } finally {
            backup.delete()
            work.delete()
        }
    }

    private fun overwrite(descriptor: ParcelFileDescriptor, bytes: File) {
        FileOutputStream(descriptor.fileDescriptor).use { out ->
            val channel = out.channel
            channel.truncate(0)
            channel.position(0)
            bytes.inputStream().use { it.copyTo(out) }
            out.flush()
            out.fd.sync()
        }
    }

    /** `+hh:mm` / `-hh:mm` as a fixed-offset zone, or null when absent or malformed. */
    private fun parseOffset(value: String?): TimeZone? {
        val match = Regex("^([+-])(\\d{2}):(\\d{2})$").matchEntire(value?.trim().orEmpty()) ?: return null
        val hours = match.groupValues[2].toInt()
        val minutes = match.groupValues[3].toInt()
        if (hours > 14 || minutes > 59) return null
        return TimeZone.getTimeZone("GMT${match.groupValues[1]}${match.groupValues[2]}:${match.groupValues[3]}")
    }
}
