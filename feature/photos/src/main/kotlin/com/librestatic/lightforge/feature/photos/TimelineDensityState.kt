package com.librestatic.lightforge.feature.photos

import androidx.compose.runtime.remember
import com.librestatic.lightforge.core.designsystem.LocalGridScreen
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.mediaGridLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import com.librestatic.lightforge.core.preferences.MaxGridColumns
import com.librestatic.lightforge.core.preferences.MinGridColumns

/**
 * The five pinch levels for a grid [widthDp] wide. Level 1 is the width's default column count
 * from [mediaGridLayout], so the automatic grid always matches every other media grid; the other
 * levels scale the cell size around it (larger cells to the left, smaller to the right). On a
 * phone this is 2, 3, 4, 5, 7 columns.
 */
internal fun adaptiveDensityColumns(widthDp: Int): IntArray {
    val default = mediaGridLayout(widthDp.coerceAtLeast(1).dp).columns
    var previous = 1
    return IntArray(DensityScale.size) { level ->
        // Every level stays inside the shared bounds and strictly increasing: the top levels give
        // way so the largest level never exceeds MaxGridColumns and can always be persisted.
        val ceiling = MaxGridColumns - (DensityScale.size - 1 - level)
        val target = (default * DensityScale[level]).roundToInt().coerceAtLeast(MinGridColumns)
        maxOf(target, previous + 1).coerceAtMost(ceiling).also { previous = it }
    }
}

/** Column multipliers of the pinch levels relative to the default (level 1). */
private val DensityScale = floatArrayOf(2f / 3f, 1f, 4f / 3f, 5f / 3f, 7f / 3f)

