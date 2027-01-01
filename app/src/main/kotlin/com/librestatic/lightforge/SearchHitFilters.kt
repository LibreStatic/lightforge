package com.librestatic.lightforge

import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.ParsedSearchQuery

/**
 * Whether [hit] passes the date, type and favorite filters. The search index applies them itself; results that
 * come from elsewhere, such as a match by looks or a list of a person's photos, have to be checked here.
 */
internal fun ParsedSearchQuery.acceptsHit(hit: MediaSearchHit): Boolean {
    val from = fromMillisInclusive
    val to = toMillisExclusive
    return (kind == null || hit.kind == kind) && (!favoriteOnly || hit.favorite) &&
        (from == null || hit.timelineSortMillis >= from) && (to == null || hit.timelineSortMillis < to)
}

/**
 * The newest-first photos that show every person [parsed] names and pass its other filters. The search index holds
 * no people, so [photosOf] reads them from the library.
 */
internal suspend fun personSearchHits(
    parsed: ParsedSearchQuery,
    photosOf: suspend (String) -> List<MediaSearchHit>,
): List<MediaSearchHit> {
    var shared: List<MediaSearchHit>? = null
    for (id in parsed.personIds) {
        val photos = photosOf(id)
        val keys = photos.mapTo(HashSet()) { it.key }
        shared = shared?.filter { it.key in keys } ?: photos.distinctBy { it.key }
    }
    return shared.orEmpty().filter(parsed::acceptsHit).sortedByDescending { it.timelineSortMillis }
}
