package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineYearTick
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The dates that the photos of a [FolderGrid] are divided by, in the order of the grid: a title before the first photo
 * of each group, and the years beside the handle. It is about positions only, so photos do not have to be read for it.
 */
class GridDays private constructor(
    /** How many photos there are. */
    val count: Int,
    /** The first photo of each group; none when nothing has a title. */
    internal val starts: IntArray,
    /** The first day of each group. */
    internal val days: LongArray,
    internal val granularity: TimelineGrouping,
    /** The first photo of each year. */
    internal val years: List<Pair<Int, Int>>,
) {
    /** Different for each title, also where a day comes back because the photos are not in order yet. */
    internal val titleKeys: Array<String> by lazy {
        val seen = HashSet<Long>()
        Array(days.size) { if (seen.add(days[it])) "title-" + days[it] else "title-" + days[it] + "-" + it }
    }

    /** The titles and the photos in one row; the photos are null, as the ones of Photos that are not read. */
    internal val entries: Array<TimelineEntry?> by lazy {
        arrayOfNulls<TimelineEntry>(count + starts.size).also { all ->
            for (group in starts.indices) all[starts[group] + group] = TimelineEntry.DayHeader(days[group], granularity)
        }
    }

    /** The group whose title is at [entry], or a negative number for a photo. */
    internal fun groupAt(entry: Int): Int {
        val group = titlesUpTo(entry) - 1
        return if (group >= 0 && starts[group] + group == entry) group else -1
    }

    /** The photo at [entry], or a negative number for a title. */
    internal fun mediaAt(entry: Int): Int = if (groupAt(entry) >= 0) -1 else entry - titlesUpTo(entry)

    internal fun entryOf(media: Int): Int = media + starts.binarySearch(media).let { if (it >= 0) it + 1 else -it - 1 }

    internal fun mediaOf(group: Int): IntRange = starts[group] until (starts.getOrNull(group + 1) ?: count)

    /** How many titles there are from the start to [entry]. */
    private fun titlesUpTo(entry: Int): Int {
        var low = 0
        var high = starts.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (starts[middle] + middle <= entry) low = middle + 1 else high = middle
        }
        return low
    }

    /**
     * For a grid that has [now] photos at this moment, while the dates are read again: the ones that just left or came
     * are taken from the last group, and in an instant the right ones are here.
     */
    fun sizedTo(now: Int): GridDays? =
        if (now == count) this
        else if (now <= 0) null
        else {
            val kept = starts.count { it < now }
            GridDays(now, starts.copyOf(kept), days.copyOf(kept), granularity, years.filter { it.first < now })
        }

    companion object {
        /** Null for no photos. Not for the main thread when there are many. */
        fun of(count: Int, grouping: PhotosGrouping, zone: ZoneId = ZoneId.systemDefault(), dateAt: (Int) -> Long): GridDays? {
            val builder = Builder(grouping)
            var day = Long.MIN_VALUE
            // Most photos are of the same day as the one before, and finding out the day is the slow part.
            var from = 0L
            var until = 0L
            for (index in 0 until count) {
                val time = dateAt(index)
                if (time < from || time >= until) {
                    val date = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
                    from = date.atStartOfDay(zone).toInstant().toEpochMilli()
                    until = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                    day = date.toEpochDay()
                }
                builder.add(day, index)
            }
            return builder.build(count)
        }

        /** From how many photos each day has, in the order of the grid. */
        fun of(buckets: List<TimelineDayBucket>, grouping: PhotosGrouping): GridDays? {
            val builder = Builder(grouping)
            var index = 0
            for (bucket in buckets) {
                if (bucket.count <= 0) continue
                builder.add(bucket.epochDay, index)
                index += bucket.count
            }
            return builder.build(index)
        }
    }

    private class Builder(private val grouping: PhotosGrouping) {
        private val granularity =
            when (grouping) {
                PhotosGrouping.Month -> TimelineGrouping.Month
                PhotosGrouping.Year -> TimelineGrouping.Year
                else -> TimelineGrouping.Day
            }
        private val starts = ArrayList<Int>()
        private val days = ArrayList<Long>()
        private val years = ArrayList<Pair<Int, Int>>()
        private var last = Long.MIN_VALUE

        fun add(day: Long, index: Int) {
            if (day == last) return
            last = day
            val date = LocalDate.ofEpochDay(day)
            if (years.lastOrNull()?.second != date.year) years += index to date.year
            if (grouping == PhotosGrouping.None) return
            val group =
                when (granularity) {
                    TimelineGrouping.Day -> day
                    TimelineGrouping.Month -> date.withDayOfMonth(1).toEpochDay()
                    TimelineGrouping.Year -> date.withDayOfYear(1).toEpochDay()
                }
            if (days.lastOrNull() == group) return
            starts += index
            days += group
        }

        fun build(count: Int): GridDays? =
            if (count == 0) null else GridDays(count, starts.toIntArray(), days.toLongArray(), granularity, years)
    }
}

