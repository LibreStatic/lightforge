package com.librestatic.lightforge.core.mediastore

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * `<video basename>_frame_<hh-mm-ss-ms>.jpg`. The basename is the video's name without its last
 * extension; a negative [positionMs] counts as 0. Hours have at least two digits and grow past 99.
 * MediaStore itself appends " (1)" when the name is already taken in the folder.
 */
fun frameStillDisplayName(videoDisplayName: String, positionMs: Long): String {
    val name = videoDisplayName.substringAfterLast('/').substringAfterLast('\\')
    val dot = name.lastIndexOf('.')
    val base = (if (dot > 0) name.substring(0, dot) else name).ifBlank { "video" }
    val total = positionMs.coerceAtLeast(0L)
    val millis = total % 1_000L
    val seconds = total / 1_000L % 60L
    val minutes = total / 60_000L % 60L
    val hours = total / 3_600_000L
    return "%s_frame_%02d-%02d-%02d-%03d.jpg".format(Locale.ROOT, base, hours, minutes, seconds, millis)
}

/**
 * Folder for a still taken from a video in [videoRelativePath]. MediaStore only accepts image inserts
 * under DCIM/ and Pictures/, so the video's folder is kept when it starts with one of them
 * (case-insensitive) and everything else (Movies/, Download/, null, blank) goes to Pictures/Lightforge/.
 */
fun frameStillRelativePath(videoRelativePath: String?): String {
    val path = videoRelativePath?.trim().orEmpty().trimStart('/')
    val first = path.substringBefore('/')
    val allowed = first.equals("DCIM", ignoreCase = true) || first.equals("Pictures", ignoreCase = true)
    // Match MediaWriteSpec even for otherwise valid folder names like Trip..2026.
    if (!allowed || ".." in path) return "Pictures/Lightforge/"
    return if (path.endsWith("/")) path else "$path/"
}

/** Capture time of the frame: the video's date taken plus the playback offset (negative offsets count as 0). */
fun frameStillDateTakenMillis(videoDateTakenMillis: Long, positionMs: Long): Long =
    videoDateTakenMillis + positionMs.coerceAtLeast(0L)

/** EXIF `yyyy:MM:dd HH:mm:ss` in [timeZone]. */
fun exifDateTime(millis: Long, timeZone: TimeZone): String =
    SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).apply { this.timeZone = timeZone }.format(Date(millis))

/** EXIF `+hh:mm` offset of [timeZone] at [millis]. */
fun exifOffsetTime(millis: Long, timeZone: TimeZone): String {
    val minutes = timeZone.getOffset(millis) / 60_000
    val sign = if (minutes < 0) '-' else '+'
    val absolute = kotlin.math.abs(minutes)
    return "%c%02d:%02d".format(Locale.ROOT, sign, absolute / 60, absolute % 60)
}

/** Latitude and longitude from an ISO 6709 string such as `+37.4219-122.0840/`, or null. */
fun parseIso6709Location(value: String?): Pair<Double, Double>? {
    val match = Regex("^([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)").find(value?.trim().orEmpty()) ?: return null
    val latitude = match.groupValues[1].toDoubleOrNull() ?: return null
    val longitude = match.groupValues[2].toDoubleOrNull() ?: return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return latitude to longitude
}

/** Writes the capture date (with offset and sub-second) and optional GPS into [file]'s EXIF. */
fun writeFrameStillExif(
    file: File,
    dateTakenMillis: Long,
    location: Pair<Double, Double>?,
    timeZone: TimeZone = TimeZone.getDefault(),
) {
    val exif = ExifInterface(file)
    val formatted = exifDateTime(dateTakenMillis, timeZone)
    val subSecond = "%03d".format(Locale.ROOT, Math.floorMod(dateTakenMillis, 1_000L))
    val offset = exifOffsetTime(dateTakenMillis, timeZone)
    exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, formatted)
    exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, formatted)
    exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, subSecond)
    exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
    if (location != null) exif.setLatLong(location.first, location.second)
    exif.saveAttributes()
}
