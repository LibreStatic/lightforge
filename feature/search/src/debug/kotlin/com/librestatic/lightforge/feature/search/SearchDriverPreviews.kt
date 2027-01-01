package com.librestatic.lightforge.feature.search

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalMediaTileDetailsChange
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.DateChip
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.PersonSuggestion
import com.librestatic.lightforge.core.search.PlaceSuggestion
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchRankingDebug
import com.librestatic.lightforge.core.search.SearchSuggestions
import com.librestatic.lightforge.core.search.TypeSuggestion
import com.librestatic.lightforge.core.search.TypeSuggestionKind

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state into the
// real SearchContent; there is no thumbnail loader, so results render as placeholder tiles.

private fun hits(count: Int): List<MediaSearchHit> = List(count) { index ->
    MediaSearchHit(
        key = MediaKey("external_primary", index.toLong() + 1),
        kind = if (index % 5 == 2) MediaKind.Video else MediaKind.Image,
        displayName = "IMG_${2000 + index}.jpg",
        timelineSortMillis = 1_762_000_000_000L - index * 86_400_000L,
        generationModified = 1L,
        favorite = index % 4 == 0,
        debug = SearchRankingDebug("dogs", "keyword", 1.0, listOf("labels")),
        durationMillis = if (index % 5 == 2) 12_000L else 0L,
        width = 4000,
        height = 3000,
    )
}

@Composable
private fun SearchFrame(
    query: String = "",
    hits: List<MediaSearchHit> = emptyList(),
    loading: Boolean = false,
    terminal: Boolean = true,
    partialIndex: Boolean = false,
    error: Boolean = false,
    detectedContentEnabled: Boolean = true,
    recentSearches: List<String> = emptyList(),
    suggestions: SearchSuggestions? = null,
    dateChipFor: (String) -> DateChip? = { null },
    details: Boolean = false,
    petStatus: SearchPetStatus? = null,
) {
    // Toggle and selection work in the preview, so both views and the selected state can be driven.
    var showDetails by remember { mutableStateOf(details) }
    var selected by remember { mutableStateOf(emptySet<MediaKey>()) }
    LightforgeTheme {
        CompositionLocalProvider(
            LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = showDetails),
            LocalMediaTileDetailsChange provides { showDetails = it },
        ) { Surface(Modifier.fillMaxSize()) {
            SearchContent(
                selection = SearchSelection(
                    active = selected.isNotEmpty(),
                    isSelected = { it.key in selected },
                    onChange = { hit, on -> selected = if (on) selected + hit.key else selected - hit.key },
                ),
                petStatus = petStatus,
                onCheckPhotosForPets = {},
                query = query,
                hits = hits,
                loading = loading,
                terminal = terminal,
                partialIndex = partialIndex,
                error = error,
                detectedContentEnabled = detectedContentEnabled,
                thumbnailLoader = null,
                onQueryChange = {},
                onSearch = {},
                onPresetSearch = {},
                onLoadMore = {},
                onHit = {},
                onEnableDetectedContent = {},
                onPauseDetectedContent = {},
                onDeleteDetectedContent = {},
                onOpenPlaces = {},
                recentSearches = recentSearches,
                suggestions = suggestions,
                dateChipFor = dateChipFor,
                onToggleSaveHistory = {},
            )
        } }
    }
}

private val fakeSuggestions = SearchSuggestions(
    people = listOf(
        PersonSuggestion("p1", "Ana", 214),
        PersonSuggestion("p2", "Bruno", 96),
        PersonSuggestion("p3", "Carla", 41),
    ),
    places = listOf(
        PlaceSuggestion("Buenos Aires", -34.6, -58.4, 10.0, 640),
        PlaceSuggestion("Bariloche", -41.1, -71.3, 10.0, 212),
        PlaceSuggestion("Italy", 41.9, 12.5, 5.0, 130),
    ),
    types = listOf(
        TypeSuggestion(TypeSuggestionKind.Screenshots, 320),
        TypeSuggestion(TypeSuggestionKind.Selfies, 58, "type:selfie"),
        TypeSuggestion(TypeSuggestionKind.Videos, 87),
        TypeSuggestion(TypeSuggestionKind.Camera, 2400),
        TypeSuggestion(TypeSuggestionKind.Raw, 12, "type:raw"),
        TypeSuggestion(TypeSuggestionKind.Documents, 23),
    ),
)

/** Search with an empty query: shortcuts built from the library (people, places, content types). */
@Composable
fun SearchInitialPreview() = SearchFrame(suggestions = fakeSuggestions)

/** Search with an empty query on a library with nothing indexed: empty groups are hidden. */
@Composable
fun SearchEmptyIndexPreview() = SearchFrame(suggestions = SearchSuggestions.Empty)

/** Search before the suggestions load (or without them): the static presets. */
@Composable
fun SearchStaticPresetsPreview() = SearchFrame()

