package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.background
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuDefaults
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryMenuIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.AnalysisProgress
import com.librestatic.lightforge.core.model.AnalysisWait
import com.librestatic.lightforge.core.model.EditorSaveProgress
import com.librestatic.lightforge.core.model.EditorSaveStage
import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.withPendingSaveTiles
import androidx.compose.ui.graphics.asImageBitmap
import com.librestatic.lightforge.core.model.GrantLevel
import com.librestatic.lightforge.core.model.LibraryAccess
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineDayCover
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf

// Debug-only, zero-argument entry points for tools/compose-driver and Android Studio previews.
// Each one feeds a fake timeline into the real LibraryPhotosRoute. Thumbnails are flat tones decoded
// by a fake source (they stay placeholders where the renderer has no native bitmaps).

/** Three days of media (2, 7 and 12 items) with the filter row, sort menu and per-day counts. */
@Preview
@Composable
fun PhotosTimelinePreview() = PhotosFrame()

/** A launch over a library that had photos: the empty grid that stands in until the first ones load. */
@Preview
@Composable
fun PhotosOpeningPreview() = androidx.compose.runtime.CompositionLocalProvider(
    LocalPhotosTimelineLook provides PhotosTimelineLook(hadPhotos = true),
) { PhotosFrame(engineState = LibraryUiState.Starting) }

/** The same timeline mid-selection: tiles show their checkboxes, headers their group toggles. */
@Preview
@Composable
fun PhotosSelectionPreview() = PhotosFrame(initialSelection = setOf(3L, 4L, 10L))

/** A filter that matches nothing offers to show everything again. */
@Preview
@Composable
fun PhotosServerPreview() = PhotosFrame(servers = true)

@Preview
@Composable
fun PhotosMemoriesPreview() = PhotosFrame(memories = true)

@Preview
@Composable
fun PhotosFilterEmptyPreview() = PhotosFrame(initialFilters = setOf(PhotosFilter.Raw), days = emptyList())

/** Two type chips on together (Photos and Videos) and, in advanced storage mode, the overflow offers hidden items and grouping. */
@Preview
@Composable
fun PhotosMultiFilterPreview() =
    PhotosFrame(initialFilters = setOf(PhotosFilter.Photos, PhotosFilter.Videos), canShowHidden = true)

/**
 * "Go to date": the calendar the date pill opens, over two years of media with gaps, each day
 * showing its first item. Rendered as the sheet's content so the driver sees it without a window.
 */
@Preview
@Composable
fun PhotosDatePickerPreview() = DatePickerFrame(::previewThumbnailLoader)

/** The same calendar when no photo can be read. */
@Preview
@Composable
fun PhotosDatePickerBrokenPreview() = DatePickerFrame(::brokenThumbnailLoader)

/** The cards above the timeline with a damaged photo, a damaged video and a readable photo. */
@Preview
@Composable
fun PhotosHighlightsBrokenPreview() = LightforgeTheme {
    val media = remember { sampleTimeline(SampleDays).filterIsInstance<TimelineEntry.Media>().map { it.value } }
    val broken = remember { brokenThumbnailLoader() }
    val readable = remember { previewThumbnailLoader() }
    Surface {
        androidx.compose.foundation.layout.Column {
            HighlightCard(PhotoHighlightUi("a", "A weekend in the mountains", media.first { it.kind == MediaKind.Image }) {}, broken)
            HighlightCard(PhotoHighlightUi("b", "Birthday", media.first { it.kind == MediaKind.Video }) {}, broken)
            HighlightCard(PhotoHighlightUi("c", "Birthday", media.first()) {}, readable)
        }
    }
}

private fun brokenThumbnailLoader() = ThumbnailLoader(
    source = { _, _ -> throw java.io.IOException("damaged") }, maxCacheBytes = 1L * 1024 * 1024, threadCount = 1,
)