@Stable
class TimelineDensityState internal constructor(
    densityIndex: Int,
    anchorIndex: Int,
    anchorOffset: Int,
) {
    private var anchorRestorePending = false
    private var anchorStableKey: String? = null
    private var lastColumns = -1
    private var seededFromPreferredColumns = false
    private var seededScreen: Any? = null
    private var seededWidthDp = -1
    var densityIndex by mutableIntStateOf(densityIndex)
        private set
    var anchorIndex by mutableIntStateOf(anchorIndex)
        private set
    var anchorOffset by mutableIntStateOf(anchorOffset)
        private set

    /**
     * Viewport y (px) the restored anchor's top should land on, set by a pinch so the tile
     * under the fingers stays under them; null restores to [anchorOffset] at the top.
     */
    private var anchorTopPx: Float? = null

    /**
     * The tile the last column change was made around. It ends up somewhere in the first row, so taking the first
     * tile in sight at every change would move the list back a little each time a screen is folded or turned.
     */
    private var heldIndex = -1
    private var heldStableKey: String? = null

    /** Live visual scale of the grid while pinching; springs back to 1 on release. */
    var pinchScale by mutableFloatStateOf(1f)
        internal set

    /** Pinch centroid in grid coordinates, the pivot of [pinchScale]. */
    var pinchPivot by mutableStateOf(Offset.Zero)
        internal set

    /**
     * Exact column count seeded from the settings (2..13), shown as-is until the user pinches or
     * cycles. The pinch levels only cover a few counts, and the settings offer every value.
     */
    private var explicitColumns by mutableStateOf<Int?>(null)

    fun columns(widthDp: Int): Int {
        explicitColumns?.let { return it }
        val options = adaptiveDensityColumns(widthDp)
        return options[densityIndex.coerceIn(options.indices)]
    }

    /**
     * Seeds the density level from a persisted absolute column count, snapping
     * to the closest option of the active width bucket. An explicit count seeds
     * once; a null count (automatic) follows the width until the user pinches or
     * cycles, so the default grid adapts to folds and rotation. After any user
     * change the density state owns the value for the rest of the session.
     *
     * Moving to another [screen] (folding or unfolding) starts over from that screen's
     * [columns]. On the same screen a chosen count survives rotating and resizing.
     */
    fun seedFromPreferredColumns(columns: Int?, widthDp: Int, screen: Any? = null) {
        if (screen != seededScreen) {
            seededScreen = screen
            seededFromPreferredColumns = false
            userAdjusted = false
            explicitColumns = null
        }
        if (userAdjusted && seededWidthDp > 0 && widthDp != seededWidthDp) {
            // The levels mean other counts at the new width: hold the count and move to its nearest level.
            val held = columns(seededWidthDp)
            explicitColumns = held
            densityIndex = nearestLevel(held, widthDp)
        }
        seededWidthDp = widthDp
        if (seededFromPreferredColumns || userAdjusted) return
        if (columns != null) {
            seededFromPreferredColumns = true
            explicitColumns = columns.coerceIn(MinGridColumns, MaxGridColumns)
        }
        val target = columns ?: mediaGridLayout(widthDp.coerceAtLeast(1).dp).columns
        val nearest = nearestLevel(target, widthDp)
        if (densityIndex != nearest) densityIndex = nearest
    }

    /** A list that comes back takes the count chosen meanwhile in another one, and stays at the same place. */
    fun follow(columns: Int?, widthDp: Int) {
        if (columns == null || !userAdjusted || columns(widthDp) == columns) return
        explicitColumns = columns.coerceIn(MinGridColumns, MaxGridColumns)
        densityIndex = nearestLevel(columns, widthDp)
    }

    private fun nearestLevel(columns: Int, widthDp: Int): Int {
        val options = adaptiveDensityColumns(widthDp)
        return options.indices.minBy { abs(options[it] - columns) }
    }

    /** True once the user changed the density by pinch or button in this session. */
    var userAdjusted = false
        private set

    /** The same tile size for another list, which starts at its first row. */
    fun forNewList(): TimelineDensityState {
        val next = TimelineDensityState(densityIndex, 0, 0)
        next.explicitColumns = explicitColumns
        next.seededFromPreferredColumns = seededFromPreferredColumns
        next.userAdjusted = userAdjusted
        next.seededScreen = seededScreen
        next.seededWidthDp = seededWidthDp
        return next
    }

    /**
     * The next time that there are items on screen, the list begins with the item [stableKey] at [topPx]. [index] is where
     * that item is, or where it should be when it is not found.
     */
    fun beginAt(index: Int, topPx: Int, stableKey: String? = null) {
        anchorIndex = index
        anchorStableKey = stableKey
        anchorTopPx = topPx.toFloat()
        anchorRestorePending = true
    }

    /** Cycles through density options while preserving the current media anchor. */
    fun cycleDensity(anchorIndex: Int, anchorOffset: Int = 0, anchorStableKey: String? = null): Boolean {
        this.anchorIndex = anchorIndex.coerceAtLeast(0)
        this.anchorOffset = anchorOffset.coerceAtLeast(0)
        this.anchorStableKey = anchorStableKey
        this.anchorTopPx = null
        anchorRestorePending = true
        userAdjusted = true
        explicitColumns = null
        densityIndex = (densityIndex + 1) % 5
        return true
    }

    fun changeDensity(
        delta: Int,
        anchorIndex: Int,
        anchorOffset: Int = 0,
        anchorStableKey: String? = null,
        anchorTopPx: Float? = null,
    ): Boolean {
        val next = (densityIndex + delta).coerceIn(0, 4)
        if (next == densityIndex) return false
        this.anchorIndex = anchorIndex.coerceAtLeast(0)
        this.anchorOffset = anchorOffset.coerceAtLeast(0)
        this.anchorStableKey = anchorStableKey
        this.anchorTopPx = anchorTopPx
        anchorRestorePending = true
        userAdjusted = true
        explicitColumns = null
        densityIndex = next
        return true
    }

    internal fun observeAnchor(index: Int, offset: Int) {
        if (anchorRestorePending) return
        anchorIndex = index.coerceAtLeast(0)
        anchorOffset = offset.coerceAtLeast(0)
    }

    /** The person moved the list: the next column change starts from what is in sight then. */
    internal fun releaseHeldAnchor() {
        heldIndex = -1
        heldStableKey = null
    }

    /** [index] and [lastIndex] are the first and the last tile in sight, with the columns there were. */
    internal fun prepareColumnChange(columns: Int, index: Int, stableKey: String?, lastIndex: Int = index) {
        if (lastColumns < 0) {
            lastColumns = columns
            return
        }
        if (columns == lastColumns) return
        lastColumns = columns
        if (!anchorRestorePending) {
            val held = heldIndex >= 0 && heldIndex in index..lastIndex
            anchorIndex = if (held) heldIndex else index.coerceAtLeast(0)
            anchorOffset = 0
            anchorStableKey = if (held) heldStableKey else stableKey
            anchorTopPx = null
            anchorRestorePending = true
        }
    }

    internal fun completeAnchorRestore(index: Int, offset: Int) {
        if (anchorRestorePending && anchorTopPx == null) {
            heldIndex = index
            heldStableKey = anchorStableKey
        } else {
            releaseHeldAnchor()
        }
        anchorRestorePending = false
        anchorStableKey = null
        anchorTopPx = null
        observeAnchor(index, offset)
    }

    internal fun consumeAnchorTop(): Float? = anchorTopPx

    internal val anchorHasKey: Boolean get() = anchorStableKey != null

    internal fun resolveRestoreIndex(resolveStableKey: (String) -> Int?): Int =
        anchorStableKey?.let(resolveStableKey) ?: anchorIndex

    companion object {
        val Saver = Saver<TimelineDensityState, List<Int>>(
            save = { listOf(it.densityIndex, it.anchorIndex, it.anchorOffset) },
            restore = { TimelineDensityState(it[0], it[1], it[2]) },
        )
    }
}

