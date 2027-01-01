package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveButton
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveIconButton
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.model.LibraryAccess
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.core.designsystem.GalleryCircularProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryColorRoles
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryScrims
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryMenuIcons
import androidx.compose.ui.graphics.vector.ImageVector

data class PhotoHighlightUi(
    val id: String,
    val title: String,
    val cover: TimelineMedia,
    val onClick: () -> Unit,
)

enum class LibraryUiState { Starting, Indexing, Ready, PermissionRequired, Error }

@Composable
fun LibraryPhotosRoute(
    access: LibraryAccess,
    engineState: LibraryUiState,
    entries: LazyPagingItems<TimelineEntry>,
    thumbnailLoader: ThumbnailLoader?,
    onRequestAccess: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenDeviceFolders: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onCreate: () -> Unit = {},
    onOpenUpdates: () -> Unit = {},
    hasInterruptedSaves: Boolean = false,
    activeExportCount: Int = 0,
    activeExportProgress: Float? = null,
    activeExportDescription: String? = null,
    onOpenExportQueue: () -> Unit = {},
    highlights: List<PhotoHighlightUi> = emptyList(),
    onMediaClick: (TimelineMedia) -> Unit = {},
    isMediaSelected: (TimelineMedia) -> Boolean = { false },
    selectionOrder: (TimelineMedia) -> Int? = { null },
    onMediaSelectionChange: (TimelineMedia, Boolean) -> Unit = { _, _ -> },
    preferredColumns: Int? = null,
    cropThumbnails: Boolean = true,
    onDensityChange: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    focusReturn: TimelineFocusReturn? = null,
    onFocusReturnConsumed: (TimelineFocusReturn) -> Unit = {},
    /** False when a navigation rail already offers Updates and Settings. */
    showNavigationActions: Boolean = true,
    scrubberIndex: TimelineIndex? = null,
    onScrubberJump: (TimelineAnchor?) -> Unit = {},
    backgroundStatus: LibraryBackgroundStatus? = null,
    /** False hides the library status card in every state, without reserving space. */
    showStatusCards: Boolean = true,
    /** The kinds shown together; empty shows everything. */
    filters: Set<PhotosFilter> = emptySet(),
    /** Adds or removes a kind (All clears them); null hides the filter row. */
    onFilterToggle: ((PhotosFilter) -> Unit)? = null,
    grouping: PhotosGrouping = PhotosGrouping.Day,
    /** Null hides the grouping entries of the overflow menu. */
    onGroupingChange: ((PhotosGrouping) -> Unit)? = null,
    /** Advanced storage mode only: offer "Show hidden items for now" in the overflow menu. */
    canShowHidden: Boolean = false,
    showHidden: Boolean = false,
    onShowHiddenChange: (Boolean) -> Unit = {},
    sort: PhotosSort = PhotosSort.Newest,
    /** Null hides the sort menu. */
    onSortChange: ((PhotosSort) -> Unit)? = null,
    /** Ctrl+A and the tile context menu's "Select all"; null hides both. */
    onSelectAll: (() -> Unit)? = null,
    /** Esc while selecting. */
    onClearSelection: (() -> Unit)? = null,
    /** Day header menu "Select day"; null hides the entry. Receives the day's epoch day (the whole day, not just loaded pages). */
    onSelectDay: ((Long) -> Unit)? = null,
    /** Day header menu "Share day"; null hides the entry. */
    onShareDay: ((Long) -> Unit)? = null,
    /** Day header menu "Create memory from day"; null hides the entry. */
    onCreateMemoryFromDay: ((Long) -> Unit)? = null,
) {
    val densityState = rememberTimelineDensityState()
    val pagingError = entries.loadState.refresh as? LoadState.Error
    // Announce the state actually displayed, not Ready while paging/thumbnail startup fails.
    val presentationState = when {
        engineState == LibraryUiState.PermissionRequired -> LibraryUiState.PermissionRequired
        engineState == LibraryUiState.Error || pagingError != null -> LibraryUiState.Error
        thumbnailLoader == null || engineState == LibraryUiState.Starting ||
            entries.loadState.refresh is LoadState.Loading && entries.itemCount == 0 -> LibraryUiState.Starting
        else -> engineState
    }
    // The route's own width, not the window's: a rail or a side panel narrows it.
    BoxWithConstraints(modifier.fillMaxSize()) {
    val wideToolbar = maxWidth >= 600.dp
    // A library that cannot be read or indexed dots the bell, next to the status card.
    val needsAttention = hasInterruptedSaves || presentationState == LibraryUiState.Error ||
        presentationState == LibraryUiState.PermissionRequired
    val gridEdge = com.librestatic.lightforge.core.designsystem.AdaptiveMediaGridDefaults.edgePadding(maxWidth)
    val page = GalleryColorRoles.current.page
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides page.content,
    ) {
    val gridState = rememberLazyGridState()
    val showsGrid = engineState != LibraryUiState.PermissionRequired &&
        !(engineState == LibraryUiState.Error || pagingError != null) &&
        !(thumbnailLoader == null || engineState == LibraryUiState.Starting ||
            entries.loadState.refresh is LoadState.Loading && entries.itemCount == 0) &&
        entries.itemCount > 0
    val showFilterBar = onFilterToggle != null && thumbnailLoader != null &&
        presentationState != LibraryUiState.PermissionRequired &&
        presentationState != LibraryUiState.Error &&
        presentationState != LibraryUiState.Starting
    // Like Google Photos the header lives at the top of the timeline and scrolls away with it; it
    // is not brought back by scrolling up, only by reaching the top again.
    CollapsingHeaderLayout(
        modifier = Modifier.fillMaxSize().background(page.container),
        headerOffsetPx = { headerPx ->
            if (showsGrid) -gridState.headerScrollPx().coerceAtMost(headerPx).toFloat() else 0f
        },
        header = {
        Column(Modifier.fillMaxWidth().background(page.container)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AssistChip(
                onClick = onOpenDeviceFolders,
                label = { Text(stringResource(R.string.library_local), maxLines = 1) },
                leadingIcon = { Icon(GalleryIcons.Lock, contentDescription = null, Modifier.size(18.dp)) },
                modifier = Modifier.semantics { heading() },
            )
            if (wideToolbar) {
                // Wide windows fold the index status into the toolbar row instead of a second banner.
                // The Box keeps the weight even while the status is silent, so the actions stay at the end.
                androidx.compose.foundation.layout.Box(Modifier.weight(1f).padding(horizontal = GallerySpacing.Md)) {
                    if (showStatusCards) LibraryIndexStatus(
                        state = presentationState,
                        background = backgroundStatus,
                    )
                }
            } else {
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            }
            if (showNavigationActions) {
                // Create lives in the navigation, so the header keeps only Updates and an overflow.
                UpdatesAction(
                    onClick = if (activeExportCount > 0) onOpenExportQueue else onOpenUpdates,
                    attention = needsAttention,
                    activeExportCount = activeExportCount,
                    activeExportProgress = activeExportProgress,
                    contentDescription = activeExportDescription
                        ?: when {
                            hasInterruptedSaves -> stringResource(R.string.photos_updates_attention)
                            presentationState == LibraryUiState.Error ->
                                stringResource(R.string.photos_updates) + ", " + stringResource(R.string.library_error_title)
                            presentationState == LibraryUiState.PermissionRequired ->
                                stringResource(R.string.photos_updates) + ", " + stringResource(R.string.permission_title)
                            else -> stringResource(R.string.photos_updates)
                        },
                )
                PhotosOverflowMenu(
                    onOpenSettings = onOpenSettings,
                    onOpenDeviceFolders = onOpenDeviceFolders,
                    grouping = grouping,
                    onGroupingChange = onGroupingChange,
                    canShowHidden = canShowHidden,
                    showHidden = showHidden,
                    onShowHiddenChange = onShowHiddenChange,
                )
            }
            if (access.isLimited) Text(
                stringResource(R.string.limited_access_label),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (!wideToolbar && showStatusCards) LibraryIndexStatus(
            state = presentationState,
            background = backgroundStatus,
            modifier = Modifier.padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Sm),
        )
        if (highlights.isNotEmpty() && thumbnailLoader != null) {
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = GallerySpacing.Lg),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(GallerySpacing.Sm),
                modifier = Modifier.fillMaxWidth().padding(bottom = GallerySpacing.Md),
            ) {
                items(highlights, key = PhotoHighlightUi::id) { highlight ->
                    HighlightCard(highlight, thumbnailLoader)
                }
            }
        }
        if (access.isLimited) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.limited_access_body), Modifier.weight(1f))
                GalleryExpressiveButton(onClick = onRequestAccess) { Text(stringResource(R.string.manage_access_action)) }
            }
        }

        // The stack hint shows once per session when a selection starts, then gets out of the way.
        var selectionHintShown by rememberSaveable { mutableStateOf(false) }
        var selectionHintVisible by remember { mutableStateOf(false) }
        LaunchedEffect(selectionMode) {
            if (selectionMode && !selectionHintShown) {
                selectionHintShown = true
                selectionHintVisible = true
                delay(SelectionHintMillis)
            }
            selectionHintVisible = false
        }
        AnimatedVisibility(selectionHintVisible) {
            val active = GalleryColorRoles.current.active
            androidx.compose.material3.Surface(
                color = active.container,
                contentColor = active.content,
                shape = GalleryShapes.Plate,
                modifier = Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Xs),
            ) {
                Text(stringResource(R.string.timeline_stack_selection_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Sm))
            }
        }
        }
        },
        sticky = if (showFilterBar) {
            {
                // Opaque, so rows scrolling underneath never show through the chips.
                PhotosFilterBar(
                    filters = filters,
                    onFilterToggle = requireNotNull(onFilterToggle),
                    sort = sort,
                    onSortChange = onSortChange,
                    totalCount = scrubberIndex?.total,
                    wide = wideToolbar,
                    // Wide windows line the row up with the grid's edge (the shell gutter).
                    modifier = Modifier.fillMaxWidth().background(page.container).padding(
                        start = if (wideToolbar) gridEdge else GallerySpacing.Lg,
                        end = if (wideToolbar) gridEdge else GallerySpacing.Xs,
                        bottom = GallerySpacing.Xs,
                    ),
                )
            }
        } else null,
        stickyActive = showsGrid,
        stickyScrollPx = { gridState.headerScrollPx() },
        content = { headerHeight ->
        val fill = Modifier.fillMaxSize().padding(top = headerHeight)
        when {
            engineState == LibraryUiState.PermissionRequired ->
                androidx.compose.foundation.layout.Box(fill) { PermissionRequired(onRequestAccess) }
            engineState == LibraryUiState.Error || pagingError != null -> GalleryStateContent(
                title = stringResource(R.string.library_error_title),
                body = stringResource(R.string.library_error_body),
                illustrationDescription = stringResource(R.string.library_error_title),
                modifier = fill,
            )
            thumbnailLoader == null ||
                engineState == LibraryUiState.Starting ||
                entries.loadState.refresh is LoadState.Loading && entries.itemCount == 0 -> {
                GalleryStateContent(
                    title = stringResource(R.string.library_loading_title),
                    body = stringResource(R.string.library_loading_body),
                    illustrationDescription = stringResource(R.string.library_loading_title),
                    modifier = fill,
                )
            }
            entries.itemCount == 0 && engineState == LibraryUiState.Ready && filters.isNotEmpty() &&
                onFilterToggle != null -> GalleryEmptyState(
                title = stringResource(R.string.photos_filter_empty_title),
                body = stringResource(R.string.photos_filter_empty_body),
                actionLabel = stringResource(R.string.photos_filter_empty_action),
                onAction = { onFilterToggle(PhotosFilter.All) },
                hero = true,
                modifier = fill,
            )
            entries.itemCount == 0 && engineState == LibraryUiState.Ready -> EmptyLibrary(fill)
            else -> {
                AdaptivePagedPhotosTimeline(
                    entries = entries,
                    focusReturn = focusReturn,
                    onFocusReturnConsumed = onFocusReturnConsumed,
                    thumbnailLoader = thumbnailLoader,
                    onMediaClick = onMediaClick,
                    isMediaSelected = isMediaSelected,
                    selectionOrder = selectionOrder,
                    onMediaSelectionChange = onMediaSelectionChange,
                    modifier = Modifier.fillMaxSize(),
                    state = gridState,
                    topContentPadding = headerHeight,
                    densityState = densityState,
                    preferredColumns = preferredColumns,
                    cropThumbnails = cropThumbnails,
                    onDensityChange = onDensityChange,
                    scrubberIndex = scrubberIndex,
                    onScrubberJump = onScrubberJump,
                    selectionMode = selectionMode,
                    onSelectAll = onSelectAll,
                    onClearSelection = onClearSelection,
                    onSelectDay = onSelectDay,
                    onShareDay = onShareDay,
                    onCreateMemoryFromDay = onCreateMemoryFromDay,
                )
            }
        }
        },
    )
    }
    }
}

