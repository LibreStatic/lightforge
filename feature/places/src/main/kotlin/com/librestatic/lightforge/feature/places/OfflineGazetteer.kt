package com.librestatic.lightforge.feature.places

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Offline reverse geocoder using a bundled gazetteer dataset.
 * No online geocoder, no network — all lookups are local.
 * Location privacy: GPS coordinates are never sent off-device.
 *
 * Uses a simple nearest-neighbor search on a bundled city dataset.
 * For production scale (100k+ cities), an R-tree or geohash index would be used,
 * but for a bundled dataset of ~1k major cities, linear scan is fast enough.
 */
class OfflineGazetteer(private val cities: List<CityEntry>) {

    data class CityEntry(
        val name: String,
        val country: String,
        val countryCode: String,
        val admin1: String,
        val lat: Double,
        val lon: Double,
        val population: Long = 0,
    )

    data class ReverseGeocodeResult(
        val city: CityEntry,
        val distanceKm: Double,
    )

    /**
     * Finds the nearest city to the given coordinates.
     * Returns null if the dataset is empty.
     * Uses equirectangular approximation for speed (good for <100km distances).
     */
    fun reverseGeocode(lat: Double, lon: Double): ReverseGeocodeResult? {
        if (cities.isEmpty()) return null

        var bestCity = cities[0]
        var bestDistance = Double.MAX_VALUE

        for (city in cities) {
            val dist = equirectangularDistanceKm(lat, lon, city.lat, city.lon)
            if (dist < bestDistance) {
                bestDistance = dist
                bestCity = city
            }
        }

        return ReverseGeocodeResult(bestCity, bestDistance)
    }

    /**
     * Finds all cities within a radius (km) of the given coordinates.
     * Useful for showing nearby places.
     */
    fun findNearby(lat: Double, lon: Double, radiusKm: Double): List<ReverseGeocodeResult> {
        return cities
            .map { ReverseGeocodeResult(it, equirectangularDistanceKm(lat, lon, it.lat, it.lon)) }
            .filter { it.distanceKm <= radiusKm }
            .sortedBy { it.distanceKm }
    }

    private val folded: List<Pair<String, String>> =
        cities.map { foldForSearch(it.name) to foldForSearch(it.country) }

    /** Folded names in the last language asked for, so typing does not translate the whole list at every key. */
    @Volatile private var translated: Pair<PlaceNames, List<Pair<String, String>>>? = null

    private fun foldedIn(names: PlaceNames): List<Pair<String, String>> {
        translated?.let { (language, list) -> if (language == names) return list }
        return cities.map { foldForSearch(names.city(it)) to foldForSearch(names.country(it)) }
            .also { translated = names to it }
    }

    /** Whether a city or country in the list is called exactly [text], in the language of [names] or in English. */
    fun hasPlaceCalled(text: String, names: PlaceNames): Boolean {
        val wanted = foldForSearch(text.trim())
        return wanted.isNotEmpty() && (folded + foldedIn(names)).any { (city, country) -> city == wanted || country == wanted }
    }

    /** The cities called exactly [text] and the cities of the countries called so, in the language of [names] or in English. */
    internal fun placesCalled(text: String, names: PlaceNames): Pair<List<CityEntry>, List<CityEntry>> {
        val wanted = foldForSearch(text.trim())
        if (wanted.isEmpty()) return emptyList<CityEntry>() to emptyList()
        val shown = foldedIn(names)
        return cities.filterIndexed { i, _ -> folded[i].first == wanted || shown[i].first == wanted } to
            cities.filterIndexed { i, _ -> folded[i].second == wanted || shown[i].second == wanted }
    }

    /**
     * Case- and accent-insensitive search by city name, then country, both in the language of [names] and in
     * English. Ranked by name prefix, name substring, country prefix, country substring, then population
     * (largest first).
     */
    fun search(query: String, limit: Int = 8, names: PlaceNames = PlaceNames.English): List<CityEntry> {
        val q = foldForSearch(query).trim()
        if (q.isEmpty() || limit <= 0) return emptyList()
        val shown = foldedIn(names)
        return cities
            .indices
            .mapNotNull { i ->
                listOfNotNull(rank(folded[i], q), rank(shown[i], q)).minOrNull()?.let { it to cities[i] }
            }
            .sortedWith(compareBy<Pair<Int, CityEntry>> { it.first }.thenByDescending { it.second.population })
            .take(limit)
            .map { it.second }
    }

    private fun rank(place: Pair<String, String>, query: String): Int? {
        val (name, country) = place
        return when {
            name.startsWith(query) -> 0
            name.contains(query) -> 1
            country.startsWith(query) -> 2
            country.contains(query) -> 3
            else -> null
        }
    }

    companion object {
        private val Marks = Regex("\\p{M}+")

        internal fun foldForSearch(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFD).replace(Marks, "").lowercase()

        private const val EARTH_RADIUS_KM = 6371.0

        /**
         * Equirectangular approximation distance.
         * Fast and accurate enough for distances < 100km.
         * For longer distances, haversine would be more accurate.
         */
        fun equirectangularDistanceKm(
            lat1: Double, lon1: Double,
            lat2: Double, lon2: Double,
        ): Double {
            val lat1Rad = Math.toRadians(lat1)
            val lat2Rad = Math.toRadians(lat2)
            val lon1Rad = Math.toRadians(lon1)
            val lon2Rad = Math.toRadians(lon2)

            val x = (lon2Rad - lon1Rad) * Math.cos((lat1Rad + lat2Rad) / 2)
            val y = lat2Rad - lat1Rad
            return EARTH_RADIUS_KM * Math.sqrt(x * x + y * y)
        }

        /**
         * Haversine distance for more accurate long-distance calculations.
         */
        fun haversineDistanceKm(
            lat1: Double, lon1: Double,
            lat2: Double, lon2: Double,
        ): Double {
            val lat1Rad = Math.toRadians(lat1)
            val lat2Rad = Math.toRadians(lat2)
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)

            val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(lat1Rad) * Math.cos(lat2Rad) *
                Math.sin(dLon / 2) * Math.sin(dLon / 2)
            val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
            return EARTH_RADIUS_KM * c
        }
    }
}
