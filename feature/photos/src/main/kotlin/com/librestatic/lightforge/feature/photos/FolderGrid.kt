package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.TimelineGrouping
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.mutableStateOf
import com.librestatic.lightforge.core.designsystem.LocalMediaGridColumnsChange
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridLayout
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.galleryGridItemAnimation
import com.librestatic.lightforge.core.designsystem.headerInset
import com.librestatic.lightforge.core.designsystem.mediaTileGridLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Where the tiles of a [FolderGrid] are among its items, for whoever turns a position into a photo. */
@Stable
class FolderGridPlaces {
    /** The first of the tiles that go on to the end. */
    var firstTile by mutableIntStateOf(0)
        internal set

    /** The first photo or video. */
    var firstMedia by mutableIntStateOf(0)
        internal set

    internal var items by mutableIntStateOf(0)

    /** The folders right before the photos, which go through with them. */
    internal var folders by mutableIntStateOf(0)

    /** The dates of the photos, and where their titles are when they have them. */
    internal var days by mutableStateOf<GridDays?>(null)
    internal var placed by mutableStateOf<PlacedDays?>(null)
    private var lastPlaced: PlacedDays? = null

    internal fun place(days: GridDays, columns: Int, flows: Boolean): PlacedDays =
        lastPlaced?.takeIf { it.days === days && it.columns == columns && it.flows == flows }
            ?: PlacedDays(days, columns, flows).also { lastPlaced = it }

    /** The tiles that go on to the end are as wide as the grid, one below another. */
    internal var listed by mutableStateOf(false)

    /** Which photo is in this place of the grid; negative for what comes before them and for the titles among them. */
    fun mediaAt(index: Int): Int {
        val at = index - firstMedia
        return if (at < 0) at else placed?.mediaAt(at) ?: at
    }

    /** Where in the grid the photo number [media] is. */
    fun itemOf(media: Int): Int = firstMedia + (placed?.let { it.displayOf(it.days.entryOf(media)) } ?: media)

    /** Where the photo number [media] will be when there are [count] of them with these [days]. */
    fun itemOf(media: Int, count: Int, days: GridDays?): Int {
        val dates = days?.sizedTo(count)?.takeIf { it.starts.isNotEmpty() }
        fun gap(dated: Boolean) = if (dated && folders > 0) 1 else 0
        val first = firstMedia - gap(placed != null) + gap(dates != null)
        return first + (dates?.let { PlacedDays(it, columns, flows).displayOf(it.entryOf(media)) } ?: media)
    }

    internal var columns = 1
    internal var flows = true

    /**
     * What is at [index] in a way that does not depend on the columns, for coming back to it when they change; null
     * where the position itself does not depend on them.
     */
    internal fun anchorAt(index: Int): String? {
        val here = placed ?: return null
        val at = index - firstMedia
        if (at !in 0 until here.size) return null
        val entry = (at until here.size).firstNotNullOfOrNull { display -> here.entryAt(display).takeIf { it >= 0 } } ?: return null
        return entry.toString()
    }

    internal fun itemOfAnchor(anchor: String, columns: Int): Int? {
        val here = lastPlaced ?: return null
        val entry = anchor.toIntOrNull() ?: return null
        return firstMedia + place(here.days, columns, here.flows).displayOf(entry)
    }
}

/** What the titles of the dates do. The numbers are the ones of the photos. */
class GridDayActions(
    /** While something is selected each title selects its photos, or none of them if all were. */
    val selecting: Boolean,
    val isSelected: (media: IntRange) -> Boolean,
    val onSelect: (media: IntRange, selected: Boolean) -> Unit,
)

