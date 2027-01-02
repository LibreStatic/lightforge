package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filter
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.layout.boundsInWindow
import com.librestatic.lightforge.core.model.MediaKey
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.designsystem.GalleryGridMetrics
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.MediaSelectionOverlay
import com.librestatic.lightforge.core.designsystem.RetainGridThumbnailViewport
import com.librestatic.lightforge.core.designsystem.VideoDurationBadge
import com.librestatic.lightforge.core.designsystem.lazyGridDragSelection
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailPrefetchCandidate
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveIconButton
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySelectionAction
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.MediaClickModifiers
import com.librestatic.lightforge.core.designsystem.MediaSelectionAffordance
import com.librestatic.lightforge.core.designsystem.MediaTileContextMenu
import com.librestatic.lightforge.core.designsystem.mediaGridLayout
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.designsystem.mediaTileInput
import com.librestatic.lightforge.core.designsystem.mediaTileSemantics
import com.librestatic.lightforge.core.designsystem.rememberMediaTileMenuState
import com.librestatic.lightforge.core.designsystem.selectionRange
import com.librestatic.lightforge.core.designsystem.galleryGridItemAnimation
import com.librestatic.lightforge.core.preferences.MaxGridColumns
import com.librestatic.lightforge.core.preferences.MinGridColumns

/** One-shot input-focus request. Real TalkBack focus requires separate device acceptance. */
data class TimelineFocusReturn(val key: MediaKey, val token: Long)

@Composable
fun AdaptivePagedPhotosTimeline(
    entries: LazyPagingItems<TimelineEntry>,
    thumbnailLoader: ThumbnailLoader,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    densityState: TimelineDensityState = rememberTimelineDensityState(),
    onMediaClick: (TimelineMedia) -> Unit = {},
    onMediaSelectionChange: (TimelineMedia, Boolean) -> Unit = { _, _ -> },
    preferredColumns: Int? = null,
    cropThumbnails: Boolean = true,
    onDensityChange: ((Int) -> Unit)? = null,
    isMediaSelected: (TimelineMedia) -> Boolean = { false },
    /** 1-based pick order for a selection whose order matters (e.g. Create PDF); null (the
     * default) keeps the plain checkmark badge. */
    selectionOrder: (TimelineMedia) -> Int? = { null },
    focusReturn: TimelineFocusReturn? = null,
    onFocusReturnConsumed: (TimelineFocusReturn) -> Unit = {},
    /** Day histogram of the whole timeline; null (the default) hides the date scrubber. */
    scrubberIndex: TimelineIndex? = null,
    onScrubberJump: (TimelineAnchor?) -> Unit = {},
    /** True while any media is selected: taps toggle and every tile shows its check circle. */
    selectionMode: Boolean = false,
    /** Ctrl+A and the tile context menu; null hides "Select all". */
    onSelectAll: (() -> Unit)? = null,
    /** Esc while selecting; null leaves Esc to the window. */
    onClearSelection: (() -> Unit)? = null,
    /** Room above the first row for a header the caller draws over the grid; it scrolls away with the rows. */
    topContentPadding: Dp = 0.dp,
    /** Day header menu "Select day"; null hides the entry. Receives the day's epoch day. */
    onSelectDay: ((Long) -> Unit)? = null,
    /** Day header menu "Share day"; null hides the entry. */
    onShareDay: ((Long) -> Unit)? = null,
    /** Day header menu "Create memory from day"; null hides the entry. */
    onCreateMemoryFromDay: ((Long) -> Unit)? = null,
) {
    var scrubbing by remember { mutableStateOf(false) }
    var fastScrub by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val widthDp = maxWidth.value.toInt()
        // Seed once from the persisted preference BEFORE deriving columns so the
        // first frame already shows the stored density; afterwards the density
        // state owns the value and gestures/buttons change it freely.
        densityState.seedFromPreferredColumns(preferredColumns, widthDp)
        val columns = densityState.columns(widthDp)
        if (onDensityChange != null) {
            // Persist only deliberate pinch/button changes; the automatic width-driven
            // default must not be frozen into an explicit preference.
            LaunchedEffect(columns) {
                if (densityState.userAdjusted && columns in MinGridColumns..MaxGridColumns) onDensityChange(columns)
            }
        }
        // Wide windows let short days share rows; below that the plan is null and nothing changes.
        val groupCounts = remember(scrubberIndex) { scrubberIndex?.let(::TimelineGroupCounts) }
        // The cell as drawn: the edge padding and the gaps are not room for a header.
        val cellWidth = (maxWidth - mediaGridLayout(maxWidth).startPadding * 2 -
            GalleryGridMetrics.Gap * (columns - 1)) / columns
        val packMinSlot = timelinePackMinSlot(cellWidth.value.coerceAtLeast(1f), GalleryGridMetrics.Gap.value)
        // Without day counts nothing packs, so a resize must not count as a layout change.
        val packs = groupCounts != null &&
            widthDp >= TimelinePackMinWidthDp && columns >= TimelinePackMinColumns
        // How the window packs days, apart from the data: a change here moves items like a column change.
        val packingKey = if (packs) packMinSlot else 0
        val planner = remember(columns, groupCounts, packMinSlot, packs) {
            if (groupCounts != null && packs) {
                TimelinePlanner(columns, packMinSlot) { day -> groupCounts.count(day, TimelineGrouping.Day) }
            } else null
        }
        val leadingIndex = state.firstVisibleItemIndex
        densityState.prepareColumnChange(
            columns = columns,
            packingKey = packingKey,
            index = leadingIndex,
            // The old layout still says what the person is looking at; a filler falls through to the next entry.
            stableKey = state.leadingEntryKey() ?: if (leadingIndex < entries.itemCount) {
                val snapshot = entries.itemSnapshotList
                snapshot.anchorKeyAt(planner.planOf(snapshot), leadingIndex)
            } else {
                null
            },
        )
        // The same edge margins as every other media grid; the pinch level only picks the columns.
        val edge = mediaGridLayout(maxWidth).startPadding
        val sizePx = with(LocalDensity.current) {
            ((maxWidth - edge * 2 - GalleryGridMetrics.Gap * (columns - 1)) / columns).roundToPx()
        }.coerceAtLeast(1)
        PagedPhotosTimeline(
            entries = entries,
            thumbnailLoader = thumbnailLoader,
            columns = columns,
            thumbnailSizePx = sizePx,
            modifier = Modifier.fillMaxWidth(),
            state = state,
            densityState = densityState,
            onMediaClick = onMediaClick,
            onMediaSelectionChange = onMediaSelectionChange,
            cropThumbnails = cropThumbnails,
            isMediaSelected = isMediaSelected,
            selectionOrder = selectionOrder,
            focusReturn = focusReturn,
            onFocusReturnConsumed = onFocusReturnConsumed,
            scrubbing = scrubbing,
            deferThumbnails = fastScrub,
            horizontalPadding = edge,
            topContentPadding = topContentPadding,
            selectionMode = selectionMode,
            groupCounts = groupCounts,
            planner = planner,
            packingKey = packingKey,
            onSelectAll = onSelectAll,
            onClearSelection = onClearSelection,
            onSelectDay = onSelectDay,
            onShareDay = onShareDay,
            onCreateMemoryFromDay = onCreateMemoryFromDay,
        )
        if (scrubberIndex != null && !scrubberIndex.isEmpty) {
            TimelineScrubber(
                entries = entries,
                gridState = state,
                index = scrubberIndex,
                planner = planner,
                onJump = onScrubberJump,
                onScrubbingChange = { scrubbing = it },
                onFastScrubChange = { fastScrub = it },
                thumbnailLoader = thumbnailLoader,
                // The track starts below whatever part of the header is still on screen.
                modifier = Modifier.layout { measurable, constraints ->
                    val inset = (topContentPadding.roundToPx() - state.headerScrollPx()).coerceAtLeast(0)
                    val placeable = measurable.measure(constraints.offset(vertical = -inset))
                    layout(placeable.width, placeable.height) { placeable.place(0, inset) }
                },
            )
        }
    }
}