/** What another grid of tiles needs to change its columns with two fingers as the timeline does. */
class PinchGrid internal constructor(val columns: Int, val modifier: Modifier)

/**
 * The columns of a grid [widthDp] wide and the gesture that changes them: the same steps and movement as in Photos.
 * [onColumns] is only for what the person chose, to remember it. [onOpen] is for going on past the largest size.
 */
@Composable
fun rememberPinchGrid(
    widthDp: Int,
    gridState: LazyGridState,
    densityState: TimelineDensityState,
    preferredColumns: Int?,
    itemCount: Int,
    onColumns: ((Int) -> Unit)? = null,
    onOpen: ((index: Int) -> Boolean)? = null,
    /** For a grid with titles among its tiles, which are not in the same place with other columns. */
    places: FolderGridPlaces? = null,
): PinchGrid {
    densityState.seedFromPreferredColumns(preferredColumns, widthDp, LocalGridScreen.current)
    remember(densityState) { densityState.follow(preferredColumns, widthDp) }
    val columns = densityState.columns(widthDp)
    val chosen by rememberUpdatedState(onColumns)
    val open by rememberUpdatedState(onOpen)
    LaunchedEffect(columns) {
        if (densityState.userAdjusted && columns in MinGridColumns..MaxGridColumns) chosen?.invoke(columns)
    }
    densityState.prepareColumnChange(
        columns = columns,
        index = Snapshot.withoutReadObservation { gridState.firstVisibleItemIndex },
        stableKey = Snapshot.withoutReadObservation { places?.anchorAt(gridState.firstVisibleItemIndex) },
        lastIndex = gridState.lastIndexInSight(),
    )
    PreserveTimelineAnchor(densityState, gridState, columns, itemCount) { places?.itemOfAnchor(it, columns) }
    val haptics = LocalHapticFeedback.current
    return PinchGrid(
        columns,
        Modifier.timelinePinchDensity(densityState, gridState, { places?.anchorAt(it) }, haptics = haptics, onPinchOpen = { open?.invoke(it) == true }),
    )
}

/** For lists that outlive their screen: whoever keeps the [LazyGridState] keeps this one with it. */
fun newTimelineDensityState() = TimelineDensityState(densityIndex = 0, anchorIndex = 0, anchorOffset = 0)

@Composable
fun rememberTimelineDensityState(): TimelineDensityState = rememberSaveable(saver = TimelineDensityState.Saver) {
    TimelineDensityState(densityIndex = 0, anchorIndex = 0, anchorOffset = 0)
}

@Composable
internal fun PreserveTimelineAnchor(
    densityState: TimelineDensityState,
    gridState: LazyGridState,
    columns: Int,
    itemCount: Int,
    resolveStableKey: (String) -> Int? = { null },
) {
    val hasItems = itemCount > 0
    val restoreIndex = densityState.anchorIndex
    val restoreOffset = densityState.anchorOffset
    LaunchedEffect(columns, hasItems) {
        if (hasItems) {
            val resolvedIndex = densityState.resolveRestoreIndex(resolveStableKey)
            // With other columns there can be more items than the ones that were counted for the ones before.
            val targetIndex = resolvedIndex.coerceIn(0, maxOf(itemCount - 1, resolvedIndex.takeIf { densityState.anchorHasKey } ?: 0))
            val anchorTop = densityState.consumeAnchorTop()
            // The pinched tile stays under the fingers; the list start clamps naturally.
            val offset = if (anchorTop == null) restoreOffset else -anchorTop.roundToInt()
            // Never scrollToItem: it measures the grid at once, and this can run while the grid's parent is being
            // measured at its new size, which throws. This is for the next measure pass.
            gridState.requestScrollToItem(targetIndex, offset)
            densityState.completeAnchorRestore(targetIndex, offset)
        }
    }
    LaunchedEffect(gridState, densityState) {
        snapshotFlow { gridState.isScrollInProgress }.collect { if (it) densityState.releaseHeldAnchor() }
    }
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .collectLatest { (index, offset) -> densityState.observeAnchor(index, offset) }
    }
}

/** Read without observing: only a column change needs it. */
internal fun LazyGridState.lastIndexInSight(): Int =
    Snapshot.withoutReadObservation { layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: firstVisibleItemIndex }

/**
 * Google Photos-style pinch: the grid scales live under the fingers, commits to the next
 * column count once the pinch passes most of the way there (keeping the tile under the
 * fingers in place), and springs back to rest on release. Pinching further in at the
 * largest size opens the tile under the fingers through [onPinchOpen].
 */