@Composable
private fun DatePickerFrame(thumbnails: () -> ThumbnailLoader) {
    val loader = remember { thumbnails() }
    DisposableEffect(loader) { onDispose { loader.close() } }
    val index = remember { sampleIndex(sampleTimeline(PickerDays)) }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            TimelineDatePickerContent(
                index = index,
                loader = loader,
                shownDay = LocalDate.of(2026, 9, 27).toEpochDay(),
                onPick = {},
                today = LocalDate.of(2026, 9, 28),
            )
        }
    }
}

/**
 * A cold start that indexes for a while: the status card turns into a "Library ready" confirmation
 * (with the running face analysis under the title) that stays until "Got it", and then softens into
 * a quiet, non-dismissable information card.
 */
@Preview
@Composable
fun PhotosColdStartPreview() {
    var engineState by remember { mutableStateOf(LibraryUiState.Indexing) }
    LaunchedEffect(Unit) {
        delay(3_000)
        engineState = LibraryUiState.Ready
    }
    PhotosFrame(engineState = engineState, backgroundStatus = FacesRunning)
}

/** Cold start over an already-indexed library while faces are analysed: the soft busy card, no confirmation. */
@Preview
@Composable
fun PhotosStatusSoftBusyPreview() =
    PhotosFrame(backgroundStatus = FacesRunning)

/** Cold start over a library with nothing left to do: no status card and no reserved space. */
@Preview
@Composable
fun PhotosStatusSoftIdlePreview() = PhotosFrame()

/** Analysis held back by the battery saver: the soft card gives the reason instead of progress. */
@Preview
@Composable
fun PhotosStatusSoftWaitingPreview() = PhotosFrame(
    backgroundStatus = LibraryBackgroundStatus(
        LibraryBackgroundWork.Faces,
        waitingOn = LibraryBackgroundWait.Battery,
        progress = FacesRunning.progress?.copy(running = false, etaMillis = null, waitReason = AnalysisWait.Battery),
    ),
)

/** "Show status in Photos" off: no card in any state, and no space reserved for it. */
@Preview
@Composable
fun PhotosStatusHiddenPreview() =
    PhotosFrame(backgroundStatus = FacesRunning, showStatusCards = false)

/** Day headers named relative to today: Today, Yesterday, a weekday, a dated day this year and one from another year. */
@Preview
@Composable
fun PhotosDatedPreview() {
    val today = LocalDate.now()
    PhotosFrame(
        days = listOf(
            today to 2,
            today.minusDays(1) to 3,
            today.minusDays(3) to 4,
            (today.minusDays(20).takeIf { it.year == today.year } ?: today.withDayOfYear(1)) to 3,
            today.minusYears(1) to 3,
        ),
    )
}

/** Many one to three item days over several months: they flow one after another and each month starts a row. */
@Preview
@Composable
fun PhotosPackedTimelinePreview() = PhotosFrame(days = FlowingDays)

/** The same days with four columns on a phone. */
@Preview
@Composable
fun PhotosPackedTimeline4Preview() = PhotosFrame(days = FlowingDays, preferredColumns = 4)

/** The same days with six columns, where a day of one photo has room for little more than the date. */
@Preview
@Composable
fun PhotosPackedTimeline6Preview() = PhotosFrame(days = FlowingDays, preferredColumns = 6)

/** The most columns the settings offer. */
@Preview
@Composable
fun PhotosPackedTimeline13Preview() = PhotosFrame(days = FlowingDays, preferredColumns = 13)

/** Days that share rows while selecting: one whole day, part of another and the rest untouched. */
@Preview
@Composable
fun PhotosPackedSelectionPreview() =
    PhotosFrame(days = FlowingDays, preferredColumns = 4, initialSelection = setOf(1L, 2L, 4L, 11L))

