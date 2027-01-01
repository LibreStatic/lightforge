package com.librestatic.lightforge.feature.places

import com.librestatic.lightforge.core.search.MaxPlaceSuggestions
import com.librestatic.lightforge.core.search.PlaceSuggestion
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.floor

/** A named group of geotagged photos: one row of the "Places in your photos" list. */
data class NamedPlace(
    /** Stable across reloads, so an expanded row stays expanded when the photo list refreshes. */
    val id: String,
    /** City name, country name, or formatted coordinates when no catalogued city is near. */
    val name: String,
    /** Country of a city row; null when [name] already is the country or only coordinates. */
    val region: String?,
    val latitude: Double,
    val longitude: Double,
    /** Map zoom that frames this place. */
    val zoom: Double,
    /** Newest first. */
    val photos: List<PlacePhoto>,
    /** [name] and [region] in English, whatever language they are shown in; a search may use either. */
    val englishName: String = name,
    val englishRegion: String? = region,
) {
    /** Whether [text] is the name or the country of this place, as shown or in English. Case and accents do not matter. */
    internal fun isCalled(text: String): Boolean {
        val wanted = OfflineGazetteer.foldForSearch(text.trim())
        return wanted.isNotEmpty() &&
            listOfNotNull(name, region, englishName, englishRegion).any { OfflineGazetteer.foldForSearch(it) == wanted }
    }
}

suspend fun PlacesSource.namedPlaces(
    year: Int?,
    gazetteer: OfflineGazetteer,
    nearTemplate: String,
    names: PlaceNames,
): List<NamedPlace> {
    val page = query(PlaceBounds.World, year, 2000)
    return withContext(Dispatchers.Default) { namePlaces(page.photos, gazetteer::reverseGeocode, nearTemplate, names) }
}

fun List<NamedPlace>.toPlaceSuggestions(): List<PlaceSuggestion> =
    take(MaxPlaceSuggestions).map { PlaceSuggestion(it.name, it.latitude, it.longitude, it.zoom, it.photos.size.toLong()) }

/** Photos are clustered into cells this wide before the gazetteer is asked, so 2000 photos cost a few lookups. */
private const val CellDegrees = 0.1

/** Same radii the Search place suggestions use, so a suggestion label always matches a row. */
private const val CityMaxDistanceKm = 25.0
private const val CountryMaxDistanceKm = 500.0
private const val CityZoom = 10.0
private const val CountryZoom = 5.0
private const val CoordinatesZoom = 12.0

/**
 * Groups [photos] by the nearest catalogued city (within 25 km), then by country (within 500 km),
 * and otherwise by their ~0.1 degree cell named with its coordinates. Most photos first.
 * [nearTemplate] (a "Near %1\$s" format) turns the closest city into a name for cells beyond every radius; without it, or without any
 * city, the name is the coordinates. Photos with unusable coordinates are skipped. Pure: [resolve] is the offline reverse geocoder.
 * [names] only changes what is shown: the row ids are built from the English names in every language.
 */
internal fun namePlaces(
    photos: List<PlacePhoto>,
    resolve: (latitude: Double, longitude: Double) -> OfflineGazetteer.ReverseGeocodeResult?,
    nearTemplate: String? = null,
    names: PlaceNames = PlaceNames.English,
): List<NamedPlace> {
    val usable =
        photos.filter {
            it.latitude.isFinite() &&
                it.longitude.isFinite() &&
                it.latitude in -90.0..90.0 &&
                it.longitude in -180.0..180.0
        }
    val cells =
        usable.groupBy {
            floor((it.latitude + 90.0) / CellDegrees).toLong() to
                floor((it.longitude + 180.0) / CellDegrees).toLong()
        }
    class Bucket(
        val id: String,
        val name: String,
        val region: String?,
        val latitude: Double?,
        val longitude: Double?,
        val zoom: Double,
        val englishName: String = name,
        val englishRegion: String? = region,
    ) {
        val photos = mutableListOf<PlacePhoto>()
    }
    val buckets = linkedMapOf<String, Bucket>()
    for ((cell, members) in cells) {
        val lat = members.map { it.latitude }.average()
        val lon = members.map { it.longitude }.average()
        val found = resolve(lat, lon)
        val bucket =
            when {
                found != null && found.distanceKm <= CityMaxDistanceKm ->
                    buckets.getOrPut("city:${found.city.name}|${found.city.country}") {
                        Bucket(
                            "city:${found.city.name}|${found.city.country}",
                            names.city(found.city),
                            names.country(found.city),
                            found.city.lat,
                            found.city.lon,
                            CityZoom,
                            englishName = found.city.name,
                            englishRegion = found.city.country,
                        )
                    }
                found != null && found.distanceKm <= CountryMaxDistanceKm ->
                    buckets.getOrPut("country:${found.city.country}") {
                        Bucket(
                            "country:${found.city.country}",
                            names.country(found.city),
                            null,
                            null,
                            null,
                            CountryZoom,
                            englishName = found.city.country,
                        )
                    }
                else ->
                    buckets.getOrPut("cell:${cell.first}:${cell.second}") {
                        Bucket(
                            "cell:${cell.first}:${cell.second}",
                            // Like Details: far from every catalogued city, still say which one is nearest.
                            if (found != null && nearTemplate != null) String.format(Locale.ROOT, nearTemplate, names.city(found.city)) else formatCoordinates(lat, lon),
                            null,
                            null,
                            null,
                            CoordinatesZoom,
                        )
                    }
            }
        bucket.photos += members
    }
    return buckets.values
        .map { bucket ->
            NamedPlace(
                id = bucket.id,
                name = bucket.name,
                region = bucket.region,
                latitude = bucket.latitude ?: bucket.photos.map { it.latitude }.average(),
                longitude = bucket.longitude ?: bucket.photos.map { it.longitude }.average(),
                zoom = bucket.zoom,
                photos =
                    bucket.photos.sortedWith(
                        compareByDescending<PlacePhoto> { it.timelineSortMillis }
                            .thenBy { it.key.toString() }
                    ),
                englishName = bucket.englishName,
                englishRegion = bucket.englishRegion,
            )
        }
        .sortedWith(compareByDescending<NamedPlace> { it.photos.size }.thenBy { it.name })
}

/** "34.60° S, 58.38° W"; independent of the device locale so the name is stable. */
internal fun formatCoordinates(latitude: Double, longitude: Double): String =
    String.format(
        Locale.ROOT,
        "%.2f° %s, %.2f° %s",
        abs(latitude),
        if (latitude < 0) "S" else "N",
        abs(longitude),
        if (longitude < 0) "W" else "E",
    )
