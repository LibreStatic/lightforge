package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.cachedIn
import androidx.paging.map
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineDayCover
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.PhotosSort
import com.librestatic.lightforge.feature.photos.TimelineDensityState
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.transform

/** What "All files" shows and how, with the same choices as Photos. */
data class RemoteLibraryView(
    val filters: Set<PhotosFilter> = emptySet(),
    val sort: PhotosSort = PhotosSort.Newest,
    val grouping: PhotosGrouping = PhotosGrouping.Day,
) {
    /** Audio is a list of its own, so it is not chosen together with another kind. */
    fun toggled(filter: PhotosFilter) =
        copy(
            filters =
                when {
                    filter == PhotosFilter.All -> emptySet()
                    filter in filters -> filters - filter
                    filter == PhotosFilter.Audio -> setOf(filter)
                    else -> filters - PhotosFilter.Audio + filter
                }
        )

    internal fun shows(ref: RemoteMediaRef): Boolean = filters.show(ref.kind, ref.mimeType)
}

internal fun Set<PhotosFilter>.show(kind: MediaKind?, mimeType: String): Boolean =
    isEmpty() ||
        any {
            when (it) {
                PhotosFilter.All -> true
                // Not among the photos and videos.
                PhotosFilter.Audio -> false
                PhotosFilter.Photos -> kind == MediaKind.Image
                PhotosFilter.Videos -> kind == MediaKind.Video
                PhotosFilter.Animated -> RemoteMediaTypes.isAnimated(mimeType)
                PhotosFilter.Raw -> RemoteMediaTypes.isRaw(mimeType)
            }
        }

/**
 * When a photo was taken, as far as it can be known without opening it: cameras and chat apps write it in the
 * name of the file. Otherwise, the date the server gives for the file.
 */
internal object RemoteDates {
    private val written =
        Regex(
            "(?<!\\d)((?:19|20)\\d{2})[-_.]?(0[1-9]|1[0-2])[-_.]?(0[1-9]|[12]\\d|3[01])" +
                "(?:(?:[-_. T]|\\sat\\s)?([01]\\d|2[0-3])[-_.:h]?([0-5]\\d)[-_.:m]?([0-5]\\d)\\d{0,3})?(?!\\d)"
        )

    fun of(ref: RemoteMediaRef, zone: ZoneId, now: Long = System.currentTimeMillis()): Long =
        inName(ref.name, ref.modifiedMillis, zone)?.takeIf { it in Oldest..now + DayMillis } ?: ref.modifiedMillis

    private fun inName(name: String, modified: Long, zone: ZoneId): Long? {
        // Quick way out: most names without a date have no eight digits either.
        if (name.count { it in '0'..'9' } < 8) return null
        val groups = written.find(name)?.groupValues ?: return null
        val day = runCatching { LocalDate.of(groups[1].toInt(), groups[2].toInt(), groups[3].toInt()) }.getOrNull() ?: return null
        if (groups[4].isEmpty()) {
            // Only the day: the time of the file when it is of that day, so photos of one day keep their order.
            if (modified > 0 && Instant.ofEpochMilli(modified).atZone(zone).toLocalDate() == day) return modified
            return day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        }
        val time = LocalDateTime.of(day, java.time.LocalTime.of(groups[4].toInt(), groups[5].toInt(), groups[6].toInt()))
        // Pixel phones write the time of Greenwich.
        return time.atZone(if (name.startsWith("PXL_")) ZoneOffset.UTC else zone).toInstant().toEpochMilli()
    }

    const val DayMillis = 86_400_000L
    /** 1990: digital photos are not older, and an older date is a number that only looks like one. */
    const val Oldest = 631_152_000_000L
}

