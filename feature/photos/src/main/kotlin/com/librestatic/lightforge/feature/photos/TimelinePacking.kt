package com.librestatic.lightforge.feature.photos

import kotlin.math.ceil
import androidx.paging.ItemSnapshotList
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import java.time.LocalDate
import java.time.YearMonth

/** Width from which consecutive short days may share a grid row. */
const val TimelinePackMinWidthDp = 840

/** Fewest columns for which packing makes sense; below it every day keeps its own rows. */
const val TimelinePackMinColumns = 4

private const val HeaderFillerBase = -(1 shl 30)

/** A day with one tile still gets this many columns so its header stays readable. */
const val TimelinePackMinSlot = 2

/** Room a packed header needs for its date, item count, selection toggle and day menu. */
private const val TimelinePackMinHeaderDp = 208

/**
 * Columns a day's slot must span for its header to stay readable with cells of [cellDp] set
 * [gapDp] apart; a slot of n cells also covers the n - 1 gaps between them.
 */
fun timelinePackMinSlot(cellDp: Float, gapDp: Float = 0f): Int =
    maxOf(TimelinePackMinSlot, ceil((TimelinePackMinHeaderDp + gapDp) / (cellDp + gapDp)).toInt())

/**
 * What the grid shows for a page snapshot when short days share rows: a permutation of the source
 * entries plus filler cells that keep each day's tiles aligned under its header. A pack of days
 * [hdrA hdrB] is shown as `hdrA hdrB tilesA fillerA tilesB fillerB`; everything else keeps its place.
 *
 * Source indices are positions in the Paging snapshot, display indices are positions in the grid.
 * A negative entry of [source] is a filler owned by a day header: `-1 - value` for a tile-row
 * filler, `HeaderFillerBase - value` for padding before or after a run of headers.
 */
class TimelinePlan internal constructor(
    /** The snapshot this plan was built for. */
    val snapshot: Any,
    val columns: Int,
    private val source: IntArray,
    private val spans: IntArray,
    private val displayOfSource: IntArray,
    private val packedHeaders: Set<Int> = emptySet(),
) {
    /** Number of grid items. */
    val size: Int get() = source.size

    /** Items that share the grid's first row. */
    private val firstRowCount: Int = run {
        var used = 0
        var count = 0
        while (count < spans.size && used + spans[count] <= columns) {
            used += spans[count]
            count++
        }
        count.coerceAtLeast(1)
    }

    /** Source index shown at [display]; -1 for a filler or an index outside the grid. */
    fun sourceAt(display: Int): Int = source.getOrNull(display)?.coerceAtLeast(-1) ?: -1

    fun isFiller(display: Int): Boolean = source.getOrNull(display)?.let { it < 0 } ?: false

    /** Source index of the day header a filler belongs to. */
    fun fillerOwner(display: Int): Int =
        if (source[display] <= HeaderFillerBase) HeaderFillerBase - source[display] else -1 - source[display]

    /** True for padding keyed to the first or last header of a pack, not its tiles. */
    fun isHeaderFiller(display: Int): Boolean = source.getOrNull(display)?.let { it <= HeaderFillerBase } ?: false

    /** Padding before the first packed header still belongs to the preceding photo row. */
    internal fun isTileGap(display: Int): Boolean =
        isFiller(display) && (!isHeaderFiller(display) || display < displayOf(fillerOwner(display)))

    fun spanAt(display: Int): Int = spans.getOrElse(display) { 1 }

    /** Grid index where the source entry [sourceIndex] is shown. */
    fun displayOf(sourceIndex: Int): Int = displayOfSource.getOrElse(sourceIndex) { sourceIndex }

    /** True when the day header at source index [headerSource] shares its row with another day. */
    fun isInPack(headerSource: Int): Boolean = headerSource in packedHeaders

    /** Source index of the first entry shown at or after [display], or -1. */
    fun firstSourceFrom(display: Int): Int {
        var shown = display.coerceAtLeast(0)
        while (shown < size && source[shown] < 0) shown++
        return sourceAt(shown)
    }

    /** Source that stands for [display]: an empty tile slot keeps to the entry on its own row. */
    internal fun anchorSourceAt(display: Int): Int {
        if (!isTileGap(display)) return firstSourceFrom(display)
        var shown = display - 1
        while (shown >= 0 && source[shown] < 0) shown--
        return if (shown >= 0) source[shown] else firstSourceFrom(display)
    }

    /** True for an item on the grid's first row: it takes no extra space above. */
    fun inFirstRow(display: Int): Boolean = display < firstRowCount
}

/**
 * Plans the display order for [entries] (a Paging snapshot, null for an unloaded placeholder), or
 * null when nothing changes. Day counts come from the timeline index, so Paging is never read ahead:
 * a pack is only formed when every item of all its days is loaded and the loaded rows agree with the
 * counts; otherwise those days keep the plain layout.
 *
 * Consecutive days share a row while their slots (at least [minSlot] columns each, or
 * the day's item count when larger) fit in [columns] and they fall in the same month.
 */