/** A finished search with a grid of results, some favourite and one video. */
@Composable
fun SearchResultsPreview() = SearchFrame(query = "dogs", hits = hits(18))

/** A finished search that matched nothing. */
@Composable
fun SearchNoResultsPreview() = SearchFrame(query = "unicorn")

/** A search still running with nothing to show yet. */
@Composable
fun SearchLoadingPreview() = SearchFrame(query = "dogs", loading = true, terminal = false)

/** A search that failed: the error row with its retry action. */
@Composable
fun SearchErrorPreview() = SearchFrame(query = "dogs", error = true)

/** Results while the analysis index is still being built: the partial-index notice above the grid. */
@Composable
fun SearchPartialIndexPreview() = SearchFrame(query = "dogs", hits = hits(9), partialIndex = true)

/** Search with an empty query and saved recent searches above the discovery shortcuts. */
@Composable
fun SearchRecentsPreview() = SearchFrame(
    recentSearches = listOf("dogs on the beach", "receipts 2025", "Anna birthday", "snow", "screenshots"),
)

/** "beach summer 2023": the date words become a removable chip and the rest stays a text query. */
@Composable
fun SearchDateChipPreview() = SearchFrame(
    query = "beach summer 2023",
    hits = hits(12),
    dateChipFor = {
        DateChip(java.time.LocalDate.of(2023, 6, 1), java.time.LocalDate.of(2023, 8, 31), "summer", "summer 2023")
    },
)

/** The plain grid with very long and very short names: neither shows, only badges and video lengths. */
@Composable
fun SearchResultsLongNamesPreview() = SearchFrame(query = "dogs", hits = mixedNames())

/** The detailed view with one-letter, two-line and endless names, with and without a reason: equal heights. */
@Composable
fun SearchResultsDetailsPreview() = SearchFrame(query = "dogs", hits = mixedNames(), details = true)

/** "dogs" with no dog in the library, while nothing looks for pets. */
@Composable
fun SearchPetsOffPreview() =
    SearchFrame(query = "dogs", petStatus = SearchPetStatus(SearchedPet.Dog, PetCheck.Off))

/** "cats" while the photos are still being checked. */
@Composable
fun SearchPetsCheckingPreview() =
    SearchFrame(query = "cats", petStatus = SearchPetStatus(SearchedPet.Cat, PetCheck.Partial(1_240, 5_300, wholeLibrary = true)))

/** "dogs" when only new photos have been checked: offers to check the rest. */
@Composable
fun SearchPetsPartialPreview() =
    SearchFrame(query = "dogs", petStatus = SearchPetStatus(SearchedPet.Dog, PetCheck.Partial(310, 5_300, wholeLibrary = false)))

/** "dogs" after every photo was checked and none has one. */
@Composable
fun SearchPetsNonePreview() =
    SearchFrame(query = "dogs", petStatus = SearchPetStatus(SearchedPet.Dog, PetCheck.Done))

private fun mixedNames(): List<MediaSearchHit> {
    val names = listOf(
        "a.jpg",
        "Holiday in Bariloche with the whole family and both dogs, second day at the lake (edited, final version 3).jpg",
        "IMG_2002.mp4",
        "PXL_20260412_153012345.PORTRAIT-01.COVER~2.jpg",
        "perro.svg",
        null,
    )
    val reasons = listOf(
        listOf(SearchMatchReason(SearchMatchReason.Kind.Tag)),
        emptyList(),
        listOf(SearchMatchReason(SearchMatchReason.Kind.Ocr, "Please keep your dog on a leash at all times", listOf(17..19))),
        listOf(SearchMatchReason(SearchMatchReason.Kind.Name), SearchMatchReason(SearchMatchReason.Kind.Semantic)),
    )
    return hits(24).mapIndexed { index, hit ->
        hit.copy(displayName = names[index % names.size], reasons = reasons[index % reasons.size])
    }
}

/** Detailed results where each tile says why it matched: person, place, date, OCR text with a snippet, name, semantic. */
@Composable
fun SearchReasonsPreview() {
    val kinds = listOf(
        SearchMatchReason(SearchMatchReason.Kind.Ocr, "Total due: 40.00 on the Invoice of March", listOf(24..30)),
        SearchMatchReason(SearchMatchReason.Kind.Person),
        SearchMatchReason(SearchMatchReason.Kind.Place),
        SearchMatchReason(SearchMatchReason.Kind.Date),
        SearchMatchReason(SearchMatchReason.Kind.Name),
        SearchMatchReason(SearchMatchReason.Kind.Semantic),
        SearchMatchReason(SearchMatchReason.Kind.Album),
        SearchMatchReason(SearchMatchReason.Kind.Qr),
    )
    SearchFrame(
        query = "invoice",
        details = true,
        hits = hits(8).mapIndexed { index, hit ->
            hit.copy(reasons = SearchMatchReason.merge(listOf(kinds[index]), if (index == 0) listOf(kinds[4]) else emptyList()))
        },
    )
}
