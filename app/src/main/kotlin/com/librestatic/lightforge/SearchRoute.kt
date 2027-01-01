package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.librestatic.lightforge.core.ml.LocalAnalysisFeature
import com.librestatic.lightforge.core.ml.PetCollectionSummary
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.preferences.GallerySettings
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.PlaceSuggestion
import com.librestatic.lightforge.core.search.SearchConcept
import com.librestatic.lightforge.core.search.SearchVocabulary
import com.librestatic.lightforge.core.selection.SelectionReducer
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.search.SearchContent
import com.librestatic.lightforge.feature.search.SearchPetStatus
import com.librestatic.lightforge.feature.search.SearchSelection
import com.librestatic.lightforge.feature.search.SearchedPet
import com.librestatic.lightforge.feature.search.petCheckOf

/** The Search tab wired to the app: query, results, selection and the pet status. */
@Composable
internal fun SearchRoute(
    viewModel: GalleryViewModel,
    gallerySettings: GallerySettings,
    thumbnails: ThumbnailLoader?,
    onOpenPlace: (PlaceSuggestion) -> Unit,
    onOpenPlaces: () -> Unit,
    onOpenDocuments: () -> Unit,
    onVoiceSearch: () -> Unit,
    onOpenHit: (MediaSearchHit) -> Unit,
) {
    val search by viewModel.search.collectAsState()
    val searchIndexReady by viewModel.searchIndexReady.collectAsState()
    val archivedKeys by viewModel.archivedMediaKeys.collectAsState()
    val searchSuggestions by viewModel.searchSuggestions.collectAsState()
    val switches by viewModel.localAnalysisSwitches.collectAsState()
    val selection by viewModel.selection.collectAsState()
    val selectionCount by viewModel.selectionCount.collectAsState()
    val searchHistory = rememberSearchHistory(gallerySettings, viewModel::updateGallerySettings)
    val pets by viewModel.petSummary.collectAsState()
    val noResults = search.terminal && !search.loading && !search.error && search.hits.isEmpty()
    // The first dog or cat found while its search says "none yet" appears without typing the search again.
    val petFound = searchedPetOf(search)?.let { pets.countOf(it) > 0 } == true
    LaunchedEffect(search.query, petFound) { if (petFound && noResults) viewModel.refreshSearch() }
    SearchContent(
        suggestions = searchSuggestions,
        onSuggestionSearch = { suggestion ->
            viewModel.setSearchQuery(suggestion)
            viewModel.search(suggestion)
        },
        onOpenPlace = onOpenPlace,
        dateChipFor = viewModel::searchDateChip,
        recentSearches = searchHistory.items,
        onRecentSearch = { recent ->
            viewModel.setSearchQuery(recent)
            searchHistory.record(recent)
            viewModel.search(recent)
        },
        onRemoveRecent = searchHistory::remove,
        onClearRecents = searchHistory::clear,
        saveHistory = searchHistory.saving,
        onToggleSaveHistory = searchHistory::toggleSaving,
        query = search.query,
        hits = search.hits,
        loading = search.loading,
        terminal = search.terminal,
        partialIndex = !searchIndexReady,
        onRetry = viewModel::refreshSearch,
        error = search.error,
        semanticUnavailable = search.semanticUnavailable,
        detectedContentEnabled = switches.isActive(LocalAnalysisFeature.Content),
        thumbnailLoader = thumbnails,
        petStatus = if (noResults) rememberSearchPetStatus(viewModel, searchedPetOf(search)) else null,
        onCheckPhotosForPets = viewModel::enablePetCollections,
        selection = SearchSelection(
            active = selectionCount > 0,
            isSelected = { hit -> SelectionReducer.isSelected(selection, hit.key) },
            onChange = { hit, selected -> viewModel.setMediaSelected(hit.toTimelineMedia(), selected) },
        ),
        onOpenPlaces = onOpenPlaces,
        onQueryChange = viewModel::setSearchQuery,
        onSearch = {
            searchHistory.record(search.query)
            viewModel.search()
        },
        onVoiceSearch = onVoiceSearch,
        onPresetSearch = { preset ->
            if (SearchVocabulary.resolve(preset) == SearchConcept.Document) onOpenDocuments()
            else viewModel.search(preset)
        },
        onLoadMore = viewModel::loadMoreSearch,
        onHit = onOpenHit,
        // Enable = master + photo content and text only; people stays a separate opt-in.
        onEnableDetectedContent = { viewModel.setContentAnalysisEnabled(true) },
        onPauseDetectedContent = { viewModel.setAllLocalAnalysisEnabled(false) },
        peopleAnalysisEnabled = switches.isActive(LocalAnalysisFeature.People),
        onEnablePeopleAnalysis = { viewModel.setPeopleAnalysisEnabled(true) },
        onDeleteDetectedContent = viewModel::deleteAllLocalAnalysisData,
        isArchived = { hit -> "${hit.key.volumeName}:${hit.key.mediaStoreId}" in archivedKeys },
    )
}

private fun searchedPetOf(search: GallerySearchUiState): SearchedPet? =
    searchedPetOf(search.query, if (search.petCollectionOnly) null else java.util.Locale.getDefault().language)

/**
 * The pet a query asks for; null for any other query. With a [language], words that mean the animal only in
 * another one do not count, as in the search itself.
 */
internal fun searchedPetOf(query: String, language: String?): SearchedPet? = when (SearchVocabulary.petAskedFor(query, language)) {
    SearchConcept.Dog -> SearchedPet.Dog
    SearchConcept.Cat -> SearchedPet.Cat
    else -> null
}

/** How far the search for pets got, for a dog or cat search without results. */
@Composable
private fun rememberSearchPetStatus(viewModel: GalleryViewModel, pet: SearchedPet?): SearchPetStatus? {
    if (pet == null) return null
    val control by viewModel.petAnalysis.collectAsState()
    val wholeLibrary by viewModel.petCollectionsEnabled.collectAsState()
    val progress by viewModel.petAnalysisProgress.collectAsState()
    return SearchPetStatus(
        pet,
        petCheckOf(
            on = control.consentGranted && !control.paused,
            wholeLibrary = wholeLibrary,
            checked = progress.processed,
            total = progress.total,
        ),
    )
}

private fun PetCollectionSummary.countOf(pet: SearchedPet): Long =
    if (pet == SearchedPet.Dog) dogCount else catCount

/** A result as the grid item the shared selection and its actions work with. */
internal fun MediaSearchHit.toTimelineMedia() = TimelineMedia(
    key = key,
    kind = kind,
    generationModified = generationModified,
    timelineSortMillis = timelineSortMillis,
    width = width,
    height = height,
    durationMillis = durationMillis,
    isFavorite = favorite,
    displayName = displayName,
)
