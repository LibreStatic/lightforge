package com.librestatic.lightforge.feature.search

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.SearchRankingDebug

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
) {
    var history by remember { mutableStateOf(recentSearches) }
    var saving by remember { mutableStateOf(true) }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            SearchContent(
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
                recentSearches = history,
                saveHistory = saving,
                onRemoveRecent = { history = history - it },
                onClearRecents = { history = emptyList() },
                onToggleSaveHistory = {
                    saving = !saving
                    if (!saving) history = emptyList()
                },
                onVoiceSearch = {},
            )
        }
    }
}

/** Search with an empty query: the discovery shortcuts under the field. */
@Preview
@Composable
fun SearchInitialPreview() = SearchFrame()

/** A finished search with a grid of results, some favourite and one video. */
@Preview
@Composable
fun SearchResultsPreview() = SearchFrame(query = "dogs", hits = hits(18))

/** A finished search that matched nothing. */
@Preview
@Composable
fun SearchNoResultsPreview() = SearchFrame(query = "unicorn")

/** A search still running with nothing to show yet. */
@Preview
@Composable
fun SearchLoadingPreview() = SearchFrame(query = "dogs", loading = true, terminal = false)

/** A search that failed: the error row with its retry action. */
@Preview
@Composable
fun SearchErrorPreview() = SearchFrame(query = "dogs", error = true)

/** Results while the analysis index is still being built: the partial-index notice above the grid. */
@Preview
@Composable
fun SearchPartialIndexPreview() = SearchFrame(query = "dogs", hits = hits(9), partialIndex = true)

/** Search with an empty query and saved recent searches above the discovery shortcuts. */
@Preview
@Composable
fun SearchRecentsPreview() = SearchFrame(
    recentSearches = listOf("dogs on the beach", "receipts 2025", "Anna birthday", "snow", "screenshots",
        "mountains", "sunset", "bicycles", "flowers", "city lights"),
)

@Composable
fun SearchAppendingPreview() = SearchFrame(query = "dogs", hits = hits(1), loading = true, terminal = false)
