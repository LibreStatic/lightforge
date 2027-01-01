package com.librestatic.lightforge.feature.places

import kotlin.math.abs
import kotlin.math.cos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A little more than the radii of the Places list, for the cells its photos are averaged in. */
private const val CityReachKm = 45.0
private const val CountryReachKm = 520.0
private const val KmPerDegree = 110.0

/**
 * Photos taken in the city or country called [text], in the language of [names] or in English, newest first.
 * Uses the same grouping as the Places list, so both agree. One read is capped, so it reads one year at a time and
 * only around the place: thousands of photos taken at home cannot push a trip out. Stops at [limit] photos that
 * [accepts] lets through. Any other text returns at once without reading a photo.
 */
suspend fun PlacesSource.photosTakenIn(
    text: String,
    gazetteer: OfflineGazetteer,
    names: PlaceNames,
    limit: Int,
    accepts: (PlacePhoto) -> Boolean = { true },
): List<PlacePhoto> {
    val areas = gazetteer.areasCalled(text, names)
    if (areas.isEmpty()) return emptyList()
    val found = mutableListOf<PlacePhoto>()
    for (year in years().sortedDescending()) {
        val photos = areas.flatMap { query(it, year).photos }.distinctBy { it.key }
        found += withContext(Dispatchers.Default) {
            namePlaces(photos, gazetteer::reverseGeocode, names = names).filter { it.isCalled(text) }.flatMap { it.photos }
                .filter(accepts)
        }
        if (found.size >= limit) break
    }
    return found.sortedByDescending { it.timelineSortMillis }.take(limit)
}

/** One area around each city called [text], and one around the cities of each country called so. */
private fun OfflineGazetteer.areasCalled(text: String, names: PlaceNames): List<PlaceBounds> {
    val (cities, inCountries) = placesCalled(text, names)
    return cities.map { boundsAround(listOf(it), CityReachKm) } +
        inCountries.groupBy { it.countryCode }.values.map { boundsAround(it, CountryReachKm) }
}

internal fun boundsAround(cities: List<OfflineGazetteer.CityEntry>, km: Double): PlaceBounds {
    val tall = km / KmPerDegree
    val south = (cities.minOf { it.lat } - tall).coerceAtLeast(PlaceBounds.World.south)
    val north = (cities.maxOf { it.lat } + tall).coerceAtMost(PlaceBounds.World.north)
    val wide = tall / cos(Math.toRadians(maxOf(abs(south), abs(north))))
    val west = cities.minOf { it.lon } - wide
    val east = cities.maxOf { it.lon } + wide
    if (east - west >= 360.0) return PlaceBounds(-180.0, south, 180.0, north)
    // Past the 180th meridian the area goes on from the other side.
    return PlaceBounds(if (west < -180.0) west + 360.0 else west, south, if (east > 180.0) east - 360.0 else east, north)
}
