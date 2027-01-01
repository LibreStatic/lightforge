package com.librestatic.lightforge.feature.remotealbums

import androidx.exifinterface.media.ExifInterface
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** When a photo or video was taken, by what the file itself says. Null for what a camera without a date writes. */
internal object RemoteTakenDates {
    private val written = Regex("(\\d{4})\\D?(\\d{2})\\D?(\\d{2})\\D?(\\d{2})\\D?(\\d{2})\\D?(\\d{2}).*")

    fun of(exif: ExifInterface): Long? =
        photo(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL), exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
            ?: photo(exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED), exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED))

    /** Without an [offset] it is the time of the clock of the camera: the one of this phone is the best guess. */
    fun photo(text: String?, offset: String?, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): Long? {
        val where =
            try {
                offset?.trim()?.takeIf { it.isNotEmpty() }?.let(ZoneOffset::of)
            } catch (_: DateTimeException) {
                null
            }
        return read(text, where ?: zone, now)
    }

    /** Videos say it in the time of Greenwich. */
    fun video(text: String?, now: Long = System.currentTimeMillis()): Long? = read(text, ZoneOffset.UTC, now)

    private fun read(text: String?, zone: ZoneId, now: Long): Long? {
        val parts = written.matchEntire(text?.trim() ?: return null)?.groupValues?.drop(1)?.map { it.toInt() } ?: return null
        val time =
            try {
                LocalDateTime.of(parts[0], parts[1], parts[2], parts[3], parts[4], parts[5])
            } catch (_: DateTimeException) {
                return null
            }
        return time.atZone(zone).toInstant().toEpochMilli().takeIf { it in RemoteDates.Oldest..now + RemoteDates.DayMillis }
    }
}