private const val SelectionHintMillis = 5_000L

@Composable
private fun UpdatesAction(
    onClick: () -> Unit,
    activeExportCount: Int,
    activeExportProgress: Float?,
    contentDescription: String,
    /** Dots the bell when something needs a look; a running export's count badge takes precedence. */
    attention: Boolean = false,
) {
    androidx.compose.foundation.layout.Box(
        Modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        GalleryExpressiveIconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp),
        ) {
            if (activeExportCount <= 0) {
                Icon(GalleryIcons.Notifications, contentDescription = contentDescription)
            } else {
                UpdatesIndicator(
                    activeExportProgress = activeExportProgress,
                    contentDescription = contentDescription,
                )
            }
        }
        if (activeExportCount > 0) {
            Badge(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-2).dp, y = 2.dp),
            ) {
                Text(if (activeExportCount > 99) "99+" else activeExportCount.toString())
            }
        } else if (attention) {
            Badge(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-10).dp, y = 10.dp)
                    .testTag("updates_attention_dot"),
            )
        }
    }
}

@Composable
private fun UpdatesIndicator(
    activeExportProgress: Float?,
    contentDescription: String,
) {
    androidx.compose.foundation.layout.Box(
        Modifier.size(34.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (activeExportProgress == null) {
            GalleryCircularProgressIndicator(
                modifier = Modifier.size(34.dp),
                strokeWidth = 3.dp,
            )
        } else {
            GalleryCircularProgressIndicator(
                progress = { activeExportProgress.coerceIn(0f, 1f) },
                modifier = Modifier.size(34.dp),
                strokeWidth = 3.dp,
            )
        }
        Icon(
            GalleryIcons.Notifications,
            contentDescription = contentDescription,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun HighlightCard(highlight: PhotoHighlightUi, loader: ThumbnailLoader) {
    val request = remember(highlight.cover) {
        ThumbnailRequest(highlight.cover.key, highlight.cover.generationModified, 360, 420)
    }
    val bitmap by produceState(loader.cached(request), request, loader) {
        if (value == null) value = runCatching { loader.load(request) }.getOrNull()
    }
    Card(
        Modifier.width(156.dp).height(176.dp).clickable(onClick = highlight.onClick),
        shape = GalleryShapes.Card,
    ) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().clip(GalleryShapes.Card)) {
            bitmap?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize().background(GalleryScrims.bottom()),
            )
            Text(
                highlight.title,
                style = MaterialTheme.typography.titleMedium,
                color = GalleryScrims.Content,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            )
        }
    }
}

@Composable
private fun PermissionRequired(onRequestAccess: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        GalleryStateContent(
            title = stringResource(R.string.permission_title),
            body = stringResource(R.string.permission_body),
            illustrationDescription = stringResource(R.string.permission_title),
            modifier = Modifier.weight(1f),
        )
        GalleryExpressiveButton(
            onClick = onRequestAccess,
            // The floating navigation overlays the content: clear it or the button is unreachable.
            modifier = Modifier.padding(
                start = GallerySpacing.Xl,
                top = GallerySpacing.Xl,
                end = GallerySpacing.Xl,
                bottom = galleryBottomContentPadding(GallerySpacing.Xl),
            ),
        ) { Text(stringResource(R.string.grant_access_action)) }
    }
}

