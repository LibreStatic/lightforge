package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.feature.photos.GridDates
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull

/** What the page of an album draws: while [loading] there is nothing of it to show yet. */
internal class AlbumPage(
    val items: LazyPagingItems<TimelineMedia>,
    val dates: GridDates,
    val loading: Boolean,
    val opening: Int,
)

/**
 * True once the photos and the dates among them can be shown together, in their final places. Both have to be the
 * ones of what was asked for: [matches] is false while the listing is still another one.
 */
internal fun albumListingReady(matches: Boolean, daysRead: Boolean, count: Int, reading: Boolean): Boolean =
    matches && daysRead && (count > 0 || !reading)

private const val SettledMillis = 500L

@OptIn(FlowPreview::class)
@Composable
internal fun rememberAlbumPage(viewModel: GalleryViewModel, key: AlbumKey, filter: AlbumMediaFilter, sort: AlbumSort): AlbumPage {
    val listing by viewModel.albumListings.current.collectAsState()
    val current = listing?.takeIf { it.request == AlbumRequest(key, filter, sort) }
    // Everything below starts over with each listing, so nothing is carried over from the one before.
    return key(current) {
        val items = remember { current?.pages ?: emptyFlow<PagingData<TimelineMedia>>() }.collectAsLazyPagingItems()
        val days by remember { current?.days ?: MutableStateFlow<List<TimelineDayBucket>?>(null) }.collectAsState()
        var shown by remember { mutableStateOf(false) }
        val ready = shown || albumListingReady(
            current != null, days != null, items.itemCount, items.loadState.refresh is LoadState.Loading,
        )
        SideEffect { if (ready) shown = true }
        if (current != null) LaunchedEffect(current) {
            snapshotFlow {
                // Only what was just read, from the top: not what was kept, which does not say it starts there.
                val read = items.loadState.refresh is LoadState.NotLoading &&
                    (items.loadState.prepend as? LoadState.NotLoading)?.endOfPaginationReached == true
                val rows = items.itemSnapshotList
                days?.let { if (read && rows.placeholdersBefore == 0) rows.items.take(FolderViewCache.MaxRows) to it else null }
            }.filterNotNull().debounce(SettledMillis).collectLatest { (rows, counts) ->
                viewModel.saveFolderView(current.request, rows, counts)
            }
        }
        AlbumPage(items, albumDates(viewModel, key, filter, sort, days.orEmpty()), !ready, current?.opening ?: 0)
    }
}

/** The photos of the memory card that is open, never those of the one before. */
@Composable
internal fun rememberHighlightItems(viewModel: GalleryViewModel): LazyPagingItems<TimelineMedia> {
    val selected by viewModel.selectedHighlight.collectAsState()
    return viewModel.highlightPages.collectMatching { it == selected }
}
