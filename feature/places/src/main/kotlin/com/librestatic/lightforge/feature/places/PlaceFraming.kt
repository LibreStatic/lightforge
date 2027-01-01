package com.librestatic.lightforge.feature.places

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Closest zoom used when the pins are one spot or a few streets apart: a city, not a rooftop. */
private const val SinglePlaceZoom = 10.0

/** Share of the map left empty around the outermost pins. */
private const val FramePadding = 1.3

/** Width and height in dp the fit assumes for the visible map; a phone-sized window. */
private const val FrameWidthDp = 360.0
private const val FrameHeightDp = 300.0

/** MapLibre draws the world in a 512 dp square at zoom 0. */
private const val WorldDp = 512.0

/** Side of the squares the photos are counted in when they do not fit on screen together. */
private const val CellDegrees = 5.0

private fun log2(value: Double) = ln(value) / ln(2.0)

/**
 * The camera that shows every photo pin in [points] (latitude to longitude) inside [mapBounds], padded and
 * clamped to [minZoom]..[maxZoom]; one spot gets a city zoom. Null when no point falls on the map.
 * When the pins are too far apart to be on screen together, it shows the part with most of them.
 * Pure: the caller passes the pins of all located photos, not only the ones loaded for the visible area.
 */
internal fun framePins(
    points: List<Pair<Double, Double>>,
    mapBounds: PlaceBounds,
    minZoom: Double,
    maxZoom: Double,
): OfflineMapCamera? {
    val inside =
        points.filter { (lat, lon) ->
            lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0 &&
                lat in mapBounds.south..mapBounds.north &&
                (if (mapBounds.west <= mapBounds.east) lon in mapBounds.west..mapBounds.east
                else lon >= mapBounds.west || lon <= mapBounds.east)
        }
    if (inside.isEmpty()) return null
    val screens = 2.0.pow(minZoom) * WorldDp
    return frame(mostTogether(inside, 180.0 * FrameHeightDp / screens, 360.0 * FrameWidthDp / screens), minZoom, maxZoom)
}

/** All of [points] if they fit in a window of [height] by [width] degrees; otherwise the window with most of them. */
private fun mostTogether(points: List<Pair<Double, Double>>, height: Double, width: Double): List<Pair<Double, Double>> {
    if (points.maxOf { it.first } - points.minOf { it.first } <= height &&
        points.maxOf { it.second } - points.minOf { it.second } <= width) return points
    val cells = points.groupingBy { floor(it.first / CellDegrees) to floor(it.second / CellDegrees) }.eachCount()
    // The half cell that is given up keeps every photo of the cells counted inside the window.
    val up = ((height / 2 / CellDegrees) - 0.5).coerceAtLeast(0.0)
    val across = ((width / 2 / CellDegrees) - 0.5).coerceAtLeast(0.0)
    val (centre, _) = cells.keys
        .map { cell -> cell to cells.entries.sumOf { (other, count) ->
            if (abs(other.first - cell.first) <= up && abs(other.second - cell.second) <= across) count else 0
        } }
        .maxBy { it.second }
    return points.filter { (lat, lon) ->
        abs(floor(lat / CellDegrees) - centre.first) <= up && abs(floor(lon / CellDegrees) - centre.second) <= across
    }
}

private fun frame(inside: List<Pair<Double, Double>>, minZoom: Double, maxZoom: Double): OfflineMapCamera {
    val south = inside.minOf { it.first }
    val north = inside.maxOf { it.first }
    val west = inside.minOf { it.second }
    val east = inside.maxOf { it.second }
    val latSpan = max(north - south, 1e-6) * FramePadding
    val lonSpan = max(east - west, 1e-6) * FramePadding
    val fit =
        min(
            log2(360.0 / lonSpan * FrameWidthDp / WorldDp),
            log2(180.0 / latSpan * FrameHeightDp / WorldDp),
        )
    val zoom = min(fit, SinglePlaceZoom).coerceIn(minZoom, max(minZoom, maxZoom))
    return OfflineMapCamera((south + north) / 2, (west + east) / 2, zoom)
}
