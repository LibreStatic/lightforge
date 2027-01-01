package com.librestatic.lightforge.core.search

/** A named person cluster; tapping it searches `person:<id>`. */
data class PersonSuggestion(val id: String, val name: String, val count: Int) {
    val query: String get() = personScopeToken(id)
}

/** A place with photos: opens Places centred on [latitude]/[longitude] at [zoom]. */
data class PlaceSuggestion(
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val count: Long,
)

enum class TypeSuggestionKind { Screenshots, Selfies, Videos, Camera, Raw, Documents }

/**
 * A content type that exists in the library. [query] overrides the localized label as the search
 * text (Selfies and RAW are `type:` filters); null means "search the label".
 */
data class TypeSuggestion(val kind: TypeSuggestionKind, val count: Long, val query: String? = null)

/** Suggestions drawn from the local indexes. A group is empty when its index has nothing to offer. */
data class SearchSuggestions(
    val people: List<PersonSuggestion> = emptyList(),
    val places: List<PlaceSuggestion> = emptyList(),
    val types: List<TypeSuggestion> = emptyList(),
) {
    val isEmpty: Boolean get() = people.isEmpty() && places.isEmpty() && types.isEmpty()

    /** A previous result may still be cached when location access changes. */
    fun forLocationAccess(allowed: Boolean): SearchSuggestions =
        if (allowed || places.isEmpty()) this else copy(places = emptyList())

    companion object {
        val Empty = SearchSuggestions()
    }
}

fun personScopeToken(clusterId: String): String = "person:$clusterId"

private val OpaqueClusterId = Regex("[a-z0-9_-]{1,100}")
const val MaxPeopleSuggestions = 8
const val MaxPlaceSuggestions = 6

/** A person cluster as stored: unnamed clusters are not suggested. */
data class PersonCandidate(val id: String, val displayName: String?, val count: Int)

/** Named, searchable clusters only, most photos first. */
fun namedPeople(candidates: List<PersonCandidate>, limit: Int = MaxPeopleSuggestions): List<PersonSuggestion> =
    candidates.asSequence()
        .filter { it.count > 0 && it.id.lowercase().matches(OpaqueClusterId) }
        .mapNotNull { candidate ->
            candidate.displayName?.trim()?.takeIf(String::isNotEmpty)
                ?.let { PersonSuggestion(candidate.id.lowercase(), it, candidate.count) }
        }
        .sortedByDescending { it.count }
        .take(limit)
        .toList()

/** Raw counts per content type. Selfies and RAW are counted by the same rule their `type:` token filters by. */
data class TypeCounts(
    val screenshots: Long = 0,
    val selfies: Long = 0,
    val videos: Long = 0,
    val camera: Long = 0,
    val raw: Long = 0,
    val documents: Long = 0,
)

/** Types with something in the library, in a stable order; empty types are hidden. */
fun typeSuggestions(counts: TypeCounts): List<TypeSuggestion> = buildList {
    if (counts.screenshots > 0) add(TypeSuggestion(TypeSuggestionKind.Screenshots, counts.screenshots))
    if (counts.selfies > 0) add(TypeSuggestion(TypeSuggestionKind.Selfies, counts.selfies, "type:selfie"))
    if (counts.videos > 0) add(TypeSuggestion(TypeSuggestionKind.Videos, counts.videos))
    if (counts.camera > 0) add(TypeSuggestion(TypeSuggestionKind.Camera, counts.camera))
    if (counts.raw > 0) add(TypeSuggestion(TypeSuggestionKind.Raw, counts.raw, "type:raw"))
    if (counts.documents > 0) add(TypeSuggestion(TypeSuggestionKind.Documents, counts.documents))
}

/** Geotagged media of one ~0.1 degree cell. */
data class PlaceCell(val latitude: Double, val longitude: Double, val count: Long)

/** The nearest known place of a coordinate, as an offline gazetteer reports it. */
data class ResolvedPlace(
    val city: String,
    val country: String,
    val latitude: Double,
    val longitude: Double,
    val distanceKm: Double,
)

const val CityMaxDistanceKm = 25.0
const val CountryMaxDistanceKm = 500.0
const val CityZoom = 10.0
const val CountryZoom = 5.0

/**
 * Groups cells by the city they fall in; cells far from any catalogued city fall back to the
 * country of the nearest one, and cells farther still are dropped (no label is better than a wrong
 * one). Most photos first, at most [limit] places.
 */
fun aggregatePlaces(
    cells: List<PlaceCell>,
    resolve: (latitude: Double, longitude: Double) -> ResolvedPlace?,
    limit: Int = MaxPlaceSuggestions,
): List<PlaceSuggestion> {
    class Bucket(val label: String, val latitude: Double, val longitude: Double, val zoom: Double) {
        var count = 0L
        var weightedLat = 0.0
        var weightedLon = 0.0
    }
    val buckets = linkedMapOf<String, Bucket>()
    for (cell in cells) {
        if (cell.count <= 0) continue
        val place = resolve(cell.latitude, cell.longitude) ?: continue
        val bucket = when {
            place.distanceKm <= CityMaxDistanceKm ->
                buckets.getOrPut("city:${place.city}|${place.country}") {
                    Bucket(place.city, place.latitude, place.longitude, CityZoom)
                }
            place.distanceKm <= CountryMaxDistanceKm ->
                buckets.getOrPut("country:${place.country}") {
                    Bucket(place.country, place.latitude, place.longitude, CountryZoom)
                }
            else -> continue
        }
        bucket.count += cell.count
        bucket.weightedLat += cell.latitude * cell.count
        bucket.weightedLon += cell.longitude * cell.count
    }
    return buckets.values
        .sortedWith(compareByDescending<Bucket> { it.count }.thenBy { it.label })
        .take(limit)
        .map { bucket ->
            // A country has no single centre: use where its photos actually are.
            val country = bucket.zoom == CountryZoom
            PlaceSuggestion(
                label = bucket.label,
                latitude = if (country) bucket.weightedLat / bucket.count else bucket.latitude,
                longitude = if (country) bucket.weightedLon / bucket.count else bucket.longitude,
                zoom = bucket.zoom,
                count = bucket.count,
            )
        }
}