/** Days of today, this week and another year, sharing rows. */
@Preview
@Composable
fun PhotosPackedDatesPreview() {
    val today = LocalDate.now()
    val lastYear = LocalDate.of(today.year - 1, 9, 28)
    PhotosFrame(
        days = listOf(today to 1, today.minusDays(1) to 1, today.minusDays(3) to 2, today.minusDays(5) to 5) +
            listOf(0 to 1, 1 to 1, 2 to 3, 5 to 1, 6 to 7).map { (back, n) -> lastYear.minusDays(back.toLong()) to n },
        preferredColumns = 4,
    )
}

/** Days that share rows with some photos shown larger. */
@Preview
@Composable
fun PhotosPackedFeaturedPreview() = androidx.compose.runtime.CompositionLocalProvider(
    LocalPhotosTimelineLook provides PhotosTimelineLook(
        featured = mapOf(4L to FeaturedSize.Medium, 11L to FeaturedSize.Medium, 20L to FeaturedSize.Large, 24L to FeaturedSize.Large)
            .mapKeys { MediaKey("external_primary", it.key) },
    ),
) { PhotosFrame(days = FlowingDays, preferredColumns = 4) }

private val FlowingDays = buildList {
    listOf(28 to 2, 27 to 1, 25 to 3, 24 to 1, 22 to 2, 21 to 2, 19 to 1, 18 to 3, 15 to 1, 14 to 12, 12 to 2, 10 to 1, 9 to 1, 7 to 3, 3 to 1, 2 to 2)
        .forEach { (d, n) -> add(LocalDate.of(2026, 9, d) to n) }
    listOf(30 to 1, 29 to 1, 27 to 2, 20 to 3, 19 to 1, 11 to 2, 2 to 1)
        .forEach { (d, n) -> add(LocalDate.of(2026, 8, d) to n) }
    listOf(31 to 2, 17 to 1, 16 to 1).forEach { (d, n) -> add(LocalDate.of(2026, 7, d) to n) }
}

/** Library problem: the status card shows (with the dotted bell) over the error state. */
@Preview
@Composable
fun PhotosStatusErrorPreview() = PhotosFrame(engineState = LibraryUiState.Error)

private val FacesRunning = LibraryBackgroundStatus(
    work = LibraryBackgroundWork.Faces,
    progress = AnalysisProgress(
        processed = 4_210,
        total = 13_600,
        remaining = 9_390,
        etaMillis = 25 * 60_000L,
        running = true,
    ),
)

/** The audio of the device and of servers behind its chip, with and without a cover. */
@Preview
@Composable
fun PhotosAudioListPreview() {
    val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    PhotosFrame(
        initialFilters = setOf(PhotosFilter.Audio),
        offeredFilters = PhotosFilter.entries.sortedBy { if (it == PhotosFilter.Audio) 2.5 else it.ordinal.toDouble() },
        audio = PhotosAudioList(state) { top -> PreviewAudioGrid(state, top) },
    )
}

/** Audio mixed in with the photos: the chips have room for one more, and nothing is chosen. */
@Preview
@Composable
fun PhotosAudioChipPreview() = PhotosFrame(offeredFilters = PhotosFilter.entries.sortedBy { if (it == PhotosFilter.Audio) 2.5 else it.ordinal.toDouble() })

@Composable
private fun PreviewAudioGrid(state: androidx.compose.foundation.lazy.grid.LazyGridState, top: androidx.compose.ui.unit.Dp) {
    val names = listOf("Voice note.m4a", "Interview with the whole team, second part.mp3", "Song.flac", "Rain.ogg", "Podcast 12.mp3")
    FolderGrid(
        gridState = state,
        densityState = rememberTimelineDensityState(),
        tileCount = names.size,
        tag = "audio-grid",
        places = remember { FolderGridPlaces() },
        narrowWhenFew = false,
        topPadding = top,
    ) {
        tiles(names.size, key = { names[it] }, media = true) { index ->
            com.librestatic.lightforge.core.designsystem.AudioGridTile(
                name = names[index],
                durationMillis = if (index == 3) 0 else 65_000L * (index + 1),
                supportingText = "12 Aug",
                selected = index == 2,
                selecting = true,
                cover = if (index % 2 == 0) null else ({
                    androidx.compose.foundation.layout.Box(
                        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFFE0C080)),
                    )
                }),
            )
        }
    }
}