/** An ordered picture of everything found on a server at one moment, with its date headers. */
class RemoteTimeline private constructor(
    private val items: Array<Item>,
    private val order: Comparator<Item>,
    /** The first photo of each group, and the day its header shows. Empty when nothing is grouped. */
    private val groupStarts: IntArray,
    private val groupDays: LongArray,
    private val granularity: TimelineGrouping,
    /** Only where the order is that of the dates. */
    val index: TimelineIndex?,
    val view: RemoteLibraryView,
    private val zone: ZoneId,
) {
    internal class Item(val ref: RemoteMediaRef, val time: Long)

    val size: Int
        get() = items.size

    val rowCount: Int
        get() = items.size + groupStarts.size

    val refs: List<RemoteMediaRef>
        get() = items.map { it.ref }

    /** The row of the photo number [position], after the headers above it. */
    private fun rowOf(position: Int): Int {
        val found = groupStarts.binarySearch(position)
        return position + if (found >= 0) found + 1 else -found - 1
    }

    internal fun entries(from: Int, to: Int, media: (RemoteMediaRef, Long) -> TimelineMedia): List<TimelineEntry> {
        if (from >= to) return emptyList()
        // Rows before the header of group g: the photos before it and the g headers above.
        var group = groupStarts.indices.firstOrNullBinary { groupStarts[it] + it >= from } ?: groupStarts.size
        return List(to - from) {
            val row = from + it
            if (group < groupStarts.size && groupStarts[group] + group == row) {
                TimelineEntry.DayHeader(groupDays[group++], granularity)
            } else {
                val item = items[row - group]
                TimelineEntry.Media(media(item.ref, item.time))
            }
        }
    }

    /** Among the photos; negative when it is not here. */
    internal fun positionOf(ref: RemoteMediaRef): Int = items.binarySearch(Item(ref, timeOf(ref, view.sort, zone)), order)

    /** Where [ref] is, or where it would be if it is no longer here. */
    internal fun rowNear(ref: RemoteMediaRef): Int {
        if (items.isEmpty()) return 0
        val found = positionOf(ref)
        return rowOf((if (found >= 0) found else -found - 1).coerceAtMost(items.lastIndex))
    }

    /** The header of [epochDay], or of the first group after it. */
    internal fun rowOfDay(epochDay: Long): Int {
        val ascending = view.sort == PhotosSort.Oldest || view.sort == PhotosSort.LeastRecentlyModified
        val group = groupDays.indices.firstOrNullBinary { if (ascending) groupDays[it] >= epochDay else groupDays[it] <= epochDay }
        if (group != null && granularity == TimelineGrouping.Day) return groupStarts[group] + group
        val position =
            items.indices.firstOrNullBinary { if (ascending) day(items[it].time) >= epochDay else day(items[it].time) <= epochDay }
        return if (position == null) maxOf(0, rowCount - 1) else rowOf(position)
    }

    fun onDay(epochDay: Long): List<RemoteMediaRef> = items.filter { day(it.time) == epochDay }.map { it.ref }

    /** The photos on both sides of [ref], as far as [reach]. */
    fun around(ref: RemoteMediaRef, reach: Int): List<RemoteMediaRef> {
        val found = positionOf(ref)
        if (found < 0) return listOf(ref)
        return (maxOf(0, found - reach)..minOf(items.lastIndex, found + reach)).map { items[it].ref }
    }

    private fun day(time: Long) = day(time, zone)

    companion object {
        /** Not for the main thread: a server can hold a hundred thousand photos. */
        fun of(
            media: List<RemoteMediaRef>,
            view: RemoteLibraryView,
            zone: ZoneId = ZoneId.systemDefault(),
            coverKey: (RemoteMediaRef) -> MediaKey? = { null },
        ): RemoteTimeline {
            val order = order(view.sort)
            val items =
                media.filter(view::shows).map { Item(it, timeOf(it, view.sort, zone)) }.toTypedArray().apply { sortWith(order) }
            val dated = view.sort.dated
            val ascending = view.sort == PhotosSort.Oldest || view.sort == PhotosSort.LeastRecentlyModified
            val granularity =
                when (view.grouping) {
                    PhotosGrouping.Month -> TimelineGrouping.Month
                    PhotosGrouping.Year -> TimelineGrouping.Year
                    else -> TimelineGrouping.Day
                }
            val starts = ArrayList<Int>()
            val groups = ArrayList<Long>()
            val buckets = ArrayList<TimelineDayBucket>()
            var dayStart = 0
            var day = Long.MIN_VALUE
            fun closeDay(end: Int) {
                if (end == dayStart) return
                val cover = items[if (ascending) dayStart else end - 1].ref
                buckets += TimelineDayBucket(day, end - dayStart, coverKey(cover)?.let { TimelineDayCover(it, RemoteMedia.QuickGeneration) })
            }
            if (dated) {
                items.forEachIndexed { index, item ->
                    val next = day(item.time, zone)
                    if (next == day) return@forEachIndexed
                    closeDay(index)
                    dayStart = index
                    day = next
                    if (view.grouping != PhotosGrouping.None) {
                        val group = granularity.first(next)
                        if (groups.lastOrNull() != group) {
                            starts += index
                            groups += group
                        }
                    }
                }
                closeDay(items.size)
            }
            return RemoteTimeline(
                items, order, starts.toIntArray(), groups.toLongArray(), granularity,
                if (dated) TimelineIndex(buckets, ascending) else null, view, zone,
            )
        }

        private fun timeOf(ref: RemoteMediaRef, sort: PhotosSort, zone: ZoneId) =
            if (sort == PhotosSort.RecentlyModified || sort == PhotosSort.LeastRecentlyModified) ref.modifiedMillis else RemoteDates.of(ref, zone)

        private fun day(time: Long, zone: ZoneId) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate().toEpochDay()

        private fun TimelineGrouping.first(epochDay: Long): Long =
            when (this) {
                TimelineGrouping.Day -> epochDay
                TimelineGrouping.Month -> LocalDate.ofEpochDay(epochDay).withDayOfMonth(1).toEpochDay()
                TimelineGrouping.Year -> LocalDate.ofEpochDay(epochDay).withDayOfYear(1).toEpochDay()
            }

        /** Complete: two different files are never equal, so a photo always has one place. */
        private fun order(sort: PhotosSort): Comparator<Item> {
            val first: Comparator<Item> =
                when (sort) {
                    PhotosSort.Newest, PhotosSort.RecentlyModified -> compareByDescending { it.time }
                    PhotosSort.Oldest, PhotosSort.LeastRecentlyModified -> compareBy { it.time }
                    PhotosSort.Name -> Comparator { a, b -> NaturalNames.compare(a.ref.name, b.ref.name) }
                    PhotosSort.NameDescending -> Comparator { a, b -> NaturalNames.compare(b.ref.name, a.ref.name) }
                    PhotosSort.NameExact -> Comparator { a, b -> ExactNames.compare(a.ref.name, b.ref.name) }
                    PhotosSort.NameExactDescending -> Comparator { a, b -> ExactNames.compare(b.ref.name, a.ref.name) }
                    PhotosSort.Folder -> Comparator { a, b -> byFolder(a.ref, b.ref) }
                    PhotosSort.FolderDescending -> Comparator { a, b -> byFolder(b.ref, a.ref) }
                    PhotosSort.Largest -> compareByDescending { it.ref.size }
                    PhotosSort.Smallest -> compareBy { it.ref.size }
                    PhotosSort.Random -> compareBy { RemoteShuffle.rank(it.ref) }
                }
            return first.then { a, b -> NaturalNames.compare(a.ref.name, b.ref.name) }.then { a, b -> compare(a.ref.path.segments, b.ref.path.segments) }
                .then { a, b -> a.ref.connectionId.compareTo(b.ref.connectionId) }
        }

        /** Folder by folder, a folder's own files before those of the folders inside it. */
        private fun byFolder(a: RemoteMediaRef, b: RemoteMediaRef): Int {
            val x = a.path.segments
            val y = b.path.segments
            for (index in 0 until minOf(x.size, y.size) - 1) {
                val order = NaturalNames.compare(x[index], y[index])
                if (order != 0) return order
            }
            return if (x.size != y.size) x.size.compareTo(y.size) else NaturalNames.compare(a.name, b.name)
        }

        private fun compare(a: List<String>, b: List<String>): Int {
            for (index in 0 until minOf(a.size, b.size)) {
                val order = a[index].compareTo(b[index])
                if (order != 0) return order
            }
            return a.size.compareTo(b.size)
        }
    }
}

