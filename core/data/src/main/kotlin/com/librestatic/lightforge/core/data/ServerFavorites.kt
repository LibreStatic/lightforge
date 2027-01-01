package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.MediaSearchPage
import com.librestatic.lightforge.core.search.ParsedSearchQuery
import com.librestatic.lightforge.core.search.SearchRankingDebug
import com.librestatic.lightforge.core.search.SearchResultCursor

/**
 * Whether [parsed] asks for the favourites, or the ones of a kind or of some dates, and for nothing else. Of the photos
 * of servers the app only knows that much.
 */
fun asksForFavorites(parsed: ParsedSearchQuery): Boolean =
    parsed.favoriteOnly &&
        parsed.copy(favoriteOnly = false, kind = null, fromMillisInclusive = null, toMillisExclusive = null, dateChip = null).isEmpty

/** Puts the favourites of servers among the ones of the device that [device] gives, newest first as they come. */
class ServerFavoritesCursor(private val device: SearchResultCursor, favorites: List<MediaSearchHit>) : SearchResultCursor {
    private val waiting = ArrayDeque(favorites.sortedByDescending { it.timelineSortMillis })

    override suspend fun nextPage(): MediaSearchPage {
        val page = device.nextPage()
        val last = page.hits.lastOrNull()?.timelineSortMillis
        val now = mutableListOf<MediaSearchHit>()
        while (waiting.isNotEmpty() && (page.isTerminal || (last != null && waiting.first().timelineSortMillis >= last))) now += waiting.removeFirst()
        if (now.isEmpty()) return page
        // Stable: what the device gave keeps its order.
        return page.copy(hits = mergeByDate(page.hits, now))
    }

    private fun mergeByDate(first: List<MediaSearchHit>, second: List<MediaSearchHit>) = buildList {
        var next = 0
        for (hit in first) {
            while (next < second.size && second[next].timelineSortMillis > hit.timelineSortMillis) add(second[next++])
            add(hit)
        }
        while (next < second.size) add(second[next++])
    }

    override fun close() = device.close()
}

/** The favourites of servers that [parsed], for which [asksForFavorites] is true, wants. */
suspend fun ServerItemsRepository.favoriteHits(parsed: ParsedSearchQuery): List<MediaSearchHit> =
    favorites()
        .filter { item ->
            val kind = if (item.mediaType == 3) MediaKind.Video else MediaKind.Image
            (parsed.kind == null || parsed.kind == kind) &&
                (parsed.fromMillisInclusive?.let { item.timelineSortMillis >= it } ?: true) &&
                (parsed.toMillisExclusive?.let { item.timelineSortMillis < it } ?: true)
        }
        .map { it.toTimelineMedia() }
        .map {
            MediaSearchHit(
                key = MediaKey(it.key.volumeName, it.key.mediaStoreId),
                kind = it.kind,
                displayName = it.displayName,
                timelineSortMillis = it.timelineSortMillis,
                generationModified = it.generationModified,
                favorite = true,
                debug = SearchRankingDebug(parsed.original, "server", 0.0, emptyList()),
                durationMillis = it.durationMillis,
                width = it.width,
                height = it.height,
            )
        }