internal fun Modifier.timelinePinchDensity(
    densityState: TimelineDensityState,
    gridState: LazyGridState,
    stableKeyAt: (Int) -> String? = { null },
    haptics: HapticFeedback? = null,
    onPinchOpen: ((index: Int) -> Boolean)? = null,
): Modifier = pointerInput(densityState, gridState) {
    coroutineScope {
        var settle: Job? = null
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zoom = 1f
            var pinching = false
            var opened = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!opened && event.changes.count { it.pressed } >= 2) {
                    if (!pinching) {
                        pinching = true
                        settle?.cancel()
                        // Resume from wherever an interrupted settle left the grid.
                        zoom = densityState.pinchScale
                    }
                    zoom *= event.calculateZoom()
                    val centroid = event.calculateCentroid(useCurrent = true)
                    if (centroid.isSpecified) densityState.pinchPivot = centroid
                    event.changes.forEach { it.consume() }

                    val options = adaptiveDensityColumns(size.width.toDp().value.toInt())
                    val columnsFor = { i: Int -> options[i] }
                    val index = densityState.densityIndex
                    val columns = columnsFor(index)
                    val fewer = if (index > 0) columnsFor(index - 1) else null
                    val more = if (index < 4) columnsFor(index + 1) else null
                    val step = when {
                        fewer != null && zoom > (columns.toFloat() / fewer).pow(CommitFraction) -> -1
                        more != null && zoom < (columns.toFloat() / more).pow(CommitFraction) -> 1
                        else -> 0
                    }
                    if (step != 0) {
                        val next = if (step < 0) fewer!! else more!!
                        // In item coordinates, like it.offset.y below and the restore's scrollBy.
                        val pivotY = densityState.pinchPivot.y + gridState.layoutInfo.viewportStartOffset
                        val hit = gridState.layoutInfo.itemAt(densityState.pinchPivot)
                            ?: gridState.layoutInfo.visibleItemsInfo.firstOrNull()
                        val anchorIndex = hit?.index ?: gridState.firstVisibleItemIndex
                        // Where the tile's top must sit so the new layout, shown at the carried
                        // over scale, lines up with what the fingers see right now.
                        val anchorTop = hit?.let { pivotY + (it.offset.y - pivotY) * columns / next }
                        if (densityState.changeDensity(
                                delta = step,
                                anchorIndex = anchorIndex,
                                anchorStableKey = stableKeyAt(anchorIndex),
                                anchorTopPx = anchorTop,
                            )
                        ) {
                            zoom *= next.toFloat() / columns
                            haptics?.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    } else if (fewer == null && onPinchOpen != null && zoom > OpenZoom) {
                        val hit = gridState.layoutInfo.itemAt(densityState.pinchPivot)
                        if (hit != null && onPinchOpen(hit.index)) {
                            opened = true
                            haptics?.performHapticFeedback(HapticFeedbackType.Confirm)
                        }
                    }
                    densityState.pinchScale = rubberBand(
                        zoom,
                        min = if (more == null) 1f else 0f,
                        max = if (fewer == null && onPinchOpen == null) 1f else Float.MAX_VALUE,
                    )
                }
            } while (event.changes.any { it.pressed })
            if (densityState.pinchScale != 1f) {
                settle = launch {
                    animate(
                        initialValue = densityState.pinchScale,
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    ) { value, _ -> densityState.pinchScale = value }
                }
            }
        }
    }
}
    .clipToBounds()
    .graphicsLayer {
        val scale = densityState.pinchScale
        scaleX = scale
        scaleY = scale
        val pivot = densityState.pinchPivot
        transformOrigin = if (size.width > 0f && size.height > 0f) {
            TransformOrigin(pivot.x / size.width, pivot.y / size.height)
        } else {
            TransformOrigin.Center
        }
    }

/** Fraction of the way (in log-zoom) to the next column count at which a pinch commits. */
private const val CommitFraction = 0.6f

/** Zoom past the largest tiles at which the tile under the fingers opens. */
private const val OpenZoom = 1.45f

/** Resists scaling beyond [min]/[max] so a pinch at a density limit feels elastic. */
private fun rubberBand(zoom: Float, min: Float, max: Float): Float = when {
    zoom > max -> max * (zoom / max).pow(0.25f)
    zoom < min -> min * (zoom / min).pow(0.25f)
    else -> zoom
}

// Item offsets start after the top content padding; viewportStartOffset (minus that padding) maps
// the pointer, which is in the grid's own coordinates, onto them.
private fun LazyGridLayoutInfo.itemAt(position: Offset): LazyGridItemInfo? {
    val y = position.y + viewportStartOffset
    return visibleItemsInfo.firstOrNull { item ->
        position.x >= item.offset.x && position.x < item.offset.x + item.size.width &&
            y >= item.offset.y && y < item.offset.y + item.size.height
    }
}
