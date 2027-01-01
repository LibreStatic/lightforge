package com.librestatic.lightforge

import android.provider.MediaStore
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.ParsedSearchQuery
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchRankingDebug
import com.librestatic.lightforge.feature.places.OfflineGazetteer
import com.librestatic.lightforge.feature.places.PlaceNames
import com.librestatic.lightforge.feature.places.PlacePhoto
import com.librestatic.lightforge.feature.places.PlacesSource
import com.librestatic.lightforge.feature.places.photosTakenIn

/** Each hit is one row read, and the results show in one go: enough for a trip, bounded for a home town. */
private const val MaxPlaceHits = 500

/**
 * The photos taken in the city or country a search names, newest first; nothing for any other search.
 * The words left once filters such as a date are taken out also count, so "Tokyo 2023" works too, and the filters
 * apply before the cap: a trip years ago is found however many newer photos the place has.
 */
internal suspend fun placePhotoHits(
    parsed: ParsedSearchQuery,
    source: PlacesSource,
    gazetteer: OfflineGazetteer,
    names: PlaceNames,
    media: suspend (MediaKey) -> MediaItemEntity?,
): List<MediaSearchHit> {
    val raw = parsed.original.trim()
    val place = listOf(raw, parsed.normalizedTerms.joinToString(" ")).firstOrNull { gazetteer.hasPlaceCalled(it, names) } ?: return emptyList()
    return source.photosTakenIn(place, gazetteer, names, MaxPlaceHits, parsed::acceptsPlacePhoto).mapNotNull { photo ->
        media(photo.key)?.takeIf { it.isAccessible && !it.isTrashed }?.let { row ->
            MediaSearchHit(
                key = photo.key,
                kind = if (row.mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) MediaKind.Video else MediaKind.Image,
                displayName = row.displayName,
                timelineSortMillis = row.timelineSortMillis,
                generationModified = row.generationModified,
                favorite = row.isFavorite,
                debug = SearchRankingDebug(raw, "place", 1.0, listOf("location")),
                durationMillis = row.durationMillis,
                width = row.width,
                height = row.height,
                reasons = listOf(SearchMatchReason(SearchMatchReason.Kind.Place)),
            )
        }
    }
}

/** Whether [photo] passes the date, type, favorite and person filters. A place says nothing about who is in a photo. */
internal fun ParsedSearchQuery.acceptsPlacePhoto(photo: PlacePhoto): Boolean {
    val from = fromMillisInclusive
    val to = toMillisExclusive
    return personIds.isEmpty() && (kind == null || photo.kind == kind) && (!favoriteOnly || photo.isFavorite) &&
        (from == null || photo.timelineSortMillis >= from) && (to == null || photo.timelineSortMillis < to)
}

/** Adds [places] after these hits; a photo found both ways stays once and keeps both reasons. */
internal fun List<MediaSearchHit>.withPlaceHits(places: List<MediaSearchHit>): List<MediaSearchHit> {
    if (places.isEmpty()) return this
    val byKey = places.associateBy { it.key }
    val own = mapTo(HashSet()) { it.key }
    return map { hit ->
        byKey[hit.key]?.let { hit.copy(reasons = SearchMatchReason.merge(hit.reasons, it.reasons)) } ?: hit
    } + places.filter { it.key !in own }
}