@Composable
private fun PhotosFrame(
    engineState: LibraryUiState = LibraryUiState.Ready,
    initialSelection: Set<Long> = emptySet(),
    initialFilters: Set<PhotosFilter> = emptySet(),
    canShowHidden: Boolean = false,
    days: List<Pair<LocalDate, Int>> = SampleDays,
    backgroundStatus: LibraryBackgroundStatus? = null,
    showStatusCards: Boolean = true,
    pendingSaves: List<PendingEditorSave> = emptyList(),
    preferredColumns: Int? = null,
    offeredFilters: List<PhotosFilter> = PictureFilters,
    audio: PhotosAudioList? = null,
    /** Every third photo is one of a server, which its mark says. */
    servers: Boolean = false,
    /** The cards with memories above the list; each one can be hidden. */
    memories: Boolean = false,
) {
    var hiddenCards by remember { mutableStateOf(emptySet<String>()) }
    var filters by remember { mutableStateOf(initialFilters) }
    var grouping by remember { mutableStateOf(PhotosGrouping.Day) }
    var showHidden by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(PhotosSort.Newest) }
    var selected by remember { mutableStateOf(initialSelection) }
    val loader = remember { previewThumbnailLoader() }
    DisposableEffect(loader) { onDispose { loader.close() } }
    val timeline = remember(days, pendingSaves) {
        // The real injection the ViewModel applies to the paging stream.
        val slots = pendingSaves.map(PendingEditorSave::toSlot)
        sampleTimeline(days).flatMap { withPendingSaveTiles(it, slots) }.map { entry ->
            val media = (entry as? TimelineEntry.Media)?.value
            if (!servers || media == null || media.key.mediaStoreId % 3L != 0L) entry
            else TimelineEntry.Media(media.copy(key = MediaKey(com.librestatic.lightforge.core.model.ServerVolume, media.key.mediaStoreId)))
        }
    }
    val entries = remember(timeline) { flowOf(PagingData.from(timeline)) }.collectAsLazyPagingItems()
    val index = remember(timeline) { sampleIndex(timeline) }
    val media = timeline.filterIsInstance<TimelineEntry.Media>().map { it.value }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalPendingEditorSaves provides remember(pendingSaves) { mutableStateOf(pendingSaves) },
            ) {
            LibraryPhotosRoute(
                access = LibraryAccess(GrantLevel.Full, GrantLevel.Full, unredactedLocation = true),
                highlights = if (!memories) emptyList() else listOf("1 year ago", "2 years ago")
                    .filterNot { it in hiddenCards }
                    .mapIndexed { at, title ->
                        PhotoHighlightUi(
                            id = title, title = title, cover = media[at * 3],
                            onHide = { hiddenCards = hiddenCards + title },
                            onHideAll = { hiddenCards = setOf("1 year ago", "2 years ago") },
                        ) {}
                    },
                engineState = engineState,
                backgroundStatus = backgroundStatus,
                showStatusCards = showStatusCards,
                entries = entries,
                thumbnailLoader = loader,
                onRequestAccess = {},
                onMediaClick = { item ->
                    if (selected.isNotEmpty()) selected = selected.toggle(item.key.mediaStoreId)
                },
                isMediaSelected = { it.key.mediaStoreId in selected },
                onMediaSelectionChange = { item, on ->
                    selected = if (on) selected + item.key.mediaStoreId else selected - item.key.mediaStoreId
                },
                selectionMode = selected.isNotEmpty(),
                scrubberIndex = index,
                preferredColumns = preferredColumns,
                filters = filters,
                audio = audio.takeIf { PhotosFilter.Audio in filters },
                offeredFilters = offeredFilters,
                onFilterToggle = { kind ->
                    filters = when {
                        kind == PhotosFilter.All -> emptySet()
                        kind in filters -> filters - kind
                        else -> filters + kind
                    }
                },
                grouping = grouping,
                onGroupingChange = { grouping = it },
                canShowHidden = canShowHidden,
                showHidden = showHidden,
                onShowHiddenChange = { showHidden = it },
                sort = sort,
                onSortChange = { sort = it },
                onSelectAll = { selected = media.mapTo(mutableSetOf()) { it.key.mediaStoreId } },
                onClearSelection = { selected = emptySet() },
                onSelectDay = { day ->
                    selected = media.filter {
                        java.time.Instant.ofEpochMilli(it.timelineSortMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() == day
                    }.mapTo(mutableSetOf()) { it.key.mediaStoreId }
                },
                onShareDay = {},
                onCreateMemoryFromDay = {},
            )
            }
        }
    }
}