/** What a [FolderGrid] has, from top to bottom. */
class FolderGridScope internal constructor(
    val layout: MediaGridLayout,
    /** The side of a tile. */
    val tileEdgePx: Int,
    private val grid: LazyGridScope,
    private val places: FolderGridPlaces,
    private val titles: DayTitleLook,
    private val details: Boolean,
) {
    val columns: Int get() = layout.columns

    /** For the content of a [line], to start where the tiles do. */
    val inset: Modifier = Modifier.padding(horizontal = layout.headerInset)

    internal var items = 0
        private set
    internal var firstTile = 0
        private set
    internal var firstMedia = -1
        private set
    internal var listed = false
        private set
    internal var folders = 0
        private set
    internal var days: GridDays? = null
        private set
    internal var placed: PlacedDays? = null
        private set
    private var lineBefore = true

    /** Something as wide as the grid. */
    fun line(key: Any, content: @Composable LazyGridItemScope.() -> Unit) {
        grid.item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
        items++
        lineBefore = true
    }

    /** Folders, or with [media] photos and videos. The ones that arrive, leave or change place do it in sight. */
    fun tiles(
        count: Int,
        key: ((Int) -> Any)?,
        media: Boolean = false,
        /** For photos in order of their dates; null in any other order. */
        days: GridDays? = null,
        dayActions: GridDayActions? = null,
        content: @Composable LazyGridItemScope.(Int) -> Unit,
    ) {
        if (lineBefore) firstTile = items
        val dates = days?.takeIf { media }?.sizedTo(count)
        if (media) {
            folders = items - firstTile
            this.days = dates
        }
        if (dates != null && dates.starts.isNotEmpty()) {
            // Or the first title would go beside the last folder.
            if (folders > 0) {
                grid.item(key = "before-dates", span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier) }
                items++
            }
            dated(places.place(dates, columns, flows = !details), key, dayActions, content)
            return
        }
        lineBefore = false
        listed = false
        if (media) firstMedia = items
        grid.items(count, key = key, contentType = { if (media) "media" else "folder" }) { index ->
            Box(galleryGridItemAnimation(arriving = true), propagateMinConstraints = true) { this@items.content(index) }
        }
        items += count
    }

    private fun dated(
        here: PlacedDays,
        key: ((Int) -> Any)?,
        actions: GridDayActions?,
        content: @Composable LazyGridItemScope.(Int) -> Unit,
    ) {
        lineBefore = false
        listed = false
        firstMedia = items
        placed = here
        val days = here.days
        val zero = items
        grid.items(
            here.size,
            key = { index -> here.mediaAt(index).let { if (it >= 0) key?.invoke(it) ?: it else here.keyOf(index) } },
            span = { index -> GridItemSpan(here.spanAt(index)) },
            contentType = { index -> if (here.mediaAt(index) >= 0) "media" else if (here.entryAt(index) >= 0) "title" else "gap" },
        ) { index ->
            val entry = here.entryAt(index)
            val media = here.mediaAt(index)
            // Several titles can share the line above a row; screen readers meet each one right before its photos.
            val order = if (entry < 0) Modifier else Modifier.semantics {
                isTraversalGroup = true
                traversalIndex = (zero + entry).toFloat()
            }
            Box(galleryGridItemAnimation(arriving = true).then(order), propagateMinConstraints = true) {
                if (media >= 0) {
                    this@items.content(media)
                } else if (entry < 0) {
                    Spacer(Modifier.fillMaxWidth())
                } else {
                    val group = days.groupAt(entry)
                    val photos = days.mediaOf(group)
                    val selected = actions != null && actions.selecting && actions.isSelected(photos)
                    val toggle = if (actions != null && actions.selecting) ({ actions.onSelect(photos, !selected) }) else null
                    val span = here.spanAt(index)
                    if (days.granularity == TimelineGrouping.Day) {
                        TimelineDayTitle(
                            epochDay = days.days[group],
                            look = titles,
                            room = tileEdgePx * span + with(LocalDensity.current) { layout.gap.toPx() } * (span - 1),
                            count = photos.count(),
                            showCount = span > 1 && photos.first != photos.last,
                            groupSelected = selected,
                            onToggleGroup = toggle,
                            menu = actions?.let { DayMenuActions(onSelect = { it.onSelect(photos, true) }, onShare = null, onCreateMemory = null) },
                        )
                    } else {
                        TimelineGroupHeader(
                            epochDay = days.days[group],
                            granularity = days.granularity,
                            leading = zero == 0 && index == 0,
                            count = photos.count(),
                            inset = layout.headerInset,
                            groupSelected = selected,
                            onToggleGroup = toggle,
                        )
                    }
                }
            }
        }
        items += here.size
    }

    /** As [tiles], in a list: each one is as wide as the grid. */
    fun rows(count: Int, key: ((Int) -> Any)?, media: Boolean = false, content: @Composable LazyGridItemScope.(Int) -> Unit) {
        if (lineBefore || !listed) firstTile = items
        lineBefore = false
        listed = true
        if (media) firstMedia = items
        grid.items(count, key = key, span = { GridItemSpan(maxLineSpan) }, contentType = { if (media) "media-row" else "folder-row" }) { index ->
            Box(galleryGridItemAnimation(arriving = true), propagateMinConstraints = true) { this@items.content(index) }
        }
        items += count
    }
}