@Composable
private fun PhotosOverflowMenu(
    onOpenSettings: () -> Unit,
    onOpenDeviceFolders: () -> Unit,
    grouping: PhotosGrouping,
    onGroupingChange: ((PhotosGrouping) -> Unit)?,
    canShowHidden: Boolean,
    showHidden: Boolean,
    onShowHiddenChange: (Boolean) -> Unit,
) {
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var groupingOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        GalleryExpressiveIconButton(onClick = { expanded = true }, modifier = Modifier.testTag("photos_overflow")) {
            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.photos_more_options))
        }
        GalleryDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            GalleryMenuItem(
                text = stringResource(R.string.photos_menu_device_folders),
                icon = GalleryIcons.Folder,
                onClick = { expanded = false; onOpenDeviceFolders() },
            )
            if (onGroupingChange != null || canShowHidden) GalleryMenuDivider()
            if (onGroupingChange != null) {
                GalleryMenuItem(
                    text = stringResource(R.string.photos_menu_group),
                    icon = GalleryMenuIcons.GroupBy,
                    onClick = { expanded = false; groupingOpen = true },
                    testTag = "photos_group",
                )
            }
            if (canShowHidden) {
                GalleryMenuItem(
                    text = stringResource(R.string.photos_menu_show_hidden),
                    icon = GalleryIcons.Lock,
                    checked = showHidden,
                    checkedDescription = stringResource(R.string.photos_menu_checked),
                    onClick = { expanded = false; onShowHiddenChange(!showHidden) },
                    testTag = "photos_show_hidden",
                )
            }
            GalleryMenuDivider()
            GalleryMenuItem(
                text = stringResource(R.string.photos_menu_settings),
                icon = GalleryIcons.Settings,
                onClick = { expanded = false; onOpenSettings() },
            )
        }
        GalleryDropdownMenu(expanded = groupingOpen, onDismissRequest = { groupingOpen = false }) {
            PhotosGrouping.entries.forEach { option ->
                GalleryMenuItem(
                    text = stringResource(option.labelRes),
                    icon = option.icon,
                    checked = option == grouping,
                    radio = true,
                    checkedDescription = stringResource(R.string.photos_menu_checked),
                    onClick = { groupingOpen = false; onGroupingChange?.invoke(option) },
                    testTag = "photos_group_${option.name.lowercase()}",
                )
            }
        }
    }
}

