package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.MediaKind
import java.io.IOException
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * Whether an image has to be opened to learn when it was taken. MediaProvider leaves the date empty when the EXIF
 * date has no time zone and the file's own time is more than a day away from it (a copied or rewritten photo).
 */
internal fun needsCaptureDate(kind: MediaKind, mimeType: String?, dateTakenMillis: Long?): Boolean =
    kind == MediaKind.Image && dateTakenMillis == null && !mimeType.equals("image/gif", ignoreCase = true)

/** Reads EXIF's DateTimeOriginal; without a time zone it is taken as local time, which is what the camera showed. */
internal object ExifCaptureDate {
    private val format = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)

    /** Null when the value is absent, blank or not a date (cameras without a set clock write zeros). */
    fun millisOf(dateTimeOriginal: String?, offsetTimeOriginal: String?, zone: ZoneId): Long? {
        val text = dateTimeOriginal?.trim { it <= ' ' }?.replace('-', ':')?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            val local = LocalDateTime.parse(text, format)
            local.atZone(offsetOf(offsetTimeOriginal) ?: zone).toInstant().toEpochMilli().takeIf { it > 0L }
        } catch (_: DateTimeException) {
            null
        }
    }

    /** True when [value] is a time zone offset that can be read, such as "-03:00". */
    fun isOffset(value: String?): Boolean = offsetOf(value) != null

    private fun offsetOf(value: String?): ZoneId? = try {
        value?.trim { it <= ' ' }?.takeIf { it.isNotEmpty() }?.let { ZoneOffset.of(it) }
    } catch (_: DateTimeException) {
        null
    }
}

/** Fills [MediaStoreRecord.dateTakenMillis] from the file when MediaProvider has no date for it. */
internal class CaptureDateProbe(private val resolver: ContentResolver) {
    /** [onUnreadable] is called when the file could not be read, which is not the same as having no date. */
    fun complete(record: MediaStoreRecord, onUnreadable: () -> Unit = {}): MediaStoreRecord {
        if (!needsCaptureDate(record.kind, record.mimeType, record.dateTakenMillis)) return record
        return record.copy(dateTakenMillis = read(record, onUnreadable) ?: return record)
    }

    private fun read(record: MediaStoreRecord, onUnreadable: () -> Unit): Long? = try {
        val opened = resolver.openFileDescriptor(MediaStoreUriFactory.uriFor(record.key), "r")
        if (opened == null) onUnreadable()
        opened?.use { descriptor ->
            val exif = ExifInterface(descriptor.fileDescriptor)
            ExifCaptureDate.millisOf(
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                ZoneId.systemDefault(),
            )
        }
    } catch (_: IOException) {
        onUnreadable()
        null
    } catch (denied: SecurityException) {
        throw denied
    } catch (_: RuntimeException) {
        onUnreadable()
        null
    }
}
