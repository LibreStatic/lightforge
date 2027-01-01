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
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import kotlinx.coroutines.flow.distinctUntilChanged

/** A row the grid showed before its list changed: its stable key, grid index and distance from the top. */
internal data class ShownRow(val key: Any, val index: Int, val top: Int)

/** Where the grid has to be placed: [index] with its top at [top] pixels. */
internal data class RowPlacement(val index: Int, val top: Int)

/**
 * Where to put the grid after its list changed, or null to leave it alone. The first row on screen that
 * the new list still has keeps its place. When selection just started or ended ([reloaded]) a selected
 * row goes first, so the photo under the finger does not move while the stacks above it open; if none of
 * the rows survived, the new list starts at the day that was on screen, so its first row is shown.
 */
internal fun placementAfterReload(
    shown: List<ShownRow>,
    reloaded: Boolean,
    isSelected: (Any) -> Boolean,
    indexOf: (Any) -> Int?,
): RowPlacement? {
    if (shown.isEmpty()) return null
    if (reloaded) shown.firstOrNull { isSelected(it.key) && indexOf(it.key) != null }?.let { row ->
        return RowPlacement(requireNotNull(indexOf(row.key)), row.top)
    }
    for (row in shown) {
        val index = indexOf(row.key) ?: continue
        return if (row === shown.first() && index == row.index) null else RowPlacement(index, row.top)
    }
    return if (reloaded) RowPlacement(0, 0) else null
}

private class ReloadMemory {
    var snapshot: ItemSnapshotList<TimelineEntry>? = null
    var selectionMode: Boolean? = null
}

/**
 * Keeps the rows on screen in place when Paging publishes a new list: a page added above, or the whole
 * list replaced because selection opened or folded the stacks. The grid follows its first visible key by
 * itself only within a window of a few hundred items. The placement is requested before the new list is
 * measured, so no frame shows another day. The user's own scrolling moves the grid freely.
 *
 * Also for a list that comes back on screen with the same [state], for example after the viewer: the state still knows
 * the rows it showed last, and the list may have changed meanwhile.
 */
@Composable
internal fun KeepRowsAcrossReloads(
    state: LazyGridState,
    snapshot: ItemSnapshotList<TimelineEntry>,
    plan: TimelinePlan?,
    selectionMode: Boolean,
    isSelected: (TimelineEntry.Media) -> Boolean,
    enabled: Boolean,
) {
    val memory = remember(state) { ReloadMemory() }
    SideEffect {
        val before = memory.snapshot
        if (before === snapshot) return@SideEffect
        memory.snapshot = snapshot
        val reloaded = memory.selectionMode != null && memory.selectionMode != selectionMode
        memory.selectionMode = selectionMode
        if (!enabled || snapshot.items.isEmpty()) return@SideEffect
        val placement = Snapshot.withoutReadObservation {
            // Mid-scroll the finger owns the position, but a replaced list has no position to keep.
            if (state.isScrollInProgress && !reloaded) return@withoutReadObservation null
            val shown = state.layoutInfo.visibleItemsInfo.map { ShownRow(it.key, it.index, it.offset.y) }
            val wanted = shown.mapTo(HashSet()) { it.key }
            val found = HashMap<Any, Int>()
            snapshot.items.forEachIndexed { loaded, entry ->
                if (entry.stableKey in wanted) {
                    val source = snapshot.placeholdersBefore + loaded
                    found[entry.stableKey] = plan?.displayOf(source) ?: source
                }
            }
            val selectedKeys = if (reloaded) {
                before?.items.orEmpty().filter { it.stableKey in wanted && it is TimelineEntry.Media && isSelected(it) }
                    .mapTo(HashSet<Any>()) { it.stableKey }
            } else emptySet()
            placementAfterReload(shown, reloaded, { it in selectedKeys }, found::get)
        } ?: return@SideEffect
        state.requestScrollToItem(placement.index, -placement.top)
    }
}

/** Reports the rows on screen as a restart point, or null while the newest rows are close by. */
@Composable
internal fun ReportTimelinePosition(
    state: LazyGridState,
    entries: LazyPagingItems<TimelineEntry>,
    planner: TimelinePlanner?,
    onChange: ((TimelineAnchor?) -> Unit)?,
) {
    val report by rememberUpdatedState(onChange)
    val currentPlanner by rememberUpdatedState(planner)
    LaunchedEffect(state, entries) {
        snapshotFlow {
            val snapshot = entries.itemSnapshotList
            val atNewest = (entries.loadState.prepend as? LoadState.NotLoading)?.endOfPaginationReached == true
            val display = state.firstVisibleItemIndex
            val source = currentPlanner.planOf(snapshot)?.firstSourceFrom(display) ?: display
            Triple(snapshot, source, atNewest)
        }.distinctUntilChanged().collect { (snapshot, source, atNewest) ->
            if (snapshot.items.isEmpty()) return@collect
            if (source < 0) return@collect
            report?.invoke(timelinePosition(snapshot.items, source - snapshot.placeholdersBefore, atNewest))
        }
    }
}

/** The restart point for the row at [index] of the loaded [rows]; null when the newest page already holds it. */
internal fun timelinePosition(rows: List<TimelineEntry>, index: Int, atNewest: Boolean): TimelineAnchor? {
    if (index !in rows.indices || (atNewest && index < NewestPageRows)) return null
    var header = index
    while (header >= 0 && rows[header] !is TimelineEntry.DayHeader && index - header <= MaxRowsAbove) header--
    val group = rows.getOrNull(header) as? TimelineEntry.DayHeader
    val row = (rows.getOrNull(index) as? TimelineEntry.Media ?: rows.getOrNull(index + 1) as? TimelineEntry.Media)?.value
    return when {
        // From the top of the group, so its tiles fall in the same columns as before.
        group != null && group.granularity == TimelineGrouping.Day -> TimelineAnchor(group.epochDay, index - header)
        group != null -> (rows.getOrNull(header + 1) as? TimelineEntry.Media)?.value
            ?.let { TimelineAnchor(group.epochDay, index - header, it.timelineSortMillis) }
        row != null -> TimelineAnchor(0, 0, row.timelineSortMillis)
        else -> null
    }
}

/** Rows of the newest page that still leave room below for a screenful and the stacks opened in it. */
private const val NewestPageRows = 60

/** Beyond this the top of the group would not fit in the first page together with the row on screen. */
private const val MaxRowsAbove = 120