internal val PhotosGrouping.icon: ImageVector
    get() = when (this) {
        PhotosGrouping.Day -> GalleryMenuIcons.GroupDay
        PhotosGrouping.Month -> GalleryMenuIcons.GroupMonth
        PhotosGrouping.Year -> GalleryMenuIcons.GroupYear
        PhotosGrouping.None -> GalleryMenuIcons.GroupNone
    }

private val PhotosGrouping.labelRes: Int
    get() = when (this) {
        PhotosGrouping.Day -> R.string.photos_group_day
        PhotosGrouping.Month -> R.string.photos_group_month
        PhotosGrouping.Year -> R.string.photos_group_year
        PhotosGrouping.None -> R.string.photos_group_none
    }

/**
 * Scroll distance of the timeline from its top, in pixels, for a grid whose first item starts
 * below the header ([topContentPadding]). Large once the first item has left the screen; 0 while
 * the grid has not laid anything out yet.
 */
internal fun LazyGridState.headerScrollPx(): Int {
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull { it.index == 0 }
    return when {
        first != null -> (-first.offset.y).coerceAtLeast(0)
        info.visibleItemsInfo.isEmpty() -> 0
        else -> Int.MAX_VALUE
    }
}

/**
 * Lays [content] out under [header] and an optional [sticky] row: both are measured first so [content]
 * knows their height (as a top padding) on the very first frame, and are then drawn above the content.
 * The header is translated by [headerOffsetPx] without recomposing or relaying out anything per scroll
 * frame. The sticky row sits just under the header and follows it away, then stays at the top: it hides
 * while the timeline scrolls down and returns on the first scroll up (see [stickyChipsY]).
 */
