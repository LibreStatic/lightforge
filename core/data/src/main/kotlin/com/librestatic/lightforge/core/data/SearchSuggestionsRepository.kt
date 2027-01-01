package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.search.PersonSuggestion
import com.librestatic.lightforge.core.search.PlaceSuggestion
import com.librestatic.lightforge.core.search.SearchSuggestions
import com.librestatic.lightforge.core.search.TypeCounts
import com.librestatic.lightforge.core.search.typeSuggestions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext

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
     * [loadPlaces] supplies the Places screen rows; places are left out when [includePlaces] is false
     * (media location access revoked) so a revoked permission never leaks through suggestions.
     */
    @OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun suggestions(
        people: Flow<List<PersonSuggestion>>,
        includePlaces: Flow<Boolean>,
        loadPlaces: suspend () -> List<PlaceSuggestion>,
    ): Flow<SearchSuggestions> =
        combine(
            library.observeHighlightInvalidation(),
            places.observeInputs(),
            documents.count(),
            people,
            includePlaces,
        ) { _, _, _, namedPeople, withPlaces -> namedPeople to withPlaces }
            .debounce(RebuildDebounceMillis)
            .mapLatest { (namedPeople, withPlaces) ->
                withContext(Dispatchers.Default) { load(namedPeople, withPlaces, loadPlaces) }
            }

    private suspend fun load(
        people: List<PersonSuggestion>,
        withPlaces: Boolean,
        loadPlaces: suspend () -> List<PlaceSuggestion>,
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
        return SearchSuggestions(
            people = people,
            places = if (withPlaces) loadPlaces() else emptyList(),
            types = typeSuggestions(
                TypeCounts(
                    screenshots = counts.screenshots,
                    // Same rule as the `type:selfie` filter: every selfie folder.
                    selfies = selfieFolders.sumOf { it.itemCount },
                    videos = counts.videos,
                    camera = counts.camera,
                    raw = raw,
                    documents = documents.count().first(),
                ),
            ),
        )
    }
}
