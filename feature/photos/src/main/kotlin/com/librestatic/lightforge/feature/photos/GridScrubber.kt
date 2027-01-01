package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.TimelineYearTick
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How far down each thing of a grid is, in pixels, without having it measured: rows of tiles that are all as high, and
 * among them the titles of [placed] if there are dates. Tiles are counted from the first folder on.
 */
internal class GridTravel(
    private val placed: PlacedDays?,
    /** The folders before the photos. */
    private val folders: Int,
    /** All the tiles, without the titles. */
    private val tiles: Int,
    columns: Int,
    private val titlePx: Float,
    private val rowPx: Float,
    viewportPx: Int,
) {
    private val across = columns.coerceAtLeast(1)
    private val folderRows = rows(if (placed == null) 0 else folders)

    /** How far the grid can go. */
    val reach: Float =
        if (rowPx <= 0f) 0f
        else ((if (placed == null) rows(tiles) * rowPx else folderRows * rowPx + placed.top(placed.lines, titlePx, rowPx)) - viewportPx).coerceAtLeast(0f)

    private fun rows(count: Int) = (count + across - 1) / across

    fun topOf(place: Place): Float =
        when {
            placed == null || !place.dated -> (place.at / across) * rowPx
            else -> folderRows * rowPx + placed.top(placed.lineOf(place.at), titlePx, rowPx)
        }

    fun fraction(px: Float): Float = if (reach <= 0f) 0f else (px / reach).coerceIn(0f, 1f)

    /** What is at the top for this position of the handle, and how much of it already went by. */
    fun at(fraction: Float): Pair<Place, Int> {
        val px = fraction.coerceIn(0f, 1f) * reach
        val before = folderRows * rowPx
        if (placed == null || px < before) {
            val row = if (rowPx <= 0f) 0 else (px / rowPx).toInt()
            return Place(row * across, dated = false) to (px - row * rowPx).toInt()
        }
        val line = placed.lineAt(px - before, titlePx, rowPx)
        return Place(placed.startOf(line), dated = true) to (px - before - placed.top(line, titlePx, rowPx)).toInt()
    }

    fun tileOf(place: Place): Int =
        (if (placed == null || !place.dated) place.at else folders + placed.mediaFrom(place.at)).coerceIn(0, (tiles - 1).coerceAtLeast(0))

    /** An item: with [dated] counted from the first title, otherwise from the first tile. */
    data class Place(val at: Int, val dated: Boolean)
}

private class GridScrubberController(
    private val gridState: LazyGridState,
    private val places: FolderGridPlaces,
    private val columns: State<Int>,
    private val label: State<(Int) -> String?>,
    private val haptics: ScrubberHaptics,
    private val scope: CoroutineScope,
    deadbandPx: Float,
) {
    var scrubbing by mutableStateOf(false)
        private set
    var dragFraction by mutableFloatStateOf(0f)
        private set

    private val deadband = ScrubberDeadband(deadbandPx)
    private var fingerPx = 0f
    private var rowPx = 0f
    private var titlePx = 0f
    private var job: Job? = null
    private var lastLabel: String? = null

    /** Tiles and titles are measured on screen; while none is, they are as they were the last time. */
    private fun measure() {
        val info = gridState.layoutInfo
        val placed = places.placed
        for (item in info.visibleItemsInfo) {
            if (item.index < places.firstTile) continue
            val at = item.index - places.firstMedia
            val px = (item.size.height + info.mainAxisItemSpacing).toFloat()
            if (placed == null || at < 0) {
                if (at != -1 || placed == null) rowPx = px
            } else if (placed.mediaAt(at) >= 0) rowPx = px
            else if (placed.entryAt(at) >= 0) titlePx = px
        }
        if (titlePx == 0f) titlePx = rowPx / 2f
    }

    private fun travel(): GridTravel {
        measure()
        val info = gridState.layoutInfo
        val visible = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding
        val placed = places.placed
        val tiles = if (placed == null) places.items - places.firstTile else places.folders + placed.days.count
        return GridTravel(placed, places.folders, tiles, columns.value, titlePx, rowPx, visible)
    }

    private fun place(item: Int): GridTravel.Place =
        if (places.placed != null && item >= places.firstMedia) GridTravel.Place(item - places.firstMedia, dated = true)
        else GridTravel.Place(item - places.firstTile, dated = false)

    /** As in Photos: wherever there is something to go through. */
    fun scrolls(): Boolean = travel().reach > 0f

    fun resting(): Float {
        val first = gridState.firstVisibleItemIndex
        if (first < places.firstTile) return 0f
        if (!gridState.canScrollForward) return 1f
        val travel = travel()
        return travel.fraction(travel.topOf(place(first)) + gridState.firstVisibleItemScrollOffset)
    }

    /** The tile that is at the top for this position of the handle. */
    fun tileAt(fraction: Float): Int = travel().let { it.tileOf(it.at(fraction).first) }

    fun years(): List<TimelineYearTick> {
        val travel = travel()
        val days = places.days ?: return emptyList()
        return days.yearTicks { media ->
            val item = places.itemOf(media)
            travel.fraction(travel.topOf(place(item)))
        }
    }

    fun begin(from: Float, travelPx: Float) {
        dragFraction = from
        fingerPx = scrubberHandleOffset(from, travelPx)
        deadband.reset(fingerPx)
        lastLabel = label.value(tileAt(from))
        scrubbing = true
        haptics.begin()
    }

    fun dragBy(deltaPx: Float, travelPx: Float) {
        fingerPx = (fingerPx + deltaPx).coerceIn(0f, travelPx.coerceAtLeast(0f))
        if (!deadband.accept(fingerPx)) return
        seekTo(scrubberFraction(deadband.applied, travelPx))
        val now = label.value(tileAt(dragFraction)) ?: return
        if (now != lastLabel) haptics.month()
        lastLabel = now
    }

    fun end() {
        if (!scrubbing) return
        scrubbing = false
        haptics.end()
    }

    fun seekTo(fraction: Float) {
        dragFraction = fraction.coerceIn(0f, 1f)
        val target =
            when {
                // With what is above the tiles.
                dragFraction <= Edge -> 0 to 0
                dragFraction >= 1f - Edge -> places.items - 1 to 0
                else -> {
                    val (place, px) = travel().at(dragFraction)
                    (if (place.dated) places.firstMedia else places.firstTile) + place.at to px
                }
            }
        job?.cancel()
        job = scope.launch { gridState.scrollToItem(target.first.coerceAtLeast(0), target.second) }
    }

    private companion object {
        const val Edge = 0.0005f
    }
}

