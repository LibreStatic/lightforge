package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.designsystem.MediaTilePress
import com.librestatic.lightforge.core.designsystem.isVideoArriving
import com.librestatic.lightforge.core.designsystem.R as DesignR
import com.librestatic.lightforge.core.designsystem.mediaTileShape
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.wholePicture
import com.librestatic.lightforge.core.designsystem.wholePictureRatio
import com.librestatic.lightforge.core.model.ServerVolume
import androidx.compose.runtime.SideEffect
import com.librestatic.lightforge.core.designsystem.rememberSmoothPicture
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.librestatic.lightforge.core.designsystem.MediaTileVisuals
import com.librestatic.lightforge.core.designsystem.LocalGridScreen
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.LocalMediaDragOutProvider
import com.librestatic.lightforge.core.designsystem.lazyGridDragSelection
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.isAudio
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
import androidx.compose.ui.unit.Density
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
import com.librestatic.lightforge.core.designsystem.mediaTileGridLayout
import com.librestatic.lightforge.core.designsystem.mediaDragOut
import com.librestatic.lightforge.core.designsystem.mediaTileInput
import com.librestatic.lightforge.core.designsystem.mediaTileSemantics
import com.librestatic.lightforge.core.designsystem.rememberMediaTileMenuState
import com.librestatic.lightforge.core.designsystem.selectionRange
import com.librestatic.lightforge.core.designsystem.galleryGridItemAnimation
import com.librestatic.lightforge.core.preferences.MaxGridColumns
import com.librestatic.lightforge.core.preferences.MinGridColumns

/** One-shot input-focus request. Real TalkBack focus requires separate device acceptance. */
data class TimelineFocusReturn(val key: MediaKey, val token: Long)

/** One photo or video of the timeline as a row of a list. */
class TimelineRow(
    /** The side of the thumbnail that the row asks for, for loading ahead the same one. */
    val thumbnailPx: Int,
    val content: @Composable (media: TimelineMedia, selecting: Boolean, selected: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) -> Unit,
)