/** The first one that [test] accepts, when it accepts everything after it too. */
private inline fun IntRange.firstOrNullBinary(test: (Int) -> Boolean): Int? {
    var low = first
    var high = last
    var found: Int? = null
    while (low <= high) {
        val middle = (low + high) ushr 1
        if (test(middle)) {
            found = middle
            high = middle - 1
        } else low = middle + 1
    }
    return found
}

/** The pages of one [RemoteTimeline]. A newer one takes over at the photo that was on screen. */
internal class RemoteTimelinePages(
    private val timeline: RemoteTimeline,
    private val tiles: RemoteTimelineTiles,
) : PagingSource<Int, TimelineEntry>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, TimelineEntry> {
        val rows = timeline.rowCount
        val key = (params.key ?: 0).coerceIn(0, rows)
        val from = if (params is LoadParams.Prepend) maxOf(0, key - params.loadSize) else key
        val to = if (params is LoadParams.Prepend) key else minOf(rows, key + params.loadSize)
        return LoadResult.Page(
            data = timeline.entries(from, to, tiles::timeline),
            prevKey = from.takeIf { it > 0 },
            nextKey = to.takeIf { it < rows },
        )
    }

    override fun getRefreshKey(state: PagingState<Int, TimelineEntry>): Int? {
        val anchor = state.anchorPosition ?: return null
        val row =
            when (val entry = state.closestItemToPosition(anchor)) {
                is TimelineEntry.Media -> timeline.rowNear(tiles.ref(entry.value.key) ?: return null)
                is TimelineEntry.DayHeader -> timeline.rowOfDay(entry.epochDay)
                null -> return null
            }
        return maxOf(0, row - state.config.initialLoadSize / 2)
    }
}

