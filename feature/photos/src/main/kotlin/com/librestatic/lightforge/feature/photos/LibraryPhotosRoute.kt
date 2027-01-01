package com.librestatic.lightforge.feature.photos

import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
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
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import com.librestatic.lightforge.core.designsystem.MediaTileWholeMenuItem
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveButton
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveIconButton
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.model.LibraryAccess
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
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
import kotlinx.coroutines.CancellationException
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
    /** Both are offered on a long press; null for none. */
    val onHide: (() -> Unit)? = null,
    val onHideAll: (() -> Unit)? = null,
    /** The cards may turn out to be off: the card only keeps its room. */
    val pending: Boolean = false,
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
    activeExportDescription: String? = null,
    onOpenExportQueue: () -> Unit = {},
    highlights: List<PhotoHighlightUi> = emptyList(),
    onMediaClick: (TimelineMedia) -> Unit = {},
    isMediaSelected: (TimelineMedia) -> Boolean = { false },
    selectionOrder: (TimelineMedia) -> Int? = { null },
    onMediaSelectionChange: (TimelineMedia, Boolean) -> Unit = { _, _ -> },
    preferredColumns: Int? = null,
    cropThumbnails: Boolean = LocalThumbnailTileSettings.current.cropToFill,
    onDensityChange: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    /** The person came to pick photos for something: taps select even while nothing is selected yet. */
    choosing: Boolean = false,
    focusReturn: TimelineFocusReturn? = null,
    onFocusReturnConsumed: (TimelineFocusReturn) -> Unit = {},
    /** False when a navigation rail already offers Updates and Settings. */
    showNavigationActions: Boolean = true,
    scrubberIndex: TimelineIndex? = null,
    onScrubberJump: (TimelineAnchor?) -> Unit = {},
    onPositionChange: ((TimelineAnchor?) -> Unit)? = null,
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
    /** The list of audio, in place of the photos while its chip is chosen. */
    audio: PhotosAudioList? = null,
    offeredFilters: List<PhotosFilter> = PictureFilters,
) {
    val densityState = rememberTimelineDensityState()
    val pagingError = entries.loadState.refresh as? LoadState.Error
    // The rows saved by the last launch are shown while the library opens.
    val waiting = thumbnailLoader == null ||
        entries.itemCount == 0 && (engineState == LibraryUiState.Starting || entries.loadState.refresh is LoadState.Loading)
    // Announce the state actually displayed, not Ready while paging/thumbnail startup fails.
    val presentationState = when {
        engineState == LibraryUiState.PermissionRequired -> LibraryUiState.PermissionRequired
        engineState == LibraryUiState.Error || pagingError != null -> LibraryUiState.Error
        waiting -> LibraryUiState.Starting
        engineState == LibraryUiState.Starting -> LibraryUiState.Indexing
        else -> engineState
    }
    // A library that had photos opens as an empty grid that fills in: there is nothing to prepare or announce.
    val hadPhotos = LocalPhotosTimelineLook.current.hadPhotos
    val opening = hadPhotos && presentationState == LibraryUiState.Starting
    // The route's own width, not the window's: a rail or a side panel narrows it.
    BoxWithConstraints(modifier.fillMaxSize()) {
    val wideToolbar = maxWidth >= 600.dp
    // A library that cannot be read or indexed dots the bell, next to the status card.
    val updatesProblems = updatesProblems(engineState, hasInterruptedSaves)
    val gridEdge = com.librestatic.lightforge.core.designsystem.AdaptiveMediaGridDefaults.EdgePadding
    val page = GalleryColorRoles.current.page
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides page.content,
    ) {
    val photosGridState = rememberLazyGridState()
    // The header follows the list that is shown.
    val gridState = audio?.gridState ?: photosGridState
    val audioScrolls by remember(audio) { derivedStateOf { (audio?.gridState?.layoutInfo?.totalItemsCount ?: 0) > 0 } }
    val showsGrid = if (audio != null) audioScrolls else engineState != LibraryUiState.PermissionRequired &&
        !(engineState == LibraryUiState.Error || pagingError != null) &&
        !waiting &&
        entries.itemCount > 0
    val showFilterBar = onFilterToggle != null && (audio != null || opening || thumbnailLoader != null &&
        presentationState != LibraryUiState.PermissionRequired &&
        presentationState != LibraryUiState.Error &&
        presentationState != LibraryUiState.Starting)
    // The stack hint shows once per session, when the first stack is selected, then gets out of the way.
    val stackSelected = selectionMode && entries.itemSnapshotList.items.any { entry ->
        entry is TimelineEntry.Media && entry.value.stack != null && isMediaSelected(entry.value)
    }
    var selectionHintShown by rememberSaveable { mutableStateOf(false) }
    var selectionHintVisible by remember { mutableStateOf(false) }
    LaunchedEffect(stackSelected) {
        if (stackSelected && !selectionHintShown) {
            selectionHintShown = true
            selectionHintVisible = true
            delay(SelectionHintMillis)
        }
        selectionHintVisible = false
    }
    // The header covers the top of the grid, so a vertical swipe that starts on it has to move the grid
    // itself. In split screen the header is most of the window and there would be little else to swipe on.
    val scrollsGrid = Modifier.scrollable(
        state = gridState,
        orientation = Orientation.Vertical,
        enabled = showsGrid,
        reverseDirection = true,
    )
    // Like Google Photos the header lives at the top of the timeline and scrolls away with it; it
    // is not brought back by scrolling up, only by reaching the top again.
    CollapsingHeaderLayout(
        modifier = Modifier.fillMaxSize().background(page.container),
        headerOffsetPx = { headerPx ->
            if (showsGrid) -gridState.headerScrollPx().coerceAtMost(headerPx).toFloat() else 0f
        },
        header = {
        Column(Modifier.fillMaxWidth().background(page.container).then(scrollsGrid)) {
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
                // The Box keeps the weight even while the status is silent, so the actions stay at the end,
                // and a fixed height, so the status coming and going never resizes the row or moves the grid.
                androidx.compose.foundation.layout.Box(
                    Modifier.weight(1f).padding(horizontal = GallerySpacing.Md)
                        .then(if (showStatusCards) Modifier.height(CompactStatusHeight) else Modifier),
                    contentAlignment = androidx.compose.ui.Alignment.CenterStart,
                ) {
                    if (showStatusCards) LibraryIndexStatus(
                        state = presentationState,
                        background = backgroundStatus,
                        compact = true,
                        graceMillis = if (hadPhotos) KnownLibraryGraceMillis else LibraryPreparingGraceMillis,
                    )
                }
            } else {
                // Narrow windows show the status as a one-line pill in the same row, never as a banner
                // below it: a banner coming and going would push the whole timeline up and down.
                androidx.compose.foundation.layout.Box(
                    Modifier.weight(1f).padding(horizontal = GallerySpacing.Sm),
                    contentAlignment = androidx.compose.ui.Alignment.CenterStart,
                ) {
                    if (showStatusCards) LibraryIndexStatus(
                        state = presentationState,
                        background = backgroundStatus,
                        inline = true,
                        graceMillis = if (hadPhotos) KnownLibraryGraceMillis else LibraryPreparingGraceMillis,
                    )
                }
            }
            if (showNavigationActions) {
                // Create lives in the navigation, so the header keeps only Updates and an overflow.
                UpdatesAction(
                    onClick = if (activeExportCount > 0) onOpenExportQueue else onOpenUpdates,
                    attention = updatesProblems.isNotEmpty(),
                    activeExportCount = activeExportCount,
                    contentDescription = activeExportDescription ?: updatesDescription(updatesProblems),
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
        if (highlights.isNotEmpty() && thumbnailLoader != null) {
            val cards = androidx.compose.foundation.lazy.rememberLazyListState()
            RevealReturningCards(cards, highlights.map(PhotoHighlightUi::id))
            LazyRow(
                state = cards,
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
                    totalCount = scrubberIndex?.total.takeIf { audio == null },
                    wide = wideToolbar,
                    available = offeredFilters,
                    modifier = Modifier.fillMaxWidth().background(page.container).then(scrollsGrid).padding(
                        start = GallerySpacing.Lg,
                        end = if (wideToolbar) GallerySpacing.Lg else GallerySpacing.Xs,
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
            audio != null -> audio.content(headerHeight)
            engineState == LibraryUiState.PermissionRequired ->
                androidx.compose.foundation.layout.Box(fill) { PermissionRequired(onRequestAccess) }
            engineState == LibraryUiState.Error || pagingError != null -> GalleryStateContent(
                title = stringResource(R.string.library_error_title),
                body = stringResource(R.string.library_error_body),
                illustrationDescription = stringResource(R.string.library_error_title),
                modifier = fill,
            )
            opening -> {
                val widthDp = this@BoxWithConstraints.maxWidth.value.toInt()
                densityState.seedFromPreferredColumns(preferredColumns, widthDp, com.librestatic.lightforge.core.designsystem.LocalGridScreen.current)
                PhotosOpeningGrid(densityState.columns(widthDp), gridEdge, fill)
            }
            thumbnailLoader == null || waiting -> {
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
            else -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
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
                    state = photosGridState,
                    topContentPadding = headerHeight,
                    densityState = densityState,
                    preferredColumns = preferredColumns,
                    cropThumbnails = cropThumbnails,
                    onDensityChange = onDensityChange,
                    scrubberIndex = scrubberIndex,
                    onScrubberJump = onScrubberJump,
                    onPositionChange = onPositionChange,
                    selectionMode = selectionMode || choosing,
                    onSelectAll = onSelectAll,
                    onClearSelection = onClearSelection,
                    onSelectDay = onSelectDay,
                    onShareDay = onShareDay,
                    onCreateMemoryFromDay = onCreateMemoryFromDay,
                )
                // Drawn over the timeline, above the selection bar, so the long press that starts a
                // selection keeps painting the tiles under the finger: in the header it pushed the grid
                // down as it appeared and back up as it left, mid-drag.
                AnimatedVisibility(
                    selectionHintVisible,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = galleryBottomContentPadding(GallerySpacing.Md)),
                ) {
                    val active = GalleryColorRoles.current.active
                    Text(
                        stringResource(R.string.timeline_stack_selection_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = active.content,
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Xs)
                            .background(active.container, GalleryShapes.Plate)
                            .padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Sm),
                    )
                }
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
            // How far an export is, is told by its card; here the count is enough.
            Icon(GalleryIcons.Notifications, contentDescription = contentDescription)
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

/** The picture of a card above the timeline. */
fun highlightRequest(cover: TimelineMedia) = ThumbnailRequest(cover.key, cover.generationModified, 360, 420)

@Composable
internal fun HighlightCard(highlight: PhotoHighlightUi, loader: ThumbnailLoader) {
    if (highlight.pending) {
        androidx.compose.foundation.layout.Spacer(Modifier.width(156.dp).height(176.dp))
        return
    }
    val request = remember(highlight.cover) { highlightRequest(highlight.cover) }
    val picture by key(request, loader) {
        produceState(MediaTilePicture(loader.cached(request) ?: loader.saved(request.mediaKey)), request, loader) {
            if (value.bitmap == null) value = MediaTilePicture(loader.awaitSaved(request.mediaKey))
            if (loader.cached(request) == null) {
                value = try { MediaTilePicture(loader.load(request)) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { value.copy(failed = true) }
            }
        }
    }
    var menu by remember { mutableStateOf(false) }
    val hide = stringResource(R.string.memory_card_hide)
    val hideAll = stringResource(R.string.memory_card_hide_all)
    val actions = listOfNotNull(
        highlight.onHide?.let { hide to it },
        highlight.onHideAll?.let { hideAll to it },
    )
    Card(
        Modifier.width(156.dp).height(176.dp).testTag("memory-card")
            // Clipped first, so that the touch feedback keeps the corners.
            .clip(GalleryShapes.Card)
            .combinedClickable(
                onClick = highlight.onClick,
                onLongClick = if (actions.isEmpty()) null else ({ menu = true }),
            )
            .semantics {
                customActions = actions.map { (label, action) -> CustomAccessibilityAction(label) { action(); true } }
            },
        shape = GalleryShapes.Card,
    ) {
        GalleryDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            highlight.onHide?.let {
                GalleryMenuItem(hide, onClick = { menu = false; it() }, icon = GalleryIcons.VisibilityOff, testTag = "memory-card-hide")
            }
            highlight.onHideAll?.let {
                GalleryMenuItem(hideAll, onClick = { menu = false; it() }, icon = GalleryIcons.Close, testTag = "memory-card-hide-all")
            }
        }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().clip(GalleryShapes.Card)) {
            picture.bitmap?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize().background(GalleryScrims.bottom()),
            )
            if (picture.bitmap == null && picture.failed) {
                // Above the title.
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(bottom = 56.dp), Alignment.Center) {
                    BrokenMediaPlate(highlight.cover.kind == MediaKind.Video)
                }
            }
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
            MediaTileWholeMenuItem(onDone = { expanded = false })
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

val PhotosGrouping.labelRes: Int
    get() = when (this) {
        PhotosGrouping.Day -> R.string.photos_group_day
        PhotosGrouping.Month -> R.string.photos_group_month
        PhotosGrouping.Year -> R.string.photos_group_year
        PhotosGrouping.None -> R.string.photos_group_none
    }

/** A list of audio for [LibraryPhotosRoute]; [content] leaves room for the header above its first file. */
class PhotosAudioList(val gridState: LazyGridState, val content: @Composable (topPadding: Dp) -> Unit)

/**
 * Scroll distance of the timeline from its top, in pixels, for a grid whose first item starts
 * below the header ([topContentPadding]). Large once the first item has left the screen; 0 while
 * the grid has not laid anything out yet.
 */
fun LazyGridState.headerScrollPx(): Int {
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
fun CollapsingHeaderLayout(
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
    val headerHeightPx = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val scrollPx = androidx.compose.runtime.rememberUpdatedState { if (stickyActive) stickyScrollPx() else 0 }
    val topCover: () -> Int = remember {
        {
            stickyChipsCover(
                headerPx = headerHeightPx.intValue.toFloat(),
                chipsPx = stickyHeight.intValue.toFloat(),
                scrollPx = scrollPx.value().toFloat(),
                offset = hideOffset.floatValue,
            )
        }
    }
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
        headerHeightPx.intValue = headerHeight
        val contentPlaceables = subcompose("content") {
            androidx.compose.runtime.CompositionLocalProvider(LocalTimelineTopCover provides topCover) {
                content((headerHeight + stickyPx).toDp())
            }
        }.map { it.measure(constraints) }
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