/**
 * Two edited copies still being saved in the background, placed before their sources in today's group: faded pictures
 * without a progress mark, whatever is known about how far they are.
 */
@Preview
@Composable
fun PhotosPendingSavePreview() {
    val preview = remember {
        Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFB4878F.toInt()) }.asImageBitmap()
    }
    PhotosFrame(
        pendingSaves = listOf(
            PendingEditorSave(
                1, MediaKey("external_primary", 1), preview, EditorSaveProgress(EditorSaveStage.Saving, 0.42f),
            ),
            PendingEditorSave(
                2, MediaKey("external_primary", 2), preview, EditorSaveProgress(EditorSaveStage.Preparing),
            ),
        ),
    )
}

/**
 * The timeline as a picker with "Show details" in its menu (adding to the private album, choosing photos of a stack).
 */
@Preview
@Composable
fun PhotosTimelinePickerPreview() {
    var details by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf(3L)) }
    val loader = remember { previewThumbnailLoader() }
    DisposableEffect(loader) { onDispose { loader.close() } }
    val entries = remember { flowOf(PagingData.from(sampleTimeline(SampleDays))) }.collectAsLazyPagingItems()
    LightforgeTheme {
        androidx.compose.runtime.CompositionLocalProvider(
            com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings provides
                com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings(showDetails = details),
            com.librestatic.lightforge.core.designsystem.LocalMediaTileDetailsChange provides { details = it },
        ) {
            Surface(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.Column {
                    com.librestatic.lightforge.core.designsystem.GalleryTopAppBar(
                        title = "Add to private album",
                        onBack = {},
                        actions = { com.librestatic.lightforge.core.designsystem.MediaTileDetailsOverflow() },
                    )
                    AdaptivePagedPhotosTimeline(
                        entries = entries,
                        thumbnailLoader = loader,
                        modifier = Modifier.fillMaxSize(),
                        onMediaClick = { selected = selected.toggle(it.key.mediaStoreId) },
                        isMediaSelected = { it.key.mediaStoreId in selected },
                        details = details,
                    )
                }
            }
        }
    }
}

private fun Set<Long>.toggle(id: Long) = if (id in this) this - id else this + id

private val SampleDays = listOf(
    LocalDate.of(2026, 9, 28) to 2,
    LocalDate.of(2026, 9, 27) to 7,
    LocalDate.of(2026, 9, 20) to 12,
)

/** Days with media for the date picker: busy and sparse months across a year boundary. */
private val PickerDays = buildList {
    listOf(4, 5, 6, 8, 9, 10, 12, 14, 15, 17, 18, 20, 22, 24, 25, 26, 27, 28)
        .reversed().forEach { add(LocalDate.of(2026, 9, it) to (it % 6) + 1) }
    listOf(30, 21, 7, 3, 1).forEach { add(LocalDate.of(2026, 8, it) to 3) }
    add(LocalDate.of(2026, 6, 14) to 4)
    listOf(31, 24, 2).forEach { add(LocalDate.of(2025, 12, it) to 5) }
}