@Composable
fun PagedPhotosTimeline(
    entries: LazyPagingItems<TimelineEntry>,
    thumbnailLoader: ThumbnailLoader,
    columns: Int,
    thumbnailSizePx: Int,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    densityState: TimelineDensityState? = null,
    onMediaClick: (TimelineMedia) -> Unit = {},
    onMediaSelectionChange: (TimelineMedia, Boolean) -> Unit = { _, _ -> },
    cropThumbnails: Boolean = true,
    isMediaSelected: (TimelineMedia) -> Boolean = { false },
    selectionOrder: (TimelineMedia) -> Int? = { null },
    focusReturn: TimelineFocusReturn? = null,
    onFocusReturnConsumed: (TimelineFocusReturn) -> Unit = {},
    /**
     * True while the scrubber owns the position: its handle is dragged or a jump has not landed yet.
     * It counts as the user taking over, and the scrubber alone places the grid meanwhile.
     */
    scrubbing: Boolean = false,
    /** True while the scrubber moves fast: tiles keep their placeholders and nothing is decoded. */
    deferThumbnails: Boolean = false,
    /** Edge margin on both sides of the grid; headers align their text with it. */
    horizontalPadding: Dp = 0.dp,
    /** Space above the first row (a header overlaid by the caller). */
    topContentPadding: Dp = 0.dp,
    selectionMode: Boolean = false,
    /** Item counts for the date headers; null hides the counts. */
    groupCounts: TimelineGroupCounts? = null,
    /** Lets short days share rows on wide windows; null (the default) keeps one day per block of rows. */
    planner: TimelinePlanner? = null,
    /** How the window packs days; a change restores the leading entry like a column change. */
    packingKey: Int = 0,
    onSelectAll: (() -> Unit)? = null,
    onClearSelection: (() -> Unit)? = null,
    /** Day header menu "Select day"; null hides the entry. Receives the day's epoch day. */
    onSelectDay: ((Long) -> Unit)? = null,
    /** Day header menu "Share day"; null hides the entry. */
    onShareDay: ((Long) -> Unit)? = null,
    /** Day header menu "Create memory from day"; null hides the entry. */
    onCreateMemoryFromDay: ((Long) -> Unit)? = null,
) {
    require(columns > 0 && thumbnailSizePx > 0)
    val localToday = rememberLocalToday()
    // Shift-click extends from the last tile the user clicked or toggled, by stable key so the
    // anchor survives paging.
    var rangeAnchorKey by remember { mutableStateOf<String?>(null) }
    // Ranges follow what the grid shows: [index] and the anchor are grid indices.
    fun extendSelectionTo(index: Int, media: TimelineMedia) {
        val snapshot = entries.itemSnapshotList
        val plan = planner.planOf(snapshot)
        val anchorSource = rangeAnchorKey?.let { key -> snapshot.indexOfFirst { it?.stableKey == key } } ?: -1
        val anchor = if (anchorSource < 0) -1 else plan?.displayOf(anchorSource) ?: anchorSource
        if (anchor < 0) {
            onMediaSelectionChange(media, !isMediaSelected(media))
        } else {
            selectionRange(anchor, index, { snapshot.entryAtDisplay(plan, it) }) { (it as? TimelineEntry.Media)?.value }
                .forEach { if (!isMediaSelected(it)) onMediaSelectionChange(it, true) }
        }
        rangeAnchorKey = snapshot.entryAtDisplay(plan, index)?.stableKey
    }
    /** Loaded media of the group whose header sits at snapshot index [headerIndex]; a day's rows stay contiguous there. */
    fun groupMedia(headerIndex: Int, snapshot: List<TimelineEntry?>): List<TimelineMedia> {
        val result = mutableListOf<TimelineMedia>()
        var index = headerIndex + 1
        while (index < snapshot.size) {
            val entry = snapshot[index] ?: break
            if (entry !is TimelineEntry.Media) break
            result += entry.value
            index++
        }
        return result
    }
    val focusSnapshot = entries.itemSnapshotList
    LaunchedEffect(focusReturn, state.isScrollInProgress, focusSnapshot, entries.loadState) {
        val request = focusReturn ?: return@LaunchedEffect
        // Never steal focus later after a user scroll or a fully loaded source disappears.
        val sourceMissing = focusSnapshot.items.isNotEmpty() &&
            entries.loadState.refresh is androidx.paging.LoadState.NotLoading &&
            (entries.loadState.prepend as? androidx.paging.LoadState.NotLoading)?.endOfPaginationReached == true &&
            (entries.loadState.append as? androidx.paging.LoadState.NotLoading)?.endOfPaginationReached == true &&
            focusSnapshot.items.none { (it as? TimelineEntry.Media)?.value?.key == request.key }
        if (state.isScrollInProgress || sourceMissing) onFocusReturnConsumed(request)
    }
    var userScrolled by rememberSaveable { mutableStateOf(false) }
    if (scrubbing && !userScrolled) userScrolled = true
    PinTimelineToNewestUntilUserScrolls(state, columns, focusReturn, userScrolled) { userScrolled = true }
    // Mid-scrub the scrubber re-places the grid on every page; a second correction would fight it.
    KeepLeadingRowAcrossPrepends(state, entries, planner, columns to packingKey, enabled = userScrolled && !scrubbing)
    // The pointer handler survives column changes, including multiple steps in one pinch.
    val pinchPlanner by rememberUpdatedState(planner)
    val pinchEntries by rememberUpdatedState(entries)
    val openFromPinch by rememberUpdatedState(onMediaClick)
    val entrance = rememberGridEntrance(state, columns, hasItems = { entries.itemCount > 0 })
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = topContentPadding,
            bottom = com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding(),
        ),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(GalleryGridMetrics.Gap),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(GalleryGridMetrics.Gap),
        modifier = (if (densityState == null) modifier else
        modifier.timelinePinchDensity(
            densityState,
            state,
            stableKeyAt = { index ->
                val snapshot = pinchEntries.itemSnapshotList
                snapshot.anchorKeyAt(pinchPlanner.planOf(snapshot), index)
            },
            haptics = androidx.compose.ui.platform.LocalHapticFeedback.current,
            onPinchOpen = { index ->
                val snapshot = pinchEntries.itemSnapshotList
                val media = (snapshot.entryAtDisplay(pinchPlanner.planOf(snapshot), index) as? TimelineEntry.Media)?.value
                if (media != null) openFromPinch(media)
                media != null
            },
        ))
            .lazyGridDragSelection(
                state = state,
                itemAtIndex = { index ->
                    val snapshot = entries.itemSnapshotList
                    (snapshot.entryAtDisplay(planner.planOf(snapshot), index) as? TimelineEntry.Media)?.value
                },
                itemKey = { it.key },
                isSelected = isMediaSelected,
                onSelectionChange = { media, selected ->
                    userScrolled = true
                    onMediaSelectionChange(media, selected)
                },
            )
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.key == Key.A && (event.isCtrlPressed || event.isMetaPressed) && onSelectAll != null -> {
                        onSelectAll(); true
                    }
                    event.key == Key.Escape && selectionMode && onClearSelection != null -> {
                        onClearSelection(); true
                    }
                    else -> false
                }
            }
            .testTag("timeline_grid")
            .semantics { testTagsAsResourceId = true },
    ) {
        // Key, span and content read the snapshot the plan was built for, never a newer one.
        val snapshot = entries.itemSnapshotList
        val plan = planner.planOf(snapshot)
        items(
            count = plan?.size ?: entries.itemCount,
            key = { index ->
                if (plan?.isFiller(index) == true) {
                    FillerKey + (if (plan.isHeaderFiller(index)) "head:" else "tiles:") +
                        (snapshot.getOrNull(plan.fillerOwner(index))?.stableKey ?: index)
                } else {
                    snapshot.getOrNull(plan?.sourceAt(index) ?: index)?.stableKey ?: "unloaded:$index"
                }
            },
            span = { index ->
                if (plan != null) GridItemSpan(plan.spanAt(index))
                else if (snapshot.getOrNull(index) is TimelineEntry.DayHeader) GridItemSpan(maxLineSpan)
                else GridItemSpan(1)
            },
            contentType = { index ->
                if (plan?.isFiller(index) == true) "filler"
                else snapshot.getOrNull(plan?.sourceAt(index) ?: index)?.javaClass?.simpleName ?: "unloaded"
            },
        ) { index ->
            val sourceIndex = plan?.sourceAt(index) ?: index
            // Screen readers keep the timeline's order (each day, then its tiles) even when headers share a row.
            val order = if (plan == null || sourceIndex < 0) Modifier else Modifier.semantics {
                isTraversalGroup = true
                traversalIndex = sourceIndex.toFloat()
            }
            Box(galleryGridItemAnimation().gridEntrance(entrance, index).then(order)) {
                // A previous layout can still request an index after Paging publishes fewer rows.
                // Reading the live list asks Paging to load; what is drawn comes from the same snapshot as its key.
                if (sourceIndex in 0 until entries.itemCount) entries[sourceIndex]
                when (val entry = snapshot.getOrNull(sourceIndex)) {
                    is TimelineEntry.DayHeader -> {
                        val group = if (selectionMode) groupMedia(sourceIndex, snapshot) else emptyList()
                        val groupSelected = group.isNotEmpty() && group.all(isMediaSelected)
                        TimelineDayHeader(
                            epochDay = entry.epochDay,
                            granularity = entry.granularity,
                            today = localToday,
                            leading = plan?.inFirstRow(index) ?: (index == 0),
                            count = groupCounts?.count(entry.epochDay, entry.granularity),
                            inset = (GallerySpacing.Md - horizontalPadding).coerceAtLeast(0.dp),
                            groupSelected = groupSelected,
                            onToggleGroup = if (selectionMode && group.isNotEmpty()) {
                                { group.forEach { if (isMediaSelected(it) == groupSelected) onMediaSelectionChange(it, !groupSelected) } }
                            } else null,
                            dayMenu = if (entry.granularity == TimelineGrouping.Day &&
                                (onSelectDay != null || onShareDay != null || onCreateMemoryFromDay != null)
                            ) {
                                DayMenuActions(
                                    onSelect = onSelectDay?.let { select -> { select(entry.epochDay) } },
                                    onShare = onShareDay?.let { share -> { share(entry.epochDay) } },
                                    onCreateMemory = onCreateMemoryFromDay?.let { create -> { create(entry.epochDay) } },
                                )
                            } else null,
                        )
                    }
                    is TimelineEntry.Media -> TimelineThumbnail(
                        entry = entry,
                        loader = thumbnailLoader,
                        sizePx = thumbnailSizePx,
                        onClick = {
                            rangeAnchorKey = entry.stableKey
                            onMediaClick(entry.value)
                        },
                        onLongClick = {
                            rangeAnchorKey = entry.stableKey
                            onMediaSelectionChange(entry.value, !isMediaSelected(entry.value))
                        },
                        onPointerClick = { modifiers ->
                            when {
                                modifiers.extend -> extendSelectionTo(index, entry.value)
                                modifiers.toggle -> {
                                    rangeAnchorKey = entry.stableKey
                                    onMediaSelectionChange(entry.value, !isMediaSelected(entry.value))
                                }
                                else -> {
                                    rangeAnchorKey = entry.stableKey
                                    onMediaClick(entry.value)
                                }
                            }
                        },
                        selectionMode = selectionMode,
                        onSelectAll = onSelectAll,
                        cropToFill = cropThumbnails,
                        selected = isMediaSelected(entry.value),
                        selectionOrder = selectionOrder(entry.value),
                        focusReturn = focusReturn?.takeIf { request ->
                            !state.isScrollInProgress && request.key == entry.value.key &&
                                state.layoutInfo.visibleItemsInfo.any { it.index == index }
                        },
                        onFocusReturnConsumed = onFocusReturnConsumed,
                        deferLoad = deferThumbnails,
                    )
                    null -> if (plan?.isFiller(index) == true) {
                        // The selection brush needs a hit index even over an empty tile slot.
                        // Never stretch the shorter header row to tile height.
                        val slot = Modifier.fillMaxWidth()
                        Spacer(
                            if (plan.isTileGap(index)) slot.height(with(LocalDensity.current) { thumbnailSizePx.toDp() })
                            else slot,
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                    }
                }
            }
        }
    }
    RetainGridThumbnailViewport(
        state = state,
        loader = thumbnailLoader,
        columns = columns,
        itemCount = planner.planOf(entries.itemSnapshotList)?.size ?: entries.itemCount,
        contentKey = entries.itemSnapshotList,
        paused = deferThumbnails,
        // A scrub can land anywhere, so the settled window reaches both ways.
        aheadRows = 2,
        behindRows = 1,
        itemAtIndex = { index ->
            val snapshot = entries.itemSnapshotList
            val media = (snapshot.entryAtDisplay(planner.planOf(snapshot), index) as? TimelineEntry.Media)?.value ?: return@RetainGridThumbnailViewport null
            ThumbnailPrefetchCandidate(
                request = media.thumbnailRequest(thumbnailSizePx),
                sourceWidth = media.width,
                sourceHeight = media.height,
                distanceFromViewportCenter = 0,
            )
        },
    )
    if (densityState != null) {
        PreserveTimelineAnchor(
            densityState = densityState,
            gridState = state,
            columns = columns,
            packingKey = packingKey,
            itemCount = planner.planOf(entries.itemSnapshotList)?.size ?: entries.itemCount,
            resolveStableKey = { stableKey ->
                val snapshot = entries.itemSnapshotList
                val loadedIndex = snapshot.items.indexOfFirst { it.stableKey == stableKey }
                if (loadedIndex < 0) null else {
                    val sourceIndex = snapshot.placeholdersBefore + loadedIndex
                    planner.planOf(snapshot)?.displayOf(sourceIndex) ?: sourceIndex
                }
            },
        )
    }
}