private val TimelineRowGap = 8.dp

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
    cropThumbnails: Boolean = LocalThumbnailTileSettings.current.cropToFill,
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
    /** The rows on screen as a restart point; null while the newest rows are close by. */
    onPositionChange: ((TimelineAnchor?) -> Unit)? = null,
    /** True while media is selected or being chosen: taps toggle and every tile shows its check circle. */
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
    /**
     * The detailed view: cards with the name and the date below each picture. Only for screens that offer
     * "Show details"; the Photos tab keeps its plain grid. The cards need room for text, so they follow the
     * width instead of the chosen columns, and pinching does not change them.
     */
    details: Boolean = false,
    /** For the list view: one line for each photo or video, without the titles of the dates. */
    row: TimelineRow? = null,
) {
    var scrubbing by remember { mutableStateOf(false) }
    var fastScrub by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val widthDp = maxWidth.value.toInt()
        // Seed once from the persisted preference BEFORE deriving columns so the
        // first frame already shows the stored density; afterwards the density
        // state owns the value and gestures/buttons change it freely.
        densityState.seedFromPreferredColumns(preferredColumns, widthDp, LocalGridScreen.current)
        val detailed = if (details) mediaTileGridLayout(maxWidth, LocalThumbnailTileSettings.current, details = true) else null
        val columns = if (row != null) 1 else detailed?.columns ?: densityState.columns(widthDp)
        if (onDensityChange != null && detailed == null && row == null) {
            // Persist only deliberate pinch/button changes; the automatic width-driven
            // default must not be frozen into an explicit preference.
            LaunchedEffect(columns) {
                if (densityState.userAdjusted && columns in MinGridColumns..MaxGridColumns) onDensityChange(columns)
            }
        }
        // Days flow one after another. Cards keep every day on its own rows: each one already says its date, and
        // their height follows their text, so a row of them has no even line to hang the titles from.
        val groupCounts = remember(scrubberIndex) { scrubberIndex?.let(::TimelineGroupCounts) }
        val featured = LocalPhotosTimelineLook.current.featured.takeIf { columns <= MaxFeaturedColumns }.orEmpty()
        val planner = remember(columns) { TimelinePlanner(columns) }.takeIf { detailed == null && row == null }
        planner?.update(
            featured = featured,
            counts = groupCounts,
            startsAtTop = (entries.loadState.prepend as? androidx.paging.LoadState.NotLoading)?.endOfPaginationReached == true,
            onScreen = { state.keysOnScreen() },
        )
        val leadingIndex = state.firstVisibleItemIndex
        densityState.prepareColumnChange(
            columns = columns,
            index = leadingIndex,
            // What the grid still shows, with the old columns: the plan at hand is already the one for the new count.
            stableKey = state.leadingEntryKey() ?: entries.itemSnapshotList.let { it.anchorKeyAt(planner.planOf(it), leadingIndex) },
            lastIndex = state.lastIndexInSight(),
        )
        // The same edge margins as every other media grid; the pinch level only picks the columns.
        val edge = (detailed ?: mediaGridLayout(maxWidth)).startPadding
        val gap = detailed?.gap ?: LocalThumbnailTileSettings.current.gap
        val sizePx = row?.thumbnailPx ?: with(LocalDensity.current) {
            ((maxWidth - edge * 2 - gap * (columns - 1)) / columns).roundToPx()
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
            onSelectAll = onSelectAll,
            onClearSelection = onClearSelection,
            onSelectDay = onSelectDay,
            onShareDay = onShareDay,
            onCreateMemoryFromDay = onCreateMemoryFromDay,
            onPositionChange = onPositionChange,
            details = details,
            gap = gap,
            row = row,
        )
        if (scrubberIndex != null && !scrubberIndex.isEmpty) {
            val topCover = LocalTimelineTopCover.current
            // The track starts below whatever part of the header is still on screen.
            val insetPx: Density.() -> Int = { (topContentPadding.roundToPx() - state.headerScrollPx()).coerceAtLeast(0) }
            TimelineScrubber(
                entries = entries,
                gridState = state,
                index = scrubberIndex,
                planner = planner,
                onJump = onScrubberJump,
                onScrubbingChange = { scrubbing = it },
                onFastScrubChange = { fastScrub = it },
                thumbnailLoader = thumbnailLoader,
                // The filter chips come back on the first scroll up: the date moves down with them.
                dateOffsetPx = { (topCover() - insetPx()).coerceAtLeast(0) },
                modifier = Modifier.layout { measurable, constraints ->
                    val inset = insetPx()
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
    cropThumbnails: Boolean = LocalThumbnailTileSettings.current.cropToFill,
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
    /** Lets days flow one after another; null (the default) starts every day on its own row. */
    planner: TimelinePlanner? = null,
    onSelectAll: (() -> Unit)? = null,
    onClearSelection: (() -> Unit)? = null,
    /** Day header menu "Select day"; null hides the entry. Receives the day's epoch day. */
    onSelectDay: ((Long) -> Unit)? = null,
    /** Day header menu "Share day"; null hides the entry. */
    onShareDay: ((Long) -> Unit)? = null,
    /** Day header menu "Create memory from day"; null hides the entry. */
    onCreateMemoryFromDay: ((Long) -> Unit)? = null,
    onPositionChange: ((TimelineAnchor?) -> Unit)? = null,
    /** Cards with the name and the date below each picture; pinching is off, as the width decides the columns. */
    details: Boolean = false,
    gap: Dp = GalleryGridMetrics.Gap,
    row: TimelineRow? = null,
) {
    require(columns > 0 && thumbnailSizePx > 0)
    // Shift-click extends from the last tile the user clicked or toggled, by stable key so the
    // anchor survives paging.
    var rangeAnchorKey by remember { mutableStateOf<String?>(null) }
    fun mediaAt(index: Int) = (entries.itemSnapshotList.getOrNull(index) as? TimelineEntry.Media)?.value
    // Ranges follow what the grid shows: [index] and the anchor are grid indices.
    fun extendSelectionTo(index: Int, media: TimelineMedia) {
        val snapshot = entries.itemSnapshotList
        val plan = planner.planOf(snapshot)
        val anchorSource = rangeAnchorKey?.let { key -> snapshot.indexOfFirst { it?.stableKey == key } } ?: -1
        val anchor = if (anchorSource < 0) -1 else plan?.displayOf(anchorSource) ?: anchorSource
        if (anchor < 0) {
            onMediaSelectionChange(media, !isMediaSelected(media))
        } else {
            selectionRange(anchor, index, { snapshot.entryAtDisplay(plan, it) }) { (it as? TimelineEntry.Media)?.value?.takeIf { media -> media.pendingSaveId == null } }
                .forEach { if (!isMediaSelected(it)) onMediaSelectionChange(it, true) }
        }
        rangeAnchorKey = snapshot.entryAtDisplay(plan, index)?.stableKey
    }
    /** Loaded media of the group whose header sits at snapshot index [headerIndex]; a day's rows stay contiguous there. */
    fun groupMedia(headerIndex: Int): List<TimelineMedia> {
        val snapshot = entries.itemSnapshotList
        val result = mutableListOf<TimelineMedia>()
        var index = headerIndex + 1
        while (index < snapshot.size) {
            val entry = snapshot[index] ?: break
            if (entry !is TimelineEntry.Media) break
            // A copy still being saved is not an item yet, and audio is not selected with the photos of its day.
            if (entry.value.pendingSaveId == null && !entry.value.key.isAudio) result += entry.value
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
    ReportTimelinePosition(state, entries, planner, onPositionChange)
    val shownSnapshot = entries.itemSnapshotList
    KeepRowsAcrossReloads(
        state, shownSnapshot, planner.planOf(shownSnapshot), selectionMode,
        isSelected = { isMediaSelected(it.value) },
        // Mid-scrub the scrubber re-places the grid on every page; a second correction would fight it.
        enabled = userScrolled && !scrubbing,
    )
    StayAtNewest(state, shownSnapshot, enabled = !userScrolled && !scrubbing)
    if (planner != null) LaunchedEffect(state, planner) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .filter { it >= 0 }
            .collect(planner::closeSeam)
    }
    // The pinch keeps the functions it started with, so they look the layout up when they run.
    val currentPlanner by rememberUpdatedState(planner)
    val currentEntries by rememberUpdatedState(entries)
    val look = LocalPhotosTimelineLook.current
    val density = LocalDensity.current
    val dayTitles = rememberDayTitleLook(with(density) { thumbnailSizePx.toDp() })
    val gapPx = with(density) { gap.toPx() }
    ReportFirstRows(entries, thumbnailLoader, selectionMode, look.onFirstRows) { snapshot, sourceIndex, media ->
        val plan = planner.planOf(snapshot)
        media.thumbnailRequest(
            thumbnailSizePx * (plan?.stripAt(plan.displayOf(sourceIndex))?.let { maxOf(it.columns, it.rows) } ?: 1),
        )
    }
    // Nobody has touched the grid: what changes comes from the library and gets a calmer motion.
    val arriving = !userScrolled && !selectionMode
    val entrance = if (remember { look.opensReady }) null else rememberGridEntrance(state, columns, hasItems = { entries.itemCount > 0 })
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = topContentPadding,
            bottom = com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding(),
        ),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(gap),
        // Each row of a list brings its own room below, so the dates that are not shown leave none.
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(if (row != null) 0.dp else gap),
        modifier = (if (densityState == null || details || row != null) modifier else
        modifier.timelinePinchDensity(
            densityState,
            state,
            stableKeyAt = { index ->
                val snapshot = currentEntries.itemSnapshotList
                snapshot.anchorKeyAt(currentPlanner.planOf(snapshot), index)
            },
            haptics = androidx.compose.ui.platform.LocalHapticFeedback.current,
            onPinchOpen = { index ->
                val snapshot = currentEntries.itemSnapshotList
                val media = (snapshot.entryAtDisplay(currentPlanner.planOf(snapshot), index) as? TimelineEntry.Media)?.value
                    ?.takeIf { it.pendingSaveId == null }
                if (media != null) onMediaClick(media)
                media != null
            },
        ))
            .lazyGridDragSelection(
                dragOutAvailable = LocalMediaDragOutProvider.current != null,
                state = state,
                itemAtIndex = { index ->
                    val snapshot = entries.itemSnapshotList
                    (snapshot.entryAtDisplay(planner.planOf(snapshot), index) as? TimelineEntry.Media)?.value
                        ?.takeIf { it.pendingSaveId == null }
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
                    if (index == 0) FillerKey + "start"
                    else FillerKey + (if (plan.isHeaderFiller(index)) "above:" else "after:") +
                        (snapshot.getOrNull(plan.fillerOwner(index))?.stableKey ?: index)
                } else {
                    val key = snapshot.getOrNull(plan?.sourceAt(index) ?: index)?.stableKey ?: "unloaded:$index"
                    // The first row of a featured photo keeps its key, so the grid follows it like any other.
                    val strip = plan?.stripAt(index)
                    if (strip == null || strip.row == 0) key else "$key#${strip.row}"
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
            val strip = plan?.stripAt(index)
            val sourceIndex = plan?.sourceAt(index) ?: index
            // Several titles can share the line above a row; screen readers still meet each one right before its photos.
            val order = if (plan == null || sourceIndex < 0) Modifier else Modifier.semantics {
                isTraversalGroup = true
                traversalIndex = sourceIndex.toFloat()
            }
            // Scaling each row of a featured photo on its own would open seams in it.
            Box(galleryGridItemAnimation(arriving).gridEntrance(entrance, index, scales = strip == null).then(order)) {
                // A previous layout can still request an index after Paging publishes fewer rows.
                when (val entry = if (sourceIndex in 0 until entries.itemCount) entries[sourceIndex] else null) {
                    is TimelineEntry.DayHeader -> if (row != null) Spacer(Modifier.fillMaxWidth()) else {
                        val group = if (selectionMode) groupMedia(sourceIndex) else emptyList()
                        val groupSelected = group.isNotEmpty() && group.all(isMediaSelected)
                        val onToggleGroup: (() -> Unit)? = if (selectionMode && group.isNotEmpty()) {
                            { group.forEach { if (isMediaSelected(it) == groupSelected) onMediaSelectionChange(it, !groupSelected) } }
                        } else null
                        val count = groupCounts?.count(entry.epochDay, entry.granularity)
                        if (entry.granularity == TimelineGrouping.Day) {
                            val span = plan?.spanAt(index) ?: columns
                            TimelineDayTitle(
                                epochDay = entry.epochDay,
                                look = dayTitles,
                                room = thumbnailSizePx * span + gapPx * (span - 1),
                                count = count,
                                showCount = span > 1 && (count ?: 0) > 1,
                                groupSelected = groupSelected,
                                onToggleGroup = onToggleGroup,
                                menu = if (onSelectDay != null || onShareDay != null || onCreateMemoryFromDay != null) {
                                    DayMenuActions(
                                        onSelect = onSelectDay?.let { select -> { select(entry.epochDay) } },
                                        onShare = onShareDay?.let { share -> { share(entry.epochDay) } },
                                        onCreateMemory = onCreateMemoryFromDay?.let { create -> { create(entry.epochDay) } },
                                    )
                                } else null,
                            )
                        } else TimelineGroupHeader(
                            epochDay = entry.epochDay,
                            granularity = entry.granularity,
                            leading = index == 0,
                            count = count,
                            inset = (GallerySpacing.Md - horizontalPadding).coerceAtLeast(0.dp),
                            groupSelected = groupSelected,
                            onToggleGroup = onToggleGroup,
                        )
                    }
                    is TimelineEntry.Media -> if (entry.value.pendingSaveId != null) {
                        PendingEditorSaveTile(requireNotNull(entry.value.pendingSaveId))
                    } else if (row != null) {
                        Box(Modifier.padding(bottom = TimelineRowGap)) {
                            row.content(
                                entry.value,
                                selectionMode,
                                isMediaSelected(entry.value),
                                {
                                    rangeAnchorKey = entry.stableKey
                                    onMediaSelectionChange(entry.value, !isMediaSelected(entry.value))
                                },
                                {
                                    rangeAnchorKey = entry.stableKey
                                    onMediaClick(entry.value)
                                },
                            )
                        }
                    } else if (entry.value.key.isAudio) {
                        LocalTimelineAudioTile.current(entry.value, thumbnailSizePx, !selectionMode)
                    } else FeaturedStripWindow(strip, gap) { TimelineThumbnail(
                        entry = entry,
                        loader = thumbnailLoader,
                        sizePx = thumbnailSizePx * (strip?.let { maxOf(it.columns, it.rows) } ?: 1),
                        featured = strip != null,
                        fadeIn = arriving,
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
                        details = details,
                    ) }
                    null -> if (plan?.isFiller(index) == true) {
                        // Blank above photos of an earlier day, or the rest of a short row; takes no space of its own.
                        Spacer(Modifier.fillMaxWidth())
                    } else if (row != null) {
                        Spacer(Modifier.fillMaxWidth().aspectRatio(5f).padding(bottom = TimelineRowGap))
                    } else if (details) {
                        MediaGridTilePlaceholder(details = true)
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
            val media = (snapshot.entryAtDisplay(planner.planOf(snapshot), index) as? TimelineEntry.Media)?.value
                ?.takeIf { it.pendingSaveId == null && !it.key.isAudio } ?: return@RetainGridThumbnailViewport null
            ThumbnailPrefetchCandidate(
                request = media.thumbnailRequest(
                    thumbnailSizePx * (planner.planOf(snapshot)?.stripAt(index)?.let { maxOf(it.columns, it.rows) } ?: 1),
                ),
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

/** Keys of the grid items on screen, from the top, without following later scrolls. */
private fun LazyGridState.keysOnScreen(): List<String> = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
    layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
}

/**
 * Key of the first entry below the header; blanks and the lower rows of a larger photo have keys of their own. Rows
 * behind the header count as visible items too, and taking one of them would move the grid back on every rotation.
 */
private fun LazyGridState.leadingEntryKey(): String? = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
    val first = firstVisibleItemIndex
    layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { item ->
        (item.key as? String)?.takeUnless {
            item.index < first || it.startsWith(FillerKey) || '#' in it || it.startsWith("unloaded:")
        }
    }
}

private const val FillerKey = "filler:"

/** The header of a month or a year, on a line of its own. */
@Composable
internal fun TimelineGroupHeader(
    epochDay: Long,
    granularity: TimelineGrouping,
    leading: Boolean,
    count: Int?,
    inset: Dp,
    groupSelected: Boolean,
    onToggleGroup: (() -> Unit)?,
) {
    val locale = LocalConfiguration.current.locales[0]
    val date = LocalDate.ofEpochDay(epochDay)
    val text = if (granularity == TimelineGrouping.Year) date.year.toString()
    else date.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
    Row(
        Modifier
            .fillMaxWidth()
            // The chrome above already spaces the grid's first row; extra room here only shows at the top.
            .padding(start = inset, end = if (onToggleGroup != null) 0.dp else inset, top = if (leading) 0.dp else GallerySpacing.Sm)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Date and count take the line; the group toggle stays pinned at the end. The two texts differ in
        // size, so they share a baseline: centring each one left the date sitting lower than the count.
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
    /** Fills the block the caller laid out instead of being a square. */
    featured: Boolean = false,
    /** A picture that was not at hand with the tile fades in instead of popping up. */
    fadeIn: Boolean = false,
    /** A card with the name and the date below the picture. */
    details: Boolean = false,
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
            base, entry.value.isFavorite, entry.value.displayName, isVideo, onServer = entry.value.key.volumeName == ServerVolume,
        )
    }.let { label ->
        // The date tells otherwise identical "Photo" tiles apart while swiping through a day.
        mediaTileDate(entry.value.timelineSortMillis)?.let { "$label, $it" } ?: label
    }.let { label ->
        if (isVideo && isVideoArriving(entry.value.key)) label + ", " + stringResource(DesignR.string.video_start_arriving_description) else label
    }.let { label ->
        // What the card shows must also be spoken.
        entry.value.displayName?.takeIf { details && it.isNotBlank() }?.let { "$it, $label" } ?: label
    }
    val interactionSource = remember { MutableInteractionSource() }
    val press = rememberMediaTilePress(details, interactionSource)
    val hovered by interactionSource.collectIsHoveredAsState()
    val menu = rememberMediaTileMenuState()
    val density = LocalDensity.current
    val request = entry.value.thumbnailRequest(sizePx)
    // The kind is corrected once a mislabelled file has been read, and what failed before then loads after it.
    val kind = entry.value.kind
    var failed by remember(request, loader, kind) { mutableStateOf(false) }
    // What the tile showed for an older version of its picture, until the next one is ready.
    val lastPicture = remember(entry.value.key) { arrayOfNulls<android.graphics.Bitmap>(1) }
    val bitmap by key(request, loader, kind) { produceState(
        // A featured photo starts from whatever size is at hand while its own arrives.
        loader.cached(request) ?: if (featured) loader.bestCached(request.mediaKey, request.generationModified) else null
            ?: loader.saved(request.mediaKey),
        deferLoad,
    ) {
        // A stack keeps its stable grid key when its cover changes; key() above starts a fresh
        // state for the new request. Within one request, toggling a fast scrub restarts this
        // producer, and a tile that already shows its bitmap keeps it even if the cache evicted it.
        value = loader.cached(request) ?: value ?: loader.awaitSaved(request.mediaKey)
        val standIn = value.takeIf { loader.cached(request) == null }
        // A fast scrub only shows what is already decoded; the rest waits for the finger to rest.
        if (loader.cached(request) == null && (value == null || featured || standIn != null) && !deferLoad) {
            try { value = loader.load(request) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                failed = true
                if (!featured) value = standIn
            }
        }
    } }
    val look = LocalPhotosTimelineLook.current
    val smooth = if (look.improving) rememberSmoothPicture(bitmap ?: lastPicture[0], entry.value.key) else null
    if (look.improving) SideEffect { if (bitmap != null) lastPicture[0] = bitmap }
    val loaded = if (smooth != null) smooth.picture else bitmap
    val still = com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion()
    val shown = remember(entry.value.key) { Animatable(if (loaded != null || !fadeIn || still) 1f else 0f) }
    LaunchedEffect(shown, loaded != null) { if (loaded != null && shown.value < 1f) shown.animateTo(1f, tween(120)) }
    val cellModifier = modifier
        // The card sizes and clips itself.
        .then(
            if (details) Modifier
            else if (featured) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(1f),
        )
        .testTag("media_${entry.value.key.volumeName}_${entry.value.key.mediaStoreId}")
        // One node: label, selected state, open/select actions named for TalkBack.
        .mediaTileSemantics(
            description = if (failed && !isVideo && !look.waiting) {
                "$contentDescription, " + stringResource(com.librestatic.lightforge.core.designsystem.R.string.media_tile_broken)
            } else {
                contentDescription
            },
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
            press = press,
            onClick = onPointerClick,
            onSecondaryClick = { position ->
                menu.open(with(density) { DpOffset(position.x.toDp(), position.y.toDp() - sizePx.toDp()) })
            },
        )
        .mediaDragOut(
            key = entry.value.key,
            kind = entry.value.kind,
            selected = selected,
            thumbnail = loaded,
            enabled = !entry.value.isTrashed && !entry.value.isHiddenOverlay,
        )
    val ratio = if (cropToFill) null else wholePictureRatio(loaded ?: smooth?.behind)
    TimelineTileFrame(entry.value, details, cellModifier, ratio, press) {
        MediaTileVisuals(
            mediaKey = entry.value.key,
            kind = entry.value.kind,
            displayName = entry.value.displayName,
            isFavorite = entry.value.isFavorite,
            durationMillis = entry.value.durationMillis,
            bitmap = loaded,
            failed = failed && !look.waiting,
            behind = smooth?.behind,
            sizePx = sizePx,
            cropToFill = cropToFill,
            detailsPending = entry.value.detailsPending,
            marked = selected || selectionMode || hovered,
            playsAnimation = !isVideo && stack == null && !entry.value.isHiddenOverlay,
            imageAlpha = smooth?.alpha ?: { shown.value },
            imageModifier = Modifier.testTag(
                "timeline-image-loaded-${entry.value.key.volumeName}_${entry.value.key.mediaStoreId}"),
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
        MediaSelectionOverlay(selected, order = selectionOrder, shape = mediaTileShape())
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

/** The outside of a timeline tile: only its picture, or a card with the name and the date below it. */
@Composable
private fun TimelineTileFrame(
    media: TimelineMedia,
    details: Boolean,
    modifier: Modifier,
    ratio: Float?,
    press: MediaTilePress,
    picture: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    if (!details) {
        Box(modifier.wholePicture(ratio, press), content = picture)
        return
    }
    MediaTileFrame(
        pictureRatio = ratio,
        title = media.displayName.orEmpty(),
        modifier = modifier,
        details = true,
        supporting = {
            Text(
                mediaTileDate(media.timelineSortMillis).orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        picture = picture,
    )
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
    // A list that is already away from its top when it comes on screen is one the user comes back to.
    val comingBack = remember(state) { state.firstVisibleItemIndex > 0 }
    val handedOver = userScrolled || focusReturn != null || columns != initialColumns || comingBack
    if (handedOver && !userScrolled) onUserScrolled()
    // Any scroll we did not start (drag, fling, wheel, keyboard, accessibility) hands over.
    var pinning by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress && !pinning }
            .filter { it }
            .collect { onUserScrolled() }
    }
    // Not the parameter alone: the effect below runs before the recomposition that carries the new value.
    val pinned by rememberUpdatedState(!handedOver)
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
private fun Modifier.gridEntrance(entrance: GridEntrance?, index: Int, scales: Boolean = true): Modifier =
    if (entrance == null) this else graphicsLayer {
        val p = FastOutSlowInEasing.transform(entrance.progress(index))
        alpha = p
        val scale = if (scales) 0.85f + 0.15f * p else 1f
        scaleX = scale
        scaleY = scale
    }

/**
 * Draws an audio file among the photos, and plays it when it is tapped. The app gives it, because only the app knows
 * the player. Not [enabled] while photos are being selected: audio cannot be among them.
 */
val LocalTimelineAudioTile = androidx.compose.runtime.staticCompositionLocalOf<@Composable (media: TimelineMedia, edgePx: Int, enabled: Boolean) -> Unit> {
    { media, _, _ -> com.librestatic.lightforge.core.designsystem.AudioGridTile(media.displayName.orEmpty(), media.durationMillis) }
}