/**
 * The handle of Photos for a grid whose tiles are all known: it goes to any part of the list, and beside it is what
 * the list is in order of. Where a tile is still being read, the last thing that was known stays.
 */
@Composable
internal fun GridScrubber(
    gridState: LazyGridState,
    places: FolderGridPlaces,
    columns: Int,
    label: (tile: Int) -> String?,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 0.dp,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val density = LocalDensity.current
    val columnsState = rememberUpdatedState(columns)
    val labelState = rememberUpdatedState(label)
    val controller =
        remember(gridState, places) {
            GridScrubberController(
                gridState, places, columnsState, labelState, ScrubberHaptics(view), scope, with(density) { ScrubDeadband.toPx() },
            )
        }
    val scrolls by remember(controller) { derivedStateOf { controller.scrolls() } }
    if (!scrolls && !controller.scrubbing) return
    val active = gridState.isScrollInProgress || controller.scrubbing
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!active) delay(LingerMillis)
        visible = active
    }
    val resting by remember(controller) { derivedStateOf { controller.resting() } }
    val fraction = if (controller.scrubbing) controller.dragFraction else resting
    val held = remember { arrayOf("") }
    val text = if (visible) label(controller.tileAt(fraction)) ?: held[0] else held[0]
    held[0] = text
    var trackPx by remember { mutableIntStateOf(0) }
    val handlePx = with(density) { HandleHeight.toPx() }
    val travelPx = (trackPx - handlePx).coerceAtLeast(0f)
    val offsetPx = scrubberHandleOffset(fraction, travelPx)
    val fractionState = rememberUpdatedState(fraction)
    val description = stringResource(R.string.scrubber_grid_handle)
    Box(
        modifier.fillMaxSize().padding(top = topPadding + TrackBottomInset, bottom = bottomPadding + TrackBottomInset)
            .onSizeChanged { trackPx = it.height }
    ) {
        AnimatedVisibility(
            visible = controller.scrubbing && places.days != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).padding(end = LabelEndInset),
        ) {
            YearTicks(remember(places.days, places.placed, controller.scrubbing) { controller.years() }, travelPx, handlePx)
        }
        MonthBubble(
            visible = controller.scrubbing && text.isNotEmpty(),
            text = text,
            centerYPx = offsetPx + handlePx / 2f,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = LabelEndInset),
        )
        val gripPx = offsetPx - with(density) { (HandleGripHeight - HandleHeight).toPx() } / 2f
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInHorizontally { it / 2 },
            exit = fadeOut() + slideOutHorizontally { it / 2 },
            modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(0, gripPx.toInt()) },
        ) {
            val elevation by animateDpAsState(if (controller.scrubbing) GrabbedElevation else FloatingElevation, label = "gridHandleElevation")
            Box(
                Modifier.size(HandleGripWidth, HandleGripHeight)
                    .testTag("grid_scrub_handle")
                    .semantics(mergeDescendants = true) {
                        contentDescription = description
                        stateDescription = text
                        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                        setProgress { target ->
                            controller.seekTo(target)
                            true
                        }
                    }
                    .pointerInput(controller, travelPx) {
                        detectVerticalDragGestures(
                            onDragStart = { controller.begin(fractionState.value, travelPx) },
                            onDragEnd = controller::end,
                            onDragCancel = controller::end,
                            onVerticalDrag = { change, delta ->
                                change.consume()
                                controller.dragBy(delta, travelPx)
                            },
                        )
                    },
                contentAlignment = Alignment.CenterEnd,
            ) { ScrubberHandle(elevation) }
        }
    }
}
