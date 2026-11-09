package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.ExifGps
import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.GeoEditPlanner
import com.librestatic.lightforge.core.model.GeoEditTarget
import com.librestatic.lightforge.core.model.MediaKind
import java.io.File
import kotlin.math.abs

/** Every GPS tag ExifInterface exposes, exactly as stored. A tag that is not in [tags] is absent. */
data class GpsSnapshot(val tags: Map<String, String>) {
    val isEmpty: Boolean get() = tags.isEmpty()

    /** The embedded position, or null when it is absent or malformed. */
    val coordinate: GeoCoordinate?
        get() = ExifGps.fromExif(
            tags[ExifInterface.TAG_GPS_LATITUDE], tags[ExifInterface.TAG_GPS_LATITUDE_REF],
            tags[ExifInterface.TAG_GPS_LONGITUDE], tags[ExifInterface.TAG_GPS_LONGITUDE_REF],
        )

    companion object {
        val Empty = GpsSnapshot(emptyMap())
    }
}

enum class GeoEditFailReason { UnsupportedFormat, ReadOnly, IoError }

sealed interface GeoEditWriteResult {
    /** [original] is what the file held before the edit (or before the restore). */
    data class Written(val original: GpsSnapshot) : GeoEditWriteResult

    /** The file is untouched (or was put back byte for byte). */
    data class Failed(val reason: GeoEditFailReason, val cause: Throwable? = null) : GeoEditWriteResult
}

object ExifGpsWriter {
    /** All GPS tags the installed ExifInterface knows. */
    val gpsTags: List<String> = listOf(
        ExifInterface.TAG_GPS_VERSION_ID,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_SATELLITES,
        ExifInterface.TAG_GPS_STATUS,
        ExifInterface.TAG_GPS_MEASURE_MODE,
        ExifInterface.TAG_GPS_DOP,
        ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_TRACK,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_MAP_DATUM,
        ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
        ExifInterface.TAG_GPS_DEST_LATITUDE,
        ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
        ExifInterface.TAG_GPS_DEST_LONGITUDE,
        ExifInterface.TAG_GPS_DEST_BEARING_REF,
        ExifInterface.TAG_GPS_DEST_BEARING,
        ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
        ExifInterface.TAG_GPS_DEST_DISTANCE,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_DIFFERENTIAL,
        ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
    )

    private const val TOLERANCE_DEGREES = 1e-5

    fun classify(mimeType: String, kind: MediaKind): GeoEditTarget = GeoEditPlanner.classify(mimeType, kind)

    fun snapshotOf(exif: ExifInterface): GpsSnapshot = GpsSnapshot(
        buildMap { gpsTags.forEach { tag -> exif.getAttribute(tag)?.let { put(tag, it) } } },
    )

    fun read(file: File): GpsSnapshot = snapshotOf(ExifInterface(file))

    /**
     * Sets the position in [file] ([coordinate] non-null: latitude, longitude and their references; every other
     * GPS tag is left alone) or removes every GPS tag (null). Returns the snapshot it held before. Throws on IO failure.
     */
    fun apply(file: File, coordinate: GeoCoordinate?): GpsSnapshot {
        val exif = ExifInterface(file)
        val original = snapshotOf(exif)
        if (coordinate == null) {
            gpsTags.forEach { exif.setAttribute(it, null) }
        } else {
            val value = ExifGps.toExif(coordinate)
            exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, value.latitude)
            exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, value.latitudeRef)
            exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, value.longitude)
            exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, value.longitudeRef)
        }
        exif.saveAttributes()
        return original
    }

    /** Writes [snapshot] back exactly; a missing tag is removed. Returns the snapshot it replaced. */
    fun restore(file: File, snapshot: GpsSnapshot): GpsSnapshot {
        val exif = ExifInterface(file)
        val before = snapshotOf(exif)
        gpsTags.forEach { exif.setAttribute(it, snapshot.tags[it]) }
        exif.saveAttributes()
        return before
    }

    /**
     * Embeds [coordinate] (null removes all GPS tags) into the file behind [uri]. The original is opened with
     * [MediaStore.setRequireOriginal] for reading, so Android's GPS redaction is never written back. Same safety
     * as [ExifDateWriter.applyToUri]: edit a cache copy, verify, then overwrite, rolling back on failure.
     */
    suspend fun applyToUri(
        resolver: ContentResolver,
        uri: Uri,
        coordinate: GeoCoordinate?,
        cacheDir: File,
    ): GeoEditWriteResult = applyToDescriptor(originalOpener(resolver, uri), coordinate, cacheDir)

    /** Writes [snapshot] back into the file behind [uri], with the same safety as [applyToUri]. */
    suspend fun restoreToUri(
        resolver: ContentResolver,
        uri: Uri,
        snapshot: GpsSnapshot,
        cacheDir: File,
    ): GeoEditWriteResult = restoreToDescriptor(originalOpener(resolver, uri), snapshot, cacheDir)

    private fun originalOpener(resolver: ContentResolver, uri: Uri): (String) -> ParcelFileDescriptor? = { mode ->
        if (mode == "r") {
            val source = try { MediaStore.setRequireOriginal(uri) } catch (_: UnsupportedOperationException) { uri }
            resolver.openFileDescriptor(source, mode)
        } else {
            resolver.openFileDescriptor(uri, mode)
        }
    }

    internal suspend fun applyToDescriptor(
        open: (String) -> ParcelFileDescriptor?,
        coordinate: GeoCoordinate?,
        cacheDir: File,
    ): GeoEditWriteResult = rewrite(open, cacheDir,
        transform = { file -> apply(file, coordinate) },
        verify = { file, _ ->
            val after = read(file)
            if (coordinate == null) after.isEmpty else after.coordinate?.let {
                abs(it.latitude - coordinate.latitude) < TOLERANCE_DEGREES && abs(it.longitude - coordinate.longitude) < TOLERANCE_DEGREES
            } == true
        },
    )

    internal suspend fun restoreToDescriptor(
        open: (String) -> ParcelFileDescriptor?,
        snapshot: GpsSnapshot,
        cacheDir: File,
    ): GeoEditWriteResult = rewrite(open, cacheDir,
        transform = { file -> restore(file, snapshot) },
        verify = { file, _ -> read(file) == snapshot },
    )

    private suspend fun rewrite(
        open: (String) -> ParcelFileDescriptor?,
        cacheDir: File,
        transform: (File) -> GpsSnapshot,
        verify: (File, GpsSnapshot) -> Boolean,
    ): GeoEditWriteResult = when (val result = SafeExifRewrite.rewrite(open, cacheDir, "geo-edit", transform, verify)) {
        is SafeRewriteResult.Written -> GeoEditWriteResult.Written(result.original)
        is SafeRewriteResult.Failed -> GeoEditWriteResult.Failed(
            when (result.reason) {
                SafeRewriteFailure.UnsupportedFormat -> GeoEditFailReason.UnsupportedFormat
                SafeRewriteFailure.ReadOnly -> GeoEditFailReason.ReadOnly
                SafeRewriteFailure.IoError -> GeoEditFailReason.IoError
            },
            result.cause,
        )
    }
}