/** Where the titles and the photos of [days] are in a grid of [columns]: days flow one after another, as in Photos. */
internal class PlacedDays(
    val days: GridDays,
    val columns: Int,
    /** False for tiles with their details, where each day starts on its own row. */
    val flows: Boolean = true,
) {
    private val plan: TimelinePlan? =
        if (flows) planTimelinePacks(days.entries.asList(), columns, days, startsAtTop = true) { null } else null

    val size: Int = plan?.size ?: days.entries.size

    /** The title or photo at [display], as a position in [GridDays.entries]; negative for room left empty. */
    fun entryAt(display: Int): Int = if (plan != null) plan.sourceAt(display) else display.takeIf { it in days.entries.indices } ?: -1

    fun mediaAt(display: Int): Int = entryAt(display).let { if (it < 0) -1 else days.mediaAt(it) }

    /** The first photo at [display] or after it. */
    fun mediaFrom(display: Int): Int {
        var at = display.coerceAtLeast(0)
        while (at < size) {
            val media = mediaAt(at++)
            if (media >= 0) return media
        }
        return days.count - 1
    }

    fun displayOf(entry: Int): Int = plan?.displayOf(entry) ?: entry

    fun spanAt(display: Int): Int =
        plan?.spanAt(display) ?: if (days.groupAt(display) >= 0) columns else 1

    fun keyOf(display: Int): String =
        if (plan?.isFiller(display) == true) "gap-${if (plan.isHeaderFiller(display)) "above" else "after"}-${plan.fillerOwner(display)}"
        else days.titleKeys[days.groupAt(entryAt(display))]

    /** The first item of each line, and how many of the lines before it are titles. */
    private val lineStarts: IntArray
    private val titlesBefore: IntArray

    init {
        val starts = IntArray(size)
        val titles = IntArray(size + 1)
        var lines = 0
        var used = columns
        for (display in 0 until size) {
            val span = spanAt(display)
            if (used + span > columns) {
                starts[lines] = display
                titles[lines + 1] = titles[lines] + if (isTitle(display)) 1 else 0
                lines++
                used = 0
            }
            used += span
        }
        lineStarts = starts.copyOf(lines)
        titlesBefore = titles.copyOf(lines + 1)
    }

    fun isTitle(display: Int): Boolean =
        plan?.isHeaderFiller(display) == true || entryAt(display).let { it >= 0 && days.groupAt(it) >= 0 }

    val lines: Int get() = lineStarts.size

    fun startOf(line: Int): Int = lineStarts[line]

    fun lineOf(display: Int): Int = lineStarts.binarySearch(display).let { if (it >= 0) it else -it - 2 }.coerceAtLeast(0)

    /** How far down the line number [line] is. */
    fun top(line: Int, titlePx: Float, rowPx: Float): Float = titlesBefore[line].let { it * titlePx + (line - it) * rowPx }

    /** The line that is at [px]. */
    fun lineAt(px: Float, titlePx: Float, rowPx: Float): Int {
        var low = 0
        var high = lines - 1
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (top(middle, titlePx, rowPx) <= px) low = middle else high = middle - 1
        }
        return low.coerceAtLeast(0)
    }
}

/** The years where the handle of a grid meets them; [fractionOf] says how far along it a photo is. */
internal fun GridDays.yearTicks(fractionOf: (media: Int) -> Float): List<TimelineYearTick> =
    years.map { (media, year) -> TimelineYearTick(year, fractionOf(media)) }