@Composable
private fun TimelineDayHeader(
    epochDay: Long,
    granularity: TimelineGrouping,
    today: State<LocalDate>,
    leading: Boolean = false,
    count: Int? = null,
    inset: Dp = GallerySpacing.Lg,
    groupSelected: Boolean = false,
    onToggleGroup: (() -> Unit)? = null,
    dayMenu: DayMenuActions? = null,
) {
    val locale = LocalConfiguration.current.locales[0]
    val date = LocalDate.ofEpochDay(epochDay)
    val text = when (granularity) {
        TimelineGrouping.Day -> dayLabelText(date, today.value)
        TimelineGrouping.Month -> date.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
        TimelineGrouping.Year -> date.year.toString()
    }
    Row(
        Modifier
            .fillMaxWidth()
            // The chrome above already spaces the grid's first row; extra room here only shows at the top.
            .padding(start = inset, end = if (onToggleGroup != null || dayMenu != null) 0.dp else inset, top = if (leading) 0.dp else GallerySpacing.Sm)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Date and count take the line; the group toggle stays pinned at the end. They share a baseline
        // because their text sizes differ.
        Row(Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).alignByBaseline().semantics { heading() },
            )
            if (count != null) {
                Text(
                    text = " · " + pluralStringResource(R.plurals.timeline_group_count, count, count),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        if (onToggleGroup != null) {
            val description = stringResource(
                if (groupSelected) R.string.timeline_deselect_group else R.string.timeline_select_group,
                text,
            )
            GalleryExpressiveIconButton(onClick = onToggleGroup) {
                Icon(
                    if (groupSelected) GalleryIcons.CheckCircle else GalleryIcons.Unchecked,
                    contentDescription = description,
                    tint = if (groupSelected) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current,
                )
            }
        }
        if (dayMenu != null) TimelineDayMenu(dayMenu)
    }
}

/** What the day header's overflow menu can do; a null action hides its entry. */
private class DayMenuActions(
    val onSelect: (() -> Unit)?,
    val onShare: (() -> Unit)?,
    val onCreateMemory: (() -> Unit)?,
)

@Composable
private fun TimelineDayMenu(actions: DayMenuActions) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        GalleryExpressiveIconButton(onClick = { expanded = true }, modifier = Modifier.testTag("timeline_day_menu")) {
            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.timeline_day_options))
        }
        GalleryDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.onSelect?.let { select ->
                GalleryMenuItem(
                    text = stringResource(R.string.timeline_day_select),
                    icon = GalleryIcons.CheckCircle,
                    onClick = { expanded = false; select() },
                    testTag = "timeline_day_select",
                )
            }
            actions.onShare?.let { share ->
                GalleryMenuItem(
                    text = stringResource(R.string.timeline_day_share),
                    icon = GalleryIcons.Share,
                    onClick = { expanded = false; share() },
                    testTag = "timeline_day_share",
                )
            }
            actions.onCreateMemory?.let { create ->
                GalleryMenuItem(
                    text = stringResource(R.string.timeline_day_create_memory),
                    icon = GalleryIcons.AutoAwesome,
                    onClick = { expanded = false; create() },
                    testTag = "timeline_day_create_memory",
                )
            }
        }
    }
}