/** The scrubber index of a sample timeline; each day's cover is its earliest (last listed) item. */
private fun sampleIndex(timeline: List<TimelineEntry>): TimelineIndex {
    val buckets = mutableListOf<TimelineDayBucket>()
    var day: Long? = null
    var items = emptyList<TimelineMedia>()
    fun flush() {
        val current = day ?: return
        val first = items.minByOrNull { it.timelineSortMillis }
        buckets += TimelineDayBucket(
            current,
            items.size,
            first?.let { TimelineDayCover(it.key, it.generationModified) },
        )
    }
    for (entry in timeline) {
        when (entry) {
            is TimelineEntry.DayHeader -> { flush(); day = entry.epochDay; items = emptyList() }
            is TimelineEntry.Media -> items = items + entry.value
        }
    }
    flush()
    return TimelineIndex(buckets)
}

private fun sampleTimeline(days: List<Pair<LocalDate, Int>>): List<TimelineEntry> {
    var id = 0L
    return days.flatMap { (day, count) ->
        val noon = day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        listOf(TimelineEntry.DayHeader(day.toEpochDay())) + List(count) { position ->
            id += 1
            val video = id % 5 == 0L
            // Every other video is still waiting for the background pass that reads its duration.
            val pending = video && id % 10 == 0L
            TimelineEntry.Media(
                TimelineMedia(
                    key = MediaKey("external_primary", id),
                    kind = if (video) MediaKind.Video else MediaKind.Image,
                    generationModified = 1,
                    timelineSortMillis = noon - position * 60_000L,
                    width = 4000,
                    height = 3000,
                    durationMillis = if (video && !pending) 42_000 else 0,
                    detailsPending = pending,
                    isFavorite = id % 7 == 0L,
                    displayName = "IMG_$id.jpg",
                    sizeBytes = 2_400_000,
                ),
            )
        }
    }
}

/** Fake photo content: one flat tone per item, standing in for decoded pixels. */
private val SampleTones = intArrayOf(
    0xFF8DA9C4.toInt(), 0xFFC9A66B.toInt(), 0xFF7FA77A.toInt(),
    0xFFB4878F.toInt(), 0xFF9C8FC0.toInt(), 0xFF6F9A9E.toInt(),
)

private fun previewThumbnailLoader() = ThumbnailLoader(
    source = { request, _ ->
        Bitmap.createBitmap(request.widthPx, request.heightPx, Bitmap.Config.ARGB_8888).apply {
            eraseColor(SampleTones[(request.mediaKey.mediaStoreId % SampleTones.size).toInt()])
        }
    },
    maxCacheBytes = 16L * 1024 * 1024,
    threadCount = 1,
)

/**
 * The overflow and sort menus drawn inline: the renderer does not capture popup windows, so this
 * lays the real [GalleryMenuItem] rows out in the same container the popup uses.
 */