/**
 * The grid of what a folder has, the same for the folders of the device, for an album and for the ones of a server:
 * the tiles and columns of Photos, the pinch that changes them and the handle that goes quickly through a long list.
 */
@Composable
fun FolderGrid(
    gridState: LazyGridState,
    densityState: TimelineDensityState,
    /** Folders, photos and videos. */
    tileCount: Int,
    modifier: Modifier = Modifier,
    tag: String = "folder-grid",
    places: FolderGridPlaces = remember { FolderGridPlaces() },
    /** The number of columns chosen with two fingers. */
    onColumns: (Int) -> Unit = LocalMediaGridColumnsChange.current ?: {},
    /** False when what is above the tiles needs the whole width, so few tiles do not make the grid narrow. */
    narrowWhenFew: Boolean = true,
    /** False where all is in a list, which has no columns to change. */
    pinches: Boolean = true,
    /** For a pinch that goes on past the largest size; false when that photo cannot be opened now. */
    onPinchOpen: ((media: Int) -> Boolean)? = null,
    /** Input for the whole grid, such as selecting by dragging. */
    gridModifier: Modifier = Modifier,
    /** The first and last photos in sight once the list is still, and the columns. Negative when there is none. */
    onSeen: ((first: Int, last: Int, columns: Int) -> Unit)? = null,
    /**
     * What to show beside the handle for one of the tiles that go on to the end: its date, first letters or size,
     * by what the list is in order of. Null when it is not known yet. Without it there is no handle.
     */
    scrollLabel: ((tile: Int) -> String?)? = null,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = galleryBottomContentPadding(80.dp),
    /** Over the grid. */
    overlay: @Composable BoxScope.(MediaGridLayout) -> Unit = {},
    content: FolderGridScope.() -> Unit,
) {
    val settings = LocalThumbnailTileSettings.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val pinch =
            rememberPinchGrid(
                maxWidth.value.toInt(), gridState, densityState, settings.preferredColumns,
                itemCount = if (places.items > 0) places.items else tileCount,
                onColumns = onColumns,
                onOpen = { index -> places.mediaAt(index).let { it >= 0 && onPinchOpen?.invoke(it) == true } },
                places = places,
            ).takeIf { pinches && !settings.showDetails }
        val few = tileCount.takeIf { narrowWhenFew }
        val layout =
            mediaTileGridLayout(maxWidth, settings.copy(preferredColumns = pinch?.columns ?: settings.preferredColumns), itemCount = few)
        val columns = layout.columns
        val edge = with(LocalDensity.current) { layout.cellSize.roundToPx() }
        val titles = rememberDayTitleLook(layout.cellSize)
        val seen by rememberUpdatedState(onSeen)
        if (onSeen != null) {
            LaunchedEffect(gridState, tileCount, columns) {
                snapshotFlow {
                        val visible = gridState.layoutInfo.visibleItemsInfo
                        val first = visible.firstNotNullOfOrNull { item -> places.mediaAt(item.index).takeIf { it >= 0 } } ?: return@snapshotFlow null
                        first to visible.asReversed().firstNotNullOf { item -> places.mediaAt(item.index).takeIf { it >= 0 } }
                    }
                    .collectLatest {
                        // Not for what only goes by.
                        delay(SeenMillis)
                        seen?.invoke(it?.first ?: -1, it?.second ?: -1, columns)
                    }
            }
        }
        AdaptiveMediaGrid(
            state = gridState,
            layout = layout,
            itemCount = few,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            gridModifier = (pinch?.modifier ?: Modifier).testTag(tag).then(gridModifier),
        ) {
            val scope = FolderGridScope(layout, edge, this, places, titles, settings.showDetails)
            scope.content()
            places.firstTile = scope.firstTile
            places.firstMedia = if (scope.firstMedia >= 0) scope.firstMedia else scope.items
            places.items = scope.items
            places.folders = scope.folders
            places.days = scope.days
            places.placed = scope.placed
            places.columns = columns
            places.flows = !settings.showDetails
            places.listed = scope.listed
        }
        if (scrollLabel != null) {
            GridScrubber(gridState, places, if (places.listed) 1 else columns, scrollLabel, Modifier.fillMaxSize(), topPadding, bottomPadding)
        }
        overlay(layout)
    }
}

private const val SeenMillis = 250L