@Composable
private fun TimelineThumbnail(
    entry: TimelineEntry.Media,
    loader: ThumbnailLoader,
    sizePx: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPointerClick: (MediaClickModifiers) -> Unit = { onClick() },
    selectionMode: Boolean = false,
    onSelectAll: (() -> Unit)? = null,
    cropToFill: Boolean = true,
    selected: Boolean = false,
    selectionOrder: Int? = null,
    focusReturn: TimelineFocusReturn? = null,
    onFocusReturnConsumed: (TimelineFocusReturn) -> Unit = {},
    deferLoad: Boolean = false,
) {
    val inputFocusRequester = remember(entry.value.key) { FocusRequester() }
    var placedVisible by remember(entry.value.key, focusReturn) { mutableStateOf(false) }
    LaunchedEffect(focusReturn, placedVisible) {
        val request = focusReturn ?: return@LaunchedEffect
        if (placedVisible) {
            // This drives the clickable's real input focus, never fabricated accessibility state.
            if (inputFocusRequester.requestFocus()) onFocusReturnConsumed(request)
        }
    }
    val stack = entry.value.stack
    val isVideo = entry.value.kind == MediaKind.Video
    val longPressLabel = stack?.let { stringResource(R.string.timeline_stack_select, it.count) }
    val contentDescription = if (stack != null) {
        stringResource(R.string.timeline_stack_description, stack.count)
    } else if (isVideo) {
        videoDurationDescription(entry.value.durationMillis, entry.value.detailsPending)
    } else {
        stringResource(R.string.photo_thumbnail_description)
    }.let { base ->
        // One tile node: badges are folded into the label instead of separate a11y nodes (R-06).
        com.librestatic.lightforge.core.designsystem.mediaTileDescription(
            base, entry.value.isFavorite, entry.value.displayName, isVideo,
        )
    }.let { label ->
        // The date tells otherwise identical "Photo" tiles apart while swiping through a day.
        mediaTileDate(entry.value.timelineSortMillis)?.let { "$label, $it" } ?: label
    }
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val menu = rememberMediaTileMenuState()
    val density = LocalDensity.current
    val request = entry.value.thumbnailRequest(sizePx)
    val bitmap by key(request, loader) { produceState(loader.cached(request), deferLoad) {
        // A stack keeps its stable grid key when its cover changes; key() above starts a fresh
        // state for the new request. Within one request, toggling a fast scrub restarts this
        // producer, and a tile that already shows its bitmap keeps it even if the cache evicted it.
        value = loader.cached(request) ?: value
        // A fast scrub only shows what is already decoded; the rest waits for the finger to rest.
        if (value == null && !deferLoad) {
            try { value = loader.load(request) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { value = null }
        }
    } }
    val loaded = bitmap
    val cellModifier = modifier
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(GalleryShapes.Thumbnail)
        .testTag("media_${entry.value.key.volumeName}_${entry.value.key.mediaStoreId}")
        // One node: label, selected state, open/select actions named for TalkBack.
        .mediaTileSemantics(
            description = contentDescription,
            selected = selected,
            selectionMode = selectionMode,
            onOpen = onClick,
            onToggleSelection = onLongClick,
            longPressLabel = longPressLabel,
        )
        // Only a pending focus return needs placement; the callback runs every scrolled frame.
        .then(
            if (focusReturn == null) Modifier else Modifier.onGloballyPositioned { coordinates ->
                placedVisible = coordinates.isAttached && !coordinates.boundsInWindow().isEmpty
            },
        )
        .focusRequester(inputFocusRequester)
        .mediaTileInput(
            interactionSource = interactionSource,
            onClick = onPointerClick,
            onSecondaryClick = { position ->
                menu.open(with(density) { DpOffset(position.x.toDp(), position.y.toDp() - sizePx.toDp()) })
            },
        )
    Box(cellModifier) {
        if (loaded == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
            )
        } else {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                contentScale = if (cropToFill) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize().testTag(
                    "timeline-image-loaded-${entry.value.key.volumeName}_${entry.value.key.mediaStoreId}"),
            )
        }
        if (!isVideo && stack == null && !entry.value.isHiddenOverlay) {
            com.librestatic.lightforge.core.designsystem.AnimatedMediaTile(
                uri = com.librestatic.lightforge.core.designsystem.mediaStoreImageUri(
                    entry.value.key.volumeName, entry.value.key.mediaStoreId,
                ),
                displayName = entry.value.displayName,
                sizePx = sizePx,
            )
        }
        com.librestatic.lightforge.core.designsystem.MediaTileBadges(
            isFavorite = entry.value.isFavorite,
            displayName = entry.value.displayName,
            isVideo = isVideo,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
        )
        if (entry.value.isHiddenOverlay) {
            // Not in the library: it comes from a hidden folder, so say so on the tile.
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).testTag("hidden_item_badge"),
            ) {
                androidx.compose.material3.Icon(
                    GalleryIcons.VisibilityOff,
                    contentDescription = stringResource(R.string.timeline_hidden_item),
                    modifier = Modifier.padding(4.dp).size(14.dp),
                )
            }
        }
        if (isVideo) {
            VideoDurationBadge(
                durationMillis = entry.value.durationMillis,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                pending = entry.value.detailsPending,
            )
        }
        if (stack != null) {
            androidx.compose.material3.Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = GalleryShapes.Badge,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                    .testTag("timeline-stack-${stack.id}"),
            ) {
                androidx.compose.foundation.layout.Row(
                    Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                ) {
                    androidx.compose.material3.Icon(com.librestatic.lightforge.core.designsystem.GalleryIcons.Album,
                        null, Modifier.size(14.dp))
                    Text(stack.count.toString(), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        MediaSelectionOverlay(selected, order = selectionOrder, shape = GalleryShapes.Thumbnail)
        // Hollow circle on every tile while selecting, and on hover so a mouse can start a selection.
        MediaSelectionAffordance(
            visible = !selected && (selectionMode || hovered),
            onToggle = if (selectionMode) null else onLongClick,
        )
        if (menu.expanded) {
            val open = stringResource(com.librestatic.lightforge.core.designsystem.R.string.media_tile_action_open)
            val toggle = stringResource(
                if (selected) com.librestatic.lightforge.core.designsystem.R.string.media_tile_action_deselect
                else com.librestatic.lightforge.core.designsystem.R.string.media_tile_action_select,
            )
            val selectAll = stringResource(R.string.timeline_menu_select_all)
            MediaTileContextMenu(
                expanded = true,
                onDismiss = menu::dismiss,
                offset = menu.offset,
                actions = buildList {
                    // While selecting, a plain tap toggles, so "Open" would not do what it says.
                    if (!selectionMode) add(GallerySelectionAction(open, GalleryIcons.OpenInNew, onClick, testTag = "tile_menu_open"))
                    add(GallerySelectionAction(toggle, GalleryIcons.CheckCircle, onLongClick, testTag = "tile_menu_select"))
                    if (onSelectAll != null) add(GallerySelectionAction(selectAll, GalleryIcons.SelectAll, onSelectAll))
                },
            )
        }
    }
}

private fun TimelineMedia.thumbnailRequest(sizePx: Int) = ThumbnailRequest(
    mediaKey = key,
    generationModified = generationModified,
    widthPx = sizePx,
    heightPx = sizePx,
)

/**
 * Keeps a freshly shown timeline on its newest row while newer rows arrive above an early
 * partial page (first grant, initial scan). The grid anchors on its first visible key, so an
 * insertion at the top would otherwise leave it scrolled down one or more days (Z-01). Any move
 * away from the top that the user did not make is undone; once the user scrolls, pinches,
 * drag-selects or returns from a viewer with a focus target, the position is theirs.
 */
@Composable
private fun PinTimelineToNewestUntilUserScrolls(
    state: LazyGridState,
    columns: Int,
    focusReturn: TimelineFocusReturn?,
    userScrolled: Boolean,
    onUserScrolled: () -> Unit,
) {
    val initialColumns = rememberSaveable { columns }
    if (!userScrolled && (focusReturn != null || columns != initialColumns)) onUserScrolled()
    // Any scroll we did not start (drag, fling, wheel, keyboard, accessibility) hands over.
    var pinning by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress && !pinning }
            .filter { it }
            .collect { onUserScrolled() }
    }
    val pinned by rememberUpdatedState(!userScrolled)
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex }
            .filter { it > 0 }
            .collect { index ->
                if (pinned) {
                    android.util.Log.i(PinLogTag, "Timeline moved to index $index without a user scroll; pinning to newest")
                    pinning = true
                    try {
                        state.scrollToItem(0)
                    } finally {
                        pinning = false
                    }
                }
            }
    }
}

