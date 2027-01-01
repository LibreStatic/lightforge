package com.librestatic.lightforge.core.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.map
import com.librestatic.lightforge.core.database.ServerItemsVolume
import com.librestatic.lightforge.core.database.StackTimelineRow
import com.librestatic.lightforge.core.database.TimelineKeyset
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineDayCover
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.preferences.LibrarySort
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.TimelinePagingSource
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.audioKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.preferences.LibraryGrouping
import com.librestatic.lightforge.core.preferences.LibrarySettings
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GalleryTimelineRepository(private val database: GalleryDatabase) {
    private val sources = PagingInvalidator()

    /** Reloads every live timeline page from Room, whether or not Room saw a table change. */
    fun invalidate() = sources.invalidate()

    fun timeline(
        zoneId: ZoneId,
        settings: LibrarySettings = LibrarySettings(),
        collapseStacks: Boolean = true,
        anchor: TimelineAnchor? = null,
        /** Advanced storage mode: hidden items to merge in by the library sort order. */
        hidden: List<TimelineMedia> = emptyList(),
        /** Whether a server collection is shown in Photos. Without one every query is the one of the device alone. */
        servers: Boolean = false,
        /** The kinds of audio among the photos. Without any, the same as without servers. */
        audio: Set<AudioKind> = emptySet(),
    ): Flow<PagingData<TimelineEntry>> {
        val config =
            PagingConfig(
                pageSize = 120,
                initialLoadSize = initialTimelineLoad(anchor),
                prefetchDistance = 180,
                enablePlaceholders = false,
                maxSize = 720,
            )
        val keyset = settings == LibrarySettings()
        val rows: Flow<PagingData<TimelineMedia>> =
            if (collapseStacks) {
                    val stackRows: Flow<PagingData<StackTimelineRow>> =
                        if (servers || audio.isNotEmpty()) {
                            Pager(
                                    config,
                                    initialKey = anchor?.let { anchorPlace(it, zoneId, settings) },
                                    pagingSourceFactory = sources.track { ServerTimelinePagingSource(database, settings, servers, audio) },
                                )
                                .flow
                        } else if (keyset) {
                            Pager(
                                    config,
                                    initialKey = anchor?.let { anchorKeyset(it, zoneId) },
                                    pagingSourceFactory = sources.track {
                                        StackTimelinePagingSource(database)
                                    },
                                )
                                .flow
                        } else {
                            flow { emit(anchor?.let { anchorOffset(it, zoneId, settings, true) }) }
                                .flatMapLatest { offset ->
                                    Pager(
                                            config,
                                            initialKey = offset,
                                            pagingSourceFactory = sources.track {
                                                database
                                                    .libraryDao()
                                                    .rawStackTimelinePagingSource(
                                                        GalleryTimelineQuery.stacked(settings)
                                                    )
                                            },
                                        )
                                        .flow
                                }
                        }
                    stackRows.map { data ->
                        data.map { row ->
                            row.media
                                .toTimelineMedia()
                                .copy(
                                    stack =
                                        row.timelineStackId?.let { id ->
                                            com.librestatic.lightforge.core.model.TimelineStack(
                                                id,
                                                requireNotNull(row.timelineStackRevision),
                                                row.timelineStackCount,
                                            )
                                        }
                                )
                        }
                    }
            } else {
                val plainRows: Flow<PagingData<MediaItemEntity>> =
                    if (keyset) {
                        Pager(
                                config,
                                initialKey = anchor?.let { anchorKeyset(it, zoneId) },
                                pagingSourceFactory = sources.track { TimelinePagingSource(database) },
                            )
                            .flow
                    } else {
                        flow { emit(anchor?.let { anchorOffset(it, zoneId, settings, false) }) }
                            .flatMapLatest { offset ->
                                Pager(
                                        config,
                                        initialKey = offset,
                                        pagingSourceFactory = sources.track {
                                            database
                                                .libraryDao()
                                                .rawTimelinePagingSource(GalleryTimelineQuery.build(settings))
                                        },
                                    )
                                    .flow
                            }
                    }
                plainRows.map { data -> data.map { it.toTimelineMedia() } }
            }
        return rows.map { data ->
            // A hidden-folder scan can return rows the library already shows (dot-path media, or a folder another
            // app marked .nomedia before the next sweep); the library row wins.
            val extra =
                if (hidden.isEmpty()) hidden
                else withoutLibraryKeys(hidden, database.libraryDao().libraryKeysAmong(hidden.map { it.key }))
            val media = mergeHidden(data, extra, settings, zoneId).map { TimelineEntry.Media(it) as TimelineEntry }
            if (settings.grouping == LibraryGrouping.None) media
            else
                media.insertSeparators { before: TimelineEntry?, after: TimelineEntry? ->
                    val afterMedia =
                        (after as? TimelineEntry.Media)?.value ?: return@insertSeparators null
                    val beforeGroup =
                        (before as? TimelineEntry.Media)
                            ?.value
                            ?.dateGroup(zoneId, settings.grouping)
                    val afterGroup = afterMedia.dateGroup(zoneId, settings.grouping)
                    if (beforeGroup != afterGroup)
                        TimelineEntry.DayHeader(afterGroup.first, afterGroup.second)
                    else null
                }
        }
    }

    /**
     * Per-day histogram of exactly the rows [timeline] shows, or null when the sort is not by
     * date taken (the only order whose position the scrubber can express as a date).
     */
    @OptIn(FlowPreview::class)
    fun timelineIndex(settings: LibrarySettings, collapseStacks: Boolean, servers: Boolean = false, audio: Set<AudioKind> = emptySet()): Flow<TimelineIndex?> {
        if (settings.sort != LibrarySort.DateTaken) return flowOf(null)
        if (audio.isNotEmpty() && with(ServerTimelineQuery) { settings.showsEverything() }) {
            return combine(timelineIndex(settings, collapseStacks, servers), audioDays(settings, audio)) { photos, days -> photos?.plus(days) }
                .flowOn(Dispatchers.Default)
        }
        if (servers) {
            return combine(timelineIndex(settings, collapseStacks), serverDays(settings)) { device, days -> device?.plus(days) }
                .flowOn(Dispatchers.Default)
        }
        return database
            .libraryDao()
            .timelineDayCounts(GalleryTimelineQuery.dayCounts(settings, collapseStacks))
            .debounce(IndexDebounceMillis)
            .map { rows ->
                TimelineIndex(
                    rows.map { row ->
                        val id = row.mediaStoreId
                        val volume = row.volumeName
                        val cover = if (id != null && id >= 0 && !volume.isNullOrBlank()) {
                            TimelineDayCover(MediaKey(volume, id), (row.generationModified ?: 0L).coerceAtLeast(0L))
                        } else {
                            null
                        }
                        TimelineDayBucket(LocalDate.parse(row.day).toEpochDay(), row.count, cover)
                    },
                    settings.ascending,
                )
            }
            .flowOn(Dispatchers.Default)
    }

    /**
     * The days of the photos of servers. They are counted apart from the ones of the device, so that a collection that
     * is being read does not make the app count the whole library each time.
     */
    @OptIn(FlowPreview::class)
    private fun serverDays(settings: LibrarySettings): Flow<List<TimelineDayBucket>> {
        val dao = database.serverItemsDao()
        val zone = ZoneId.systemDefault()
        return dao.observeDates()
            .debounce(IndexDebounceMillis)
            .map { range ->
                val first = range.oldest ?: return@map emptyList()
                val offsets = ServerTimelineQuery.offsets(zone, first, range.newest ?: first)
                dao.dayCounts(ServerTimelineQuery.serverDayCounts(settings, offsets)).map { row ->
                    val cover = row.mediaStoreId?.let { TimelineDayCover(MediaKey(ServerItemsVolume, it), row.generationModified ?: 0) }
                    TimelineDayBucket(LocalDate.parse(row.day).toEpochDay(), row.count, cover)
                }
            }
    }

    @OptIn(FlowPreview::class)
    private fun audioDays(settings: LibrarySettings, kinds: Set<AudioKind>): Flow<List<TimelineDayBucket>> {
        val dao = database.audioDao()
        val zone = ZoneId.systemDefault()
        return dao.observeDates(kinds.map { it.key })
            .debounce(IndexDebounceMillis)
            .map { range ->
                val first = range.oldest ?: return@map emptyList()
                val offsets = ServerTimelineQuery.offsets(zone, first, range.newest ?: first)
                // No picture: the day keeps the one of a photo.
                dao.dayCounts(ServerTimelineQuery.audioDayCounts(settings, kinds, offsets))
                    .map { TimelineDayBucket(LocalDate.parse(it.day).toEpochDay(), it.count, null) }
            }
    }

    /** Beyond the row before the anchor day, or date, in the direction of the list. */
    private fun anchorPlace(anchor: TimelineAnchor, zoneId: ZoneId, settings: LibrarySettings) =
        if (settings.ascending) {
            val start = anchor.fromMillis ?: LocalDate.ofEpochDay(anchor.epochDay).atStartOfDay(zoneId).toInstant().toEpochMilli()
            ServerTimelineQuery.place(start, 0, "!")
        } else {
            anchorKeyset(anchor, zoneId).let { ServerTimelineQuery.place(it.timelineSortMillis, it.mediaStoreId, it.volumeName) }
        }

    /** Exclusive upper bound that sorts just after every row of the anchor day. */
    private fun anchorKeyset(anchor: TimelineAnchor, zoneId: ZoneId) =
        TimelineKeyset(
            anchor.fromMillis ?: LocalDate.ofEpochDay(anchor.epochDay + 1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1,
            Long.MAX_VALUE,
            "\uFFFF",
        )

    private suspend fun anchorOffset(
        anchor: TimelineAnchor,
        zoneId: ZoneId,
        settings: LibrarySettings,
        collapsed: Boolean,
    ): Int {
        val exact = anchor.fromMillis
        val boundary = if (exact != null) (if (settings.ascending) exact else exact + 1) else
            LocalDate.ofEpochDay(if (settings.ascending) anchor.epochDay else anchor.epochDay + 1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()
        return database
            .libraryDao()
            .timelineRowCount(GalleryTimelineQuery.rowsBefore(settings, collapsed, boundary))
    }

    /** Selection is the current filtered membership, never hidden/archived/inaccessible photos. */
    suspend fun selectStack(
        stack: com.librestatic.lightforge.core.model.TimelineStack,
        settings: LibrarySettings,
    ): List<TimelineMedia> {
        val rows =
            database
                .libraryDao()
                .stackTimelineSelection(
                    GalleryTimelineQuery.stackSelection(settings, stack.id, stack.revision)
                )
        if (rows.size != stack.count || rows.size !in 2..500) throw PhotoStackChanged()
        return rows.map { it.toTimelineMedia() }
    }
}

/** The same index with more photos in it. A day keeps the picture it had. */
internal fun TimelineIndex.plus(more: List<TimelineDayBucket>): TimelineIndex {
    if (more.isEmpty()) return this
    val all = (days + more).groupBy { it.epochDay }.values.map { same ->
        if (same.size == 1) same[0]
        else TimelineDayBucket(same[0].epochDay, same.sumOf { it.count }, same.firstNotNullOfOrNull { it.cover })
    }
    return TimelineIndex(if (ascending) all.sortedBy { it.epochDay } else all.sortedByDescending { it.epochDay }, ascending)
}

internal const val IndexDebounceMillis = 250L

/** Rows of the first page: twice the rows above the target, since rows can appear among them. */
internal fun initialTimelineLoad(anchor: TimelineAnchor?): Int =
    (180 + 2 * (anchor?.rowsAbove ?: 0)).coerceAtMost(500)

internal fun TimelineMedia.epochDay(zoneId: ZoneId): Long =
    Instant.ofEpochMilli(timelineSortMillis).atZone(zoneId).toLocalDate().toEpochDay()

internal fun TimelineMedia.dateGroup(
    zoneId: ZoneId,
    grouping: LibraryGrouping,
): Pair<Long, TimelineGrouping> {
    val date = Instant.ofEpochMilli(timelineSortMillis).atZone(zoneId).toLocalDate()
    return when (grouping) {
        LibraryGrouping.Day -> date.toEpochDay() to TimelineGrouping.Day
        LibraryGrouping.Month -> date.withDayOfMonth(1).toEpochDay() to TimelineGrouping.Month
        LibraryGrouping.Year -> date.withDayOfYear(1).toEpochDay() to TimelineGrouping.Year
        LibraryGrouping.None -> error("No date group requested")
    }
}

/** The one mapping from a library row to the item every screen shows, so none of them opens a photo without its name. */
fun MediaItemEntity.toTimelineMedia() =
    TimelineMedia(
        key = if (mediaType == ServerTimelineQuery.AudioType) audioKey(volumeName, mediaStoreId) else MediaKey(volumeName, mediaStoreId),
        kind = if (mediaType == 3) MediaKind.Video else MediaKind.Image,
        generationModified = generationModified,
        timelineSortMillis = timelineSortMillis,
        width = width,
        height = height,
        durationMillis = durationMillis,
        dateExpiresMillis = dateExpiresSeconds?.times(1_000),
        isFavorite = isFavorite,
        isTrashed = isTrashed,
        displayName = displayName,
        relativePath = relativePath,
        sizeBytes = sizeBytes,
        dateModifiedSeconds = dateModifiedSeconds,
        detailsPending = needsProbe,
    )