/** The rows of "All files" for one order and one set of filters, with the place where the user is. */
class RemoteTimelinePager internal constructor(
    connectionId: String,
    root: RemotePath,
    first: RemoteTimeline,
    private val tiles: RemoteTimelineTiles,
    parent: CoroutineScope,
    /** The one of the list before, for tiles of the same size. */
    density: TimelineDensityState,
    /** Where to begin; null for the top. */
    from: RemoteTimelinePlace? = null,
) {
    internal val root = connectionId to root
    val view = first.view

    private val firstRow = from?.let { first.rowNear(it.ref) } ?: 0
    private val firstLoaded = maxOf(0, firstRow - Config.initialLoadSize / 2)

    /** Keeps the size of the tiles, and with [gridState] the place, while the viewer covers the screen. */
    val densityState: TimelineDensityState =
        density.forNewList().also {
            if (from != null) it.beginAt(firstRow - firstLoaded, from.top, TimelineEntry.Media(tiles.timeline(from.ref, 0)).stableKey)
        }

    /** Not at its first row when it begins further down: the timeline takes that for a list the person comes back to. */
    val gridState = LazyGridState(if (from == null) 0 else maxOf(1, firstRow - firstLoaded))

    /** Whether these are the photos of that album and not of the one seen before. */
    fun shows(connectionId: String, root: RemotePath) = this.root == connectionId to root

    private class Start(val row: Int?)

    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    @Volatile private var timeline = first
    private val start = MutableStateFlow(Start(firstLoaded.takeIf { it > 0 }))
    private val pages = InvalidatingPagingSourceFactory { RemoteTimelinePages(timeline, tiles) }

    @OptIn(ExperimentalCoroutinesApi::class)
    val entries: Flow<PagingData<TimelineEntry>> =
        start
            .flatMapLatest { Pager(Config, initialKey = it.row, pagingSourceFactory = pages).flow }
            .cachedIn(scope)
            .combine(
                tiles.changes.transform {
                    emit(it)
                    delay(ChangesMillis)
                }
            ) { rows, _ ->
                rows.map { if (it is TimelineEntry.Media) it.updated(tiles) else it }
            }
            // Again, at the end: a screen that comes back needs its rows at once, or the list returns to the top.
            .cachedIn(scope)

    // A newer list is empty until somebody looks at it, and while the viewer covers the screen nobody would: a picture
    // that got better or an album read again meanwhile would send the person back to the top.
    private val ready =
        object : PagingDataPresenter<TimelineEntry>(parent.coroutineContext[ContinuationInterceptor] ?: Dispatchers.Main) {
            override suspend fun presentPagingDataEvent(event: PagingDataEvent<TimelineEntry>) = Unit
        }

    init {
        scope.launch { entries.collectLatest(ready::collectFrom) }
    }

    private fun TimelineEntry.Media.updated(tiles: RemoteTimelineTiles): TimelineEntry.Media {
        val next = tiles.updated(value)
        return if (next === value) this else TimelineEntry.Media(next)
    }

    internal fun update(next: RemoteTimeline) {
        timeline = next
        pages.invalidate()
    }

    /** Whether its rows were on screen at some moment. */
    internal val wasSeen: Boolean
        get() = gridState.layoutInfo.visibleItemsInfo.isNotEmpty()

    /** Where the person is; null at the top, or when no photo is in sight. */
    internal fun place(): RemoteTimelinePlace? {
        if (!gridState.canScrollBackward) return null
        val rows = ready.snapshot().items.filterIsInstance<TimelineEntry.Media>().associateBy { it.stableKey as Any }
        val shown = gridState.layoutInfo.visibleItemsInfo.filter { it.key in rows }
        val at = shown.firstOrNull { it.offset.y >= 0 } ?: shown.firstOrNull() ?: return null
        return tiles.ref(rows.getValue(at.key).value.key)?.let { RemoteTimelinePlace(view, it, at.offset.y) }
    }

    /** Starts over at a day, or at the top. */
    fun jump(epochDay: Long?) {
        start.value = Start(epochDay?.let(timeline::rowOfDay))
    }

    internal fun close() = scope.cancel()

    private companion object {
        val Config =
            PagingConfig(pageSize = 120, initialLoadSize = 180, prefetchDistance = 180, enablePlaceholders = false, maxSize = 720)
        const val ChangesMillis = 400L
    }
}

/** What the timeline needs to know about each file. */
interface RemoteTimelineTiles {
    fun timeline(ref: RemoteMediaRef, time: Long): TimelineMedia

    fun ref(key: MediaKey): RemoteMediaRef?

    /** Grows when [updated] has something new to say about some file. */
    val changes: StateFlow<Int>
        get() = MutableStateFlow(0)

    /** [media] with what was learned since from its picture. */
    fun updated(media: TimelineMedia): TimelineMedia = media
}