/**
 * Keeps the leading row on screen when Paging publishes rows above it. The grid follows its first
 * visible key by itself only within a window of a few hundred items, and a jump lands on a page
 * that at once grows two prepends taller than that, which left the grid on an unrelated day.
 * Only a new page snapshot or new day counts are corrected; the user's own scrolling moves the key freely.
 */
@Composable
private fun KeepLeadingRowAcrossPrepends(
    state: LazyGridState,
    entries: LazyPagingItems<TimelineEntry>,
    planner: TimelinePlanner?,
    windowLayout: Any,
    enabled: Boolean,
) {
    val active by rememberUpdatedState(enabled)
    // Keep the remembered key if a prepend also replaces the day counts.
    val currentPlanner by rememberUpdatedState(planner to windowLayout)
    LaunchedEffect(state, entries) {
        var lastSnapshot: Any? = null
        var lastPlanner: TimelinePlanner? = null
        var lastWindowLayout: Any? = null
        var lastKey: String? = null
        var lastOffset = 0
        snapshotFlow {
            Triple(entries.itemSnapshotList, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) to currentPlanner
        }.collect { (viewport, current) ->
            val (snapshot, index, offset) = viewport
            val (layout, window) = current
            // New day counts repack an unchanged snapshot. Column and width changes restore elsewhere.
            val repacked = layout !== lastPlanner && window == lastWindowLayout
            val moveExpected = snapshot !== lastSnapshot || repacked
            lastPlanner = layout
            lastWindowLayout = window
            val plan = layout.planOf(snapshot)
            val key = snapshot.anchorKeyAt(plan, index)
            val remembered = lastKey
            if (active && moveExpected && remembered != null && key != remembered &&
                !state.isScrollInProgress
            ) {
                val moved = snapshot.items.indexOfFirst { it.stableKey == remembered }
                if (moved >= 0) {
                    lastSnapshot = snapshot
                    val sourceIndex = snapshot.placeholdersBefore + moved
                    state.scrollToItem(plan?.displayOf(sourceIndex) ?: sourceIndex, lastOffset)
                    return@collect
                }
            }
            lastSnapshot = snapshot
            lastKey = key
            lastOffset = offset
        }
    }
}

