package com.librestatic.lightforge.feature.places

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

// What the photo map works out from positions: which photos are in view, how they are laid out in rows, and where a
// point of the map falls on the screen. Nothing here touches Android views, so it is all covered by plain tests.

/** MapLibre draws the whole world in a square this wide at zoom 0. */
private const val WorldDp = 512.0
private const val MaxMercatorLatitude = 85.0511287

/** One line of the photo list under the map. */
internal sealed interface PlacesRow {
    val key: String

    data class Day(val date: LocalDate) : PlacesRow {
        override val key get() = "day-$date"
    }

    data class Photos(val photos: List<PlacePhoto>) : PlacesRow {
        override val key get() = "photos-${photos.first().key}"
    }
}

/** Photos inside [bounds] taken in [year] (all years when null), in the order they came. */
internal fun photosInArea(photos: List<PlacePhoto>, bounds: PlaceBounds, year: Int?, zone: ZoneId): List<PlacePhoto> =
    photos.filter { bounds.contains(it.latitude, it.longitude) && (year == null || it.day(zone).year == year) }

/** Years with located photos, newest first. */
internal fun placeYears(photos: List<PlacePhoto>, zone: ZoneId): List<Int> =
    photos.mapTo(sortedSetOf(compareByDescending { it })) { it.day(zone).year }.toList()

/** A title for each day followed by its photos, [columns] to a row. [photos] must be newest first. */
internal fun placesRows(photos: List<PlacePhoto>, columns: Int, zone: ZoneId): List<PlacesRow> = buildList {
    photos.groupBy { it.day(zone) }.forEach { (day, taken) ->
        add(PlacesRow.Day(day))
        taken.chunked(columns.coerceAtLeast(1)).forEach { add(PlacesRow.Photos(it)) }
    }
}

internal fun PlacePhoto.day(zone: ZoneId): LocalDate = Instant.ofEpochMilli(timelineSortMillis).atZone(zone).toLocalDate()

/** The photo closest to a tapped point, or null when none is within [reachDp] of it at [zoom]. */
internal fun nearestPhoto(
    photos: List<PlacePhoto>,
    latitude: Double,
    longitude: Double,
    zoom: Double,
    reachDp: Double,
): PlacePhoto? {
    val world = WorldDp * 2.0.pow(zoom)
    fun distance(photo: PlacePhoto): Double {
        val dx = kotlin.math.abs(mercatorX(photo.longitude) - mercatorX(longitude)).let { minOf(it, 1.0 - it) }
        return hypot(dx, mercatorY(photo.latitude) - mercatorY(latitude)) * world
    }
    return photos.minByOrNull(::distance)?.takeIf { distance(it) <= reachDp }
}

/**
 * The camera that shows [camera]'s point in the middle of the part of the map left free, when [topDp] of it are
 * under the buttons and [bottomDp] under the photo list.
 */
internal fun centredInFreeArea(camera: OfflineMapCamera, topDp: Double, bottomDp: Double): OfflineMapCamera {
    val shift = (bottomDp - topDp) / 2 / (WorldDp * 2.0.pow(camera.zoom))
    return camera.copy(latitude = latitudeOf((mercatorY(camera.latitude) + shift).coerceIn(0.0, 1.0)))
}

/** 0 at the 180th meridian west, 1 at the same line coming from the other side. */
private fun mercatorX(longitude: Double) = (longitude + 180.0) / 360.0

/** 0 at the north edge of the map, 1 at the south edge. */
private fun mercatorY(latitude: Double): Double {
    val radians = Math.toRadians(latitude.coerceIn(-MaxMercatorLatitude, MaxMercatorLatitude))
    return (1 - ln(tan(radians) + 1 / cos(radians)) / PI) / 2
}

private fun latitudeOf(mercatorY: Double) = Math.toDegrees(2 * atan(exp(PI * (1 - 2 * mercatorY))) - PI / 2)