@Composable
private fun CollapsingHeaderLayout(
    headerOffsetPx: (headerHeightPx: Int) -> Float,
    header: @Composable () -> Unit,
    content: @Composable (headerHeight: androidx.compose.ui.unit.Dp) -> Unit,
    modifier: Modifier = Modifier,
    sticky: (@Composable () -> Unit)? = null,
    /** False while there is no timeline to scroll (the row then just stays under the header). */
    stickyActive: Boolean = false,
    stickyScrollPx: () -> Int = { 0 },
) {
    val hideOffset = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val stickyHeight = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val connection = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                hideOffset.floatValue = stickyChipsOffset(hideOffset.floatValue, available.y, stickyHeight.intValue.toFloat())
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    androidx.compose.ui.layout.SubcomposeLayout(
        modifier.clipToBounds().then(if (sticky != null) Modifier.nestedScroll(connection) else Modifier),
    ) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val headerPlaceables = subcompose("header", header).map { it.measure(loose) }
        val headerHeight = headerPlaceables.maxOfOrNull { it.height } ?: 0
        val stickyPlaceables = sticky?.let { subcompose("sticky", it).map { p -> p.measure(loose) } }.orEmpty()
        val stickyPx = stickyPlaceables.maxOfOrNull { it.height } ?: 0
        stickyHeight.intValue = stickyPx
        val contentPlaceables = subcompose("content") { content((headerHeight + stickyPx).toDp()) }
            .map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            contentPlaceables.forEach { it.placeRelative(0, 0) }
            stickyPlaceables.forEach {
                it.placeRelativeWithLayer(0, headerHeight, zIndex = 1f) {
                    val scroll = if (stickyActive) stickyScrollPx().toFloat() else 0f
                    translationY = stickyChipsY(headerHeight.toFloat(), scroll, hideOffset.floatValue) - headerHeight
                }
            }
            headerPlaceables.forEach {
                it.placeRelativeWithLayer(0, 0, zIndex = 1f) { translationY = headerOffsetPx(headerHeight) }
            }
        }
    }
}
