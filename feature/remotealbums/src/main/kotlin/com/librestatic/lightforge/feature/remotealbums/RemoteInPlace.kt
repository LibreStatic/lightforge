package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.librestatic.lightforge.feature.photos.FolderGridPlaces
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The photos to show of the [latest] ones. When they come in another order that nobody chose, as when the one of a
 * large folder arrives, what is in sight stays where it is on screen; at the top, the grid stays at the top. While a
 * finger or a fling moves the grid, the new order waits, because moving to another place would stop it.
 *
 * The grid follows its first item by itself, but only for a few places of the list.
 */
@Composable
internal fun rememberInPlace(latest: ShownMedia, chosen: Any, grid: LazyGridState, places: FolderGridPlaces): ShownMedia {
    var held by remember { mutableStateOf(latest to chosen) }
    val (shown, chosenThen) = held
    if (shown === latest) return shown
    val first = if (chosenThen == chosen) firstInSight(shown, grid, places) else null
    if (first == null || !grid.canScrollBackward || first.staysAmong(shown, latest, places)) {
        held = latest to chosen
        if (first != null && !grid.canScrollBackward) SideEffect { grid.requestScrollToItem(0) }
        return latest
    }
    LaunchedEffect(latest, chosen) {
        while (true) {
            snapshotFlow { grid.isScrollInProgress }.first { !it }
            // The lines above the photos are then the ones of now.
            withFrameNanos {}
            val seen = inSight(shown, grid, places)
            val now = withContext(Dispatchers.Default) { firstStillThere(seen, latest) }
            if (grid.isScrollInProgress) continue
            held = latest to chosen
            if (now != null) grid.requestScrollToItem(places.itemOf(now.at, latest.size, latest.days), -now.top)
            return@LaunchedEffect
        }
    }
    return shown
}

/** A photo that is on screen: its number in the list, and how far below the top of the grid it begins. */
internal data class InSight(val name: String, val at: Int, val top: Int)

/** More photos after it, or a few lines above, are no change for the grid. */
private fun InSight.staysAmong(shown: ShownMedia, latest: ShownMedia, places: FolderGridPlaces): Boolean =
    latest.getOrNull(at)?.name == name && places.itemOf(at, latest.size, latest.days) == places.itemOf(at, shown.size, shown.days)

private fun inSight(shown: List<RemoteMediaRef>, grid: LazyGridState, places: FolderGridPlaces): List<InSight> =
    grid.layoutInfo.visibleItemsInfo.filter { it.index >= grid.firstVisibleItemIndex }.mapNotNull { item ->
        val at = places.mediaAt(item.index)
        if (at < 0) null else shown.getOrNull(at)?.let { InSight(it.name, at, item.offset.y) }
        // The row that the top edge cuts is the last choice: titles that come in below it would push the whole ones.
    }.sortedBy { it.top < 0 }

private fun firstInSight(shown: List<RemoteMediaRef>, grid: LazyGridState, places: FolderGridPlaces): InSight? =
    inSight(shown, grid, places).firstOrNull()

/** The first of [seen] that is among the [latest], with its number there. */
internal fun firstStillThere(seen: List<InSight>, latest: List<RemoteMediaRef>): InSight? {
    seen.firstOrNull()?.takeIf { latest.getOrNull(it.at)?.name == it.name }?.let { return it }
    val wanted = seen.withIndex().associate { it.value.name to it.index }
    var best = seen.size
    var found: InSight? = null
    latest.forEachIndexed { at, ref ->
        val order = wanted[ref.name] ?: return@forEachIndexed
        if (order < best) {
            best = order
            found = seen[order].copy(at = at)
            if (order == 0) return found
        }
    }
    return found
}