private const val FillerKey = "filler:"

/** Key of the first real entry on screen; fillers and off-screen items are not anchors. */
internal fun LazyGridState.leadingEntryKey(): String? = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
    val first = firstVisibleItemIndex
    layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { item ->
        (item.key as? String)?.takeUnless {
            item.index < first || it.startsWith(FillerKey) || it.startsWith("unloaded:")
        }
    }
}

private const val PinLogTag = "LightforgeLibrary"

/**
 * Staggered arrival for the tiles of a grid's first paint. The clock starts once the grid has laid
 * out items and restarts whenever the grid is composed from scratch; tiles that appear later while
 * scrolling are already past it and show at once. Skipped when system animations are off.
 */
@Stable
private class GridEntrance(val columns: Int) {
    /** Milliseconds since the first paint, or null until then. */
    val elapsed = Animatable(0f)
    var firstIndex by mutableIntStateOf(0)
    var started by mutableStateOf(false)

    /** 0..1 arrival of the tile at [index]: diagonal stagger by row and column from the first tile. */
    fun progress(index: Int): Float {
        if (!started) return 0f
        val slot = (index - firstIndex).coerceAtLeast(0)
        val delay = ((slot / columns + slot % columns) * GridEntranceStepMillis).coerceAtMost(GridEntranceMaxDelayMillis)
        return ((elapsed.value - delay) / GridEntranceTileMillis).coerceIn(0f, 1f)
    }
}

