package com.librestatic.lightforge.core.model

import kotlin.math.abs
import kotlin.math.roundToLong

/** A WGS84 position in decimal degrees. */
data class GeoCoordinate(val latitude: Double, val longitude: Double) {
    init {
        require(latitude.isFinite() && latitude in -90.0..90.0) { "Latitude must be within -90..90" }
        require(longitude.isFinite() && longitude in -180.0..180.0) { "Longitude must be within -180..180" }
    }
}

/** A coordinate in the form ExifInterface stores it: rational strings plus hemisphere references. */
data class ExifGpsValue(
    val latitude: String,
    val latitudeRef: String,
    val longitude: String,
    val longitudeRef: String,
)

/** Conversion between decimal degrees and EXIF GPS rationals ("d/1,m/1,s_milli/1000"). */
object ExifGps {
    private const val MILLI_ARC_SECONDS_PER_DEGREE = 3_600_000L
    private const val MILLI_ARC_SECONDS_PER_MINUTE = 60_000L

    fun toExif(coordinate: GeoCoordinate): ExifGpsValue = ExifGpsValue(
        latitude = rationals(coordinate.latitude),
        latitudeRef = if (coordinate.latitude < 0.0) "S" else "N",
        longitude = rationals(coordinate.longitude),
        longitudeRef = if (coordinate.longitude < 0.0) "W" else "E",
    )

    /** Degrees, minutes and milli-arc-seconds as integers, so rounding carries (59.9996" -> next minute) by construction. */
    private fun rationals(value: Double): String {
        val total = (abs(value) * MILLI_ARC_SECONDS_PER_DEGREE).roundToLong()
        val degrees = total / MILLI_ARC_SECONDS_PER_DEGREE
        val rest = total % MILLI_ARC_SECONDS_PER_DEGREE
        val minutes = rest / MILLI_ARC_SECONDS_PER_MINUTE
        val seconds = rest % MILLI_ARC_SECONDS_PER_MINUTE
        return "$degrees/1,$minutes/1,$seconds/1000"
    }

    /** Null when either part is missing or malformed, or the result is outside -90..90. */
    fun parseLatitude(value: String?, ref: String?): Double? = parse(value, ref, positive = "N", negative = "S", limit = 90.0)

    /** Null when either part is missing or malformed, or the result is outside -180..180. */
    fun parseLongitude(value: String?, ref: String?): Double? = parse(value, ref, positive = "E", negative = "W", limit = 180.0)

    /** Null unless both axes parse. */
    fun fromExif(value: ExifGpsValue): GeoCoordinate? = fromExif(value.latitude, value.latitudeRef, value.longitude, value.longitudeRef)

    fun fromExif(latitude: String?, latitudeRef: String?, longitude: String?, longitudeRef: String?): GeoCoordinate? {
        val lat = parseLatitude(latitude, latitudeRef) ?: return null
        val lon = parseLongitude(longitude, longitudeRef) ?: return null
        return GeoCoordinate(lat, lon)
    }

    private fun parse(value: String?, ref: String?, positive: String, negative: String, limit: Double): Double? {
        val sign = when (ref?.trim()?.uppercase()) {
            positive -> 1.0
            negative -> -1.0
            else -> return null
        }
        val parts = value?.split(',')?.map { it.trim() } ?: return null
        if (parts.size != 3) return null
        val d = rational(parts[0]) ?: return null
        val m = rational(parts[1]) ?: return null
        val s = rational(parts[2]) ?: return null
        if (d < 0 || m < 0 || s < 0) return null
        val degrees = d + m / 60.0 + s / 3600.0
        if (!degrees.isFinite() || degrees > limit) return null
        return sign * degrees
    }

    /** "a/b" or a plain decimal; null for a zero denominator or garbage. */
    private fun rational(text: String): Double? {
        val slash = text.indexOf('/')
        if (slash < 0) return text.toDoubleOrNull()?.takeIf { it.isFinite() }
        val numerator = text.substring(0, slash).trim().toDoubleOrNull() ?: return null
        val denominator = text.substring(slash + 1).trim().toDoubleOrNull() ?: return null
        if (denominator == 0.0) return null
        return (numerator / denominator).takeIf { it.isFinite() }
    }
}
