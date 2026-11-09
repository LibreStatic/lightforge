package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.search.PersonSuggestion
import com.librestatic.lightforge.core.search.PlaceCell
import com.librestatic.lightforge.core.search.ResolvedPlace
import com.librestatic.lightforge.core.search.SearchSuggestions
import com.librestatic.lightforge.core.search.TypeCounts
import com.librestatic.lightforge.core.search.aggregatePlaces
import com.librestatic.lightforge.core.search.typeSuggestions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext

private const val MaxPlaceCells = 400
private const val RebuildDebounceMillis = 750L

/**
 * Suggestions for the Search tab's initial state, built from local indexes only: library counts,
 * geotagged media and the people supplied by the caller (the people repository lives in a module
 * this one cannot see). Rebuilt whenever one of those indexes changes, never on every recomposition.
 */
class SearchSuggestionsRepository(database: GalleryDatabase) {
    private val library = database.libraryDao()
    private val places = database.placesDao()
    private val documents = database.documentDao()

    /**
     * [people] is already filtered and ordered ([com.librestatic.lightforge.core.search.namedPeople]).
     * [resolvePlace] is the offline gazetteer; places are left out when [includePlaces] is false
     * (media location access revoked) so a revoked permission never leaks through suggestions.
     */
    @OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun suggestions(
        people: Flow<List<PersonSuggestion>>,
        includePlaces: Flow<Boolean>,
        resolvePlace: (latitude: Double, longitude: Double) -> ResolvedPlace?,
    ): Flow<SearchSuggestions> =
        combine(
            library.observeHighlightInvalidation(),
            places.observeInputs(),
            documents.count(),
            people,
            includePlaces,
        ) { _, _, _, namedPeople, withPlaces -> namedPeople to withPlaces }
            .distinctUntilChanged()
            .debounce(RebuildDebounceMillis)
            .mapLatest { (namedPeople, withPlaces) ->
                // Geocoding scans the gazetteer per cell: keep it, and the counts, off the main thread.
                withContext(Dispatchers.Default) { load(namedPeople, withPlaces, resolvePlace) }
            }

    private suspend fun load(
        people: List<PersonSuggestion>,
        withPlaces: Boolean,
        resolvePlace: (Double, Double) -> ResolvedPlace?,
    ): SearchSuggestions {
        val counts = library.searchTypeCounts()
        val selfieFolders = library.selfieFolders()
        val raw = library.rawSelectionCount(
            SimpleSQLiteQuery(
                "SELECT COUNT(*) FROM media_items m WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0 " +
                    "AND ${rawPredicate("m")} AND NOT EXISTS (SELECT 1 FROM archived_media a " +
                    "WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId)",
            ),
        )
        val cells = if (withPlaces) places.placeCells(MaxPlaceCells) else emptyList()
        return SearchSuggestions(
            people = people,
            places = aggregatePlaces(cells.map { PlaceCell(it.latitude, it.longitude, it.itemCount) }, resolvePlace),
            types = typeSuggestions(
                TypeCounts(
                    screenshots = counts.screenshots,
                    // The chip scopes the search to one folder, so it counts that folder only.
                    selfies = selfieFolders.firstOrNull()?.itemCount ?: 0,
                    selfieFolder = selfieFolders.firstOrNull()?.relativePath,
                    videos = counts.videos,
                    camera = counts.camera,
                    raw = raw,
                    documents = documents.count().first(),
                ),
            ),
        )
    }
}
