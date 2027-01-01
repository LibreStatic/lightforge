package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.paging.ItemSnapshotList
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull

/** Gets the newest rows of the timeline and the pictures that fill the first screen, for the next launch to open with. */
fun interface FirstRowsListener {
    suspend fun onFirstRows(rows: List<TimelineEntry>, pictures: List<ThumbnailRequest>, loader: ThumbnailLoader)
}

/** Tells [listener] about the newest rows whenever they change and settle. Rows opened by a selection do not count. */
@OptIn(FlowPreview::class)
@Composable
internal fun ReportFirstRows(
    entries: LazyPagingItems<TimelineEntry>,
    loader: ThumbnailLoader,
    selectionMode: Boolean,
    listener: FirstRowsListener?,
    request: (ItemSnapshotList<TimelineEntry>, Int, TimelineMedia) -> ThumbnailRequest,
) {
    val selecting by rememberUpdatedState(selectionMode)
    val requestOf by rememberUpdatedState(request)
    LaunchedEffect(entries, loader, listener) {
        if (listener == null) return@LaunchedEffect
        snapshotFlow {
            val atNewest = (entries.loadState.prepend as? LoadState.NotLoading)?.endOfPaginationReached == true
            entries.itemSnapshotList.takeIf {
                !selecting && atNewest && entries.loadState.refresh is LoadState.NotLoading && it.placeholdersBefore == 0
            }
        }.filterNotNull().debounce(SettledMillis).collectLatest { snapshot ->
            val (rows, pictures) = firstScreen(snapshot.items) { index, media -> requestOf(snapshot, index, media) }
            if (rows.isNotEmpty()) listener.onFirstRows(rows, pictures, loader)
        }
    }
}

/**
 * The rows to keep, and as many pictures as fill the largest screen. Copies being saved and items from hidden
 * folders are left out: the first are gone by the next launch, and the second must not leave a copy behind.
 */
internal fun firstScreen(
    items: List<TimelineEntry>,
    request: (Int, TimelineMedia) -> ThumbnailRequest,
): Pair<List<TimelineEntry>, List<ThumbnailRequest>> {
    val rows = ArrayList<TimelineEntry>()
    val pictures = ArrayList<ThumbnailRequest>()
    var pixels = 0L
    var extra = 0
    for ((index, entry) in items.withIndex()) {
        val media = (entry as? TimelineEntry.Media)?.value
        if (media != null && (media.pendingSaveId != null || media.isHiddenOverlay)) continue
        if (pixels >= PicturePixels || pictures.size >= MaxPictures) {
            // A few more rows, so the first screen does not end in the middle of a day.
            if (++extra > ExtraRows) break
        } else if (media != null) {
            request(index, media).let { pictures += it; pixels += it.widthPx.toLong() * it.heightPx }
        }
        rows += entry
    }
    while (rows.lastOrNull() is TimelineEntry.DayHeader) rows.removeAt(rows.lastIndex)
    return rows to pictures
}

private class ShownList { var snapshot: Any? = null }

/**
 * While nobody has scrolled, a new list starts at its first row again. Asked for before the list is measured, so
 * new photos slide the others along; without it the grid follows its old first row and then jumps back up.
 */
@Composable
fun <T : Any> StayAtNewest(state: LazyGridState, snapshot: ItemSnapshotList<T>, enabled: Boolean) {
    val shown = remember(state) { ShownList() }
    SideEffect {
        val before = shown.snapshot
        shown.snapshot = snapshot
        if (!enabled || before == null || before === snapshot || snapshot.isEmpty()) return@SideEffect
        Snapshot.withoutReadObservation {
            if (!state.isScrollInProgress && state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) {
                state.requestScrollToItem(0)
            }
        }
    }
}

private const val SettledMillis = 300L
/** A bit more than the inner screen of a foldable. */
private const val PicturePixels = 7_000_000L
private const val MaxPictures = 120
private const val ExtraRows = 40