@Preview
@Composable
fun PhotosMenusPreview() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    MenuCard {
                        GalleryMenuItem("Device folders", {}, icon = GalleryIcons.Folder)
                        GalleryMenuDivider()
                        GalleryMenuItem("Group by", {}, icon = GalleryMenuIcons.GroupBy)
                        GalleryMenuItem("Show hidden items for now", {}, icon = GalleryIcons.Lock, checked = true)
                        GalleryMenuDivider()
                        GalleryMenuItem("Settings", {}, icon = GalleryIcons.Settings)
                        GalleryMenuDivider()
                        GalleryMenuItem("Delete", {}, icon = GalleryIcons.Trash, destructive = true)
                        GalleryMenuItem("Disabled", {}, icon = GalleryIcons.Info, enabled = false)
                    }
                }
                MenuCard {
                    GalleryMenuItem("Select day", {}, icon = GalleryIcons.CheckCircle)
                    GalleryMenuItem("Share day", {}, icon = GalleryIcons.Share)
                    GalleryMenuItem("Create memory from day", {}, icon = GalleryIcons.AutoAwesome)
                }
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    MenuCard {
                        PhotosSort.entries.forEach { option ->
                            GalleryMenuItem(stringResource(option.labelRes), {}, icon = option.icon, checked = option == PhotosSort.Newest, radio = true)
                        }
                    }
                    MenuCard {
                        PhotosGrouping.entries.forEach { option ->
                            GalleryMenuItem(stringResource(option.labelRes), {}, icon = option.icon, checked = option == PhotosGrouping.Month, radio = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 3.dp,
        modifier = Modifier.widthIn(min = GalleryMenuDefaults.MinWidth, max = GalleryMenuDefaults.MaxWidth),
    ) { Column(Modifier.padding(vertical = 8.dp), content = content) }
}

/** Photos of every shape, some of them on a server and one chosen: cut to a square, or whole at two sizes. */
@Preview
@Composable
fun PhotosShapesCroppedPreview() = ShapesFrame(columns = 3, whole = false)

@Preview
@Composable
fun PhotosShapes3Preview() = ShapesFrame(columns = 3, whole = true)

@Preview
@Composable
fun PhotosShapes6Preview() = ShapesFrame(columns = 6, whole = true)

@Preview
@Composable
fun PhotosShapesRoundedPreview() = ShapesFrame(columns = 3, whole = true, gap = 12, rounded = true)

@Preview
@Composable
fun PhotosCroppedRoundedPreview() = ShapesFrame(columns = 3, whole = false, gap = 6, rounded = true)

/** Width and height: horizontal, vertical, square, panorama, very tall, video, wide. */
private val Shapes = listOf(400 to 300, 300 to 400, 300 to 300, 800 to 130, 110 to 800, 480 to 270, 400 to 180)

@Composable
private fun ShapesFrame(columns: Int, whole: Boolean, gap: Int = 2, rounded: Boolean = false) {
    val loader = remember {
        ThumbnailLoader(
            source = { request, _ ->
                val id = request.mediaKey.mediaStoreId
                val (width, height) = Shapes[(id % Shapes.size).toInt()]
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(SampleTones[(id % SampleTones.size).toInt()])
                    val line = android.graphics.Paint().apply { color = 0xFF202020.toInt(); style = android.graphics.Paint.Style.STROKE; strokeWidth = 6f }
                    // Both ends show only when nothing is cut.
                    android.graphics.Canvas(this).drawOval(8f, 8f, width - 8f, height - 8f, line)
                }
            },
            maxCacheBytes = 16L * 1024 * 1024,
            threadCount = 1,
        )
    }
    DisposableEffect(loader) { onDispose { loader.close() } }
    val entries = remember {
        flowOf(
            PagingData.from(
                sampleTimeline(listOf(LocalDate.of(2026, 9, 28) to 9, LocalDate.of(2026, 9, 27) to 28)).map { entry ->
                    if (entry !is TimelineEntry.Media || entry.value.key.mediaStoreId % 4 != 3L) entry
                    else entry.copy(value = entry.value.copy(key = MediaKey(com.librestatic.lightforge.core.model.ServerVolume, entry.value.key.mediaStoreId)))
                },
            ),
        )
    }.collectAsLazyPagingItems()
    val settings = com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings(
        preferredColumns = columns, cropToFill = !whole, gap = gap.dp, roundedCorners = rounded,
    )
    LightforgeTheme {
        androidx.compose.runtime.CompositionLocalProvider(
            com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings provides settings,
        ) {
            Surface(Modifier.fillMaxSize()) {
                AdaptivePagedPhotosTimeline(
                    entries = entries,
                    thumbnailLoader = loader,
                    modifier = Modifier.fillMaxSize(),
                    preferredColumns = columns,
                    isMediaSelected = { it.key.mediaStoreId in setOf(3L, 4L, 10L) },
                )
            }
        }
    }
}