private const val GridEntranceStepMillis = 40f
private const val GridEntranceMaxDelayMillis = 480f
private const val GridEntranceTileMillis = 320f

@Composable
private fun rememberGridEntrance(state: LazyGridState, columns: Int, hasItems: () -> Boolean): GridEntrance? {
    if (com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion()) return null
    val entrance = remember { GridEntrance(columns) }
    val currentHasItems by rememberUpdatedState(hasItems)
    LaunchedEffect(entrance) {
        snapshotFlow { currentHasItems() && state.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
        entrance.firstIndex = state.firstVisibleItemIndex
        entrance.started = true
        entrance.elapsed.animateTo(
            GridEntranceMaxDelayMillis + GridEntranceTileMillis,
            tween(durationMillis = (GridEntranceMaxDelayMillis + GridEntranceTileMillis).toInt(), easing = LinearEasing),
        )
    }
    return entrance
}

/** Fades and scales a tile in during [entrance]; read in the draw phase, so it never recomposes. */
private fun Modifier.gridEntrance(entrance: GridEntrance?, index: Int): Modifier =
    if (entrance == null) this else graphicsLayer {
        val p = FastOutSlowInEasing.transform(entrance.progress(index))
        alpha = p
        val scale = 0.85f + 0.15f * p
        scaleX = scale
        scaleY = scale
    }