fun planTimelinePacks(
    entries: List<TimelineEntry?>,
    columns: Int,
    snapshot: Any = entries,
    minSlot: Int = TimelinePackMinSlot,
    dayCount: (Long) -> Int?,
): TimelinePlan? {
    if (columns < TimelinePackMinColumns) return null
    val n = entries.size
    val source = IntList(n + n / 4)
    val spans = IntList(n + n / 4)
    val packedHeaders = HashSet<Int>()
    var usedColumns = 0
    var i = 0
    while (i < n) {
        val pack = packAt(entries, i, columns, minSlot, dayCount)
        if (pack.size < 2) {
            val entry = entries[i]
            source.add(i)
            spans.add(if (entry is TimelineEntry.DayHeader) columns else 1)
            usedColumns = if (entry is TimelineEntry.DayHeader) 0 else (usedColumns + 1) % columns
            i++
            continue
        }
        // A narrow header could otherwise fit beside the previous day's last photo.
        // The first header owns this gap; the last owns the trailing header gap.
        if (usedColumns != 0) {
            source.add(HeaderFillerBase - pack.first().header)
            spans.add(columns - usedColumns)
            usedColumns = 0
        }
        pack.forEach { packedHeaders += it.header }
        val remainder = columns - pack.sumOf { it.slot }
        pack.forEach { day ->
            source.add(day.header)
            spans.add(day.slot)
        }
        // The spare columns of the header row stay empty, so no header drifts from its own tiles.
        if (remainder > 0) {
            source.add(HeaderFillerBase - pack.last().header)
            spans.add(remainder)
        }
        pack.forEachIndexed { k, day ->
            for (t in 1..day.count) {
                source.add(day.header + t)
                spans.add(1)
            }
            val filler = day.slot - day.count + if (k == pack.lastIndex) remainder else 0
            if (filler > 0) {
                source.add(-1 - day.header)
                spans.add(filler)
            }
        }
        val last = pack.last()
        i = last.header + last.count + 1
    }
    if (packedHeaders.isEmpty()) return null
    val sourceArray = source.toArray()
    val displayOf = IntArray(n)
    sourceArray.forEachIndexed { display, s -> if (s >= 0) displayOf[s] = display }
    return TimelinePlan(snapshot, columns, sourceArray, spans.toArray(), displayOf, packedHeaders)
}

private class PackDay(val header: Int, val count: Int, val slot: Int)

/** The days sharing a row from the header at [start], or fewer than two when it stands alone. */
private fun packAt(
    entries: List<TimelineEntry?>,
    start: Int,
    columns: Int,
    minSlot: Int,
    dayCount: (Long) -> Int?,
): List<PackDay> {
    val days = ArrayList<PackDay>(columns / minSlot)
    var used = 0
    var month: YearMonth? = null
    var cursor = start
    while (cursor < entries.size) {
        val header = entries[cursor] as? TimelineEntry.DayHeader ?: break
        if (header.granularity != TimelineGrouping.Day) break
        val count = dayCount(header.epochDay)?.takeIf { it > 0 } ?: break
        val dayMonth = YearMonth.from(LocalDate.ofEpochDay(header.epochDay))
        if (month != null && dayMonth != month) break
        val slot = maxOf(count, minSlot)
        if (used + slot > columns) break
        val next = cursor + 1 + count
        if (next > entries.size) break
        // Every item of the day is loaded, and the rows agree with the index about where it ends.
        if ((cursor + 1 until next).any { entries[it] !is TimelineEntry.Media }) break
        if (next < entries.size && entries[next] !is TimelineEntry.DayHeader) break
        month = dayMonth
        used += slot
        days += PackDay(cursor, count, slot)
        cursor = next
    }
    return days
}

/** Minimal growable int list; the plans can hold tens of thousands of entries. */
private class IntList(capacity: Int) {
    private var data = IntArray(capacity.coerceAtLeast(8))
    private var size = 0

    fun add(value: Int) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    fun toArray(): IntArray = data.copyOf(size)
}

/**
 * Builds the plan for each snapshot once and hands the same instance to everyone who asks, so the
 * grid, the drag brush and the scrubber always agree on the layout of the snapshot they hold.
 * Main thread only.
 */
class TimelinePlanner(
    val columns: Int,
    private val minSlot: Int = TimelinePackMinSlot,
    private val dayCount: (Long) -> Int?,
) {
    private var lastSnapshot: Any? = null
    private var lastPlan: TimelinePlan? = null

    fun planFor(snapshot: ItemSnapshotList<TimelineEntry>): TimelinePlan? {
        if (snapshot === lastSnapshot) return lastPlan
        lastSnapshot = snapshot
        lastPlan = planTimelinePacks(snapshot, columns, snapshot, minSlot, dayCount)
        return lastPlan
    }
}

/** Plan for [snapshot], or null when the planner is null or nothing is packed. */
internal fun TimelinePlanner?.planOf(snapshot: ItemSnapshotList<TimelineEntry>): TimelinePlan? = this?.planFor(snapshot)

/** The entry at grid index [display]; null for a filler or an unloaded row. */
internal fun ItemSnapshotList<TimelineEntry>.entryAtDisplay(plan: TimelinePlan?, display: Int): TimelineEntry? {
    val sourceIndex = plan?.sourceAt(display) ?: display
    return if (sourceIndex < 0) null else getOrNull(sourceIndex)
}

/** Key of the entry to come back to when the grid changes its columns: the one at [display], or the next one for a filler. */
internal fun ItemSnapshotList<TimelineEntry>.anchorKeyAt(plan: TimelinePlan?, display: Int): String? =
    getOrNull(plan?.anchorSourceAt(display) ?: display)?.stableKey
