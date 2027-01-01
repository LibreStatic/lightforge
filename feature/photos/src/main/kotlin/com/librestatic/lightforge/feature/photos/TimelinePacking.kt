package com.librestatic.lightforge.feature.photos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.paging.ItemSnapshotList
import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineMedia
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val HeaderFillerBase = -(1 shl 30)

/** Where a day sits in its month: how many items the month shows before it, and how many it holds. */
data class DayRank(val before: Int, val count: Int)

/**
 * What the grid shows for a page snapshot when days flow one after another or some photos are larger: the source
 * entries plus filler cells. A row where days start is preceded by one line of titles, each above the first photo of
 * its day and as wide as the room it has before the next title: `_ hdrB hdrC` over `a b c c`. Rows where no day starts
 * have no such line. A featured photo is shown once per row it takes (see [stripAt]).
 *
 * Source indices are positions in the Paging snapshot, display indices are positions in the grid.
 * A negative entry of [source] is a filler that belongs to a source entry: `-1 - value` in a row of tiles,
 * `HeaderFillerBase - value` in a line of titles.
 */
class TimelinePlan internal constructor(
    /** The snapshot this plan was built for. */
    val snapshot: Any,
    val columns: Int,
    private val source: IntArray,
    private val spans: IntArray,
    private val displayOfSource: IntArray,
    /** Grid items that make up lines of titles. */
    private val titles: BooleanArray,
    private val strips: Map<Int, FeaturedStrip> = emptyMap(),
    /** Grid index of the row that keeps its place below a short one, or -1. See [TimelineSeam]. */
    internal val seam: Int = -1,
) {
    /** First column of every grid item. */
    private val column = IntArray(source.size).also { columnOf ->
        var used = 0
        for (display in source.indices) {
            if (used + spans[display] > columns) used = 0
            columnOf[display] = used
            used += spans[display]
        }
    }

    /** Set when the item at [display] is one row of a featured photo. */
    fun stripAt(display: Int): FeaturedStrip? = strips[display]

    /** Number of grid items. */
    val size: Int get() = source.size

    /** Source index shown at [display]; -1 for a filler or an index outside the grid. */
    fun sourceAt(display: Int): Int = source.getOrNull(display)?.coerceAtLeast(-1) ?: -1

    fun isFiller(display: Int): Boolean = source.getOrNull(display)?.let { it < 0 } ?: false

    /** Source index of the entry a filler belongs to; no two fillers of a kind share it. */
    fun fillerOwner(display: Int): Int =
        if (source[display] <= HeaderFillerBase) HeaderFillerBase - source[display] else -1 - source[display]

    /** True for the blank part of a line of titles, above photos that continue an earlier day. */
    fun isHeaderFiller(display: Int): Boolean = source.getOrNull(display)?.let { it <= HeaderFillerBase } ?: false

    fun spanAt(display: Int): Int = spans.getOrElse(display) { 1 }

    fun columnAt(display: Int): Int = column.getOrElse(display) { 0 }

    /** Grid index where the source entry [sourceIndex] is shown. */
    fun displayOf(sourceIndex: Int): Int = displayOfSource.getOrElse(sourceIndex) { sourceIndex }

    /** Source index of the first entry shown at or after [display], or -1. */
    fun firstSourceFrom(display: Int): Int {
        var shown = display.coerceAtLeast(0)
        while (shown < size && source[shown] < 0) shown++
        return sourceAt(shown)
    }

    /** Source index of the first title above the row at [display] (or in the line of titles itself), or -1 without one. */
    fun titleOfRow(display: Int): Int {
        if (display !in source.indices) return -1
        val line = titleLineOf(lineStart(display))
        return if (line < 0) -1 else firstSourceFrom(line)
    }

    /**
     * Where to scroll so the grid shows the tile at [sourceIndex] with [fraction] of it already gone by. A row is
     * walked in pixels, its titles included, so the grid glides with the finger instead of jumping row by row.
     */
    fun scrubTarget(sourceIndex: Int, fraction: Float, headerPx: Float, tilePx: Float): ScrubberRowTarget {
        val display = displayOf(sourceIndex)
        if (display !in source.indices) return ScrubberRowTarget(display.coerceAtLeast(0), 0)
        val row = lineStart(display)
        val line = titleLineOf(row)
        val header = if (line < 0 || line == row) 0f else headerPx.coerceAtLeast(0f)
        val along = (column[display] + fraction.coerceIn(0f, 1f) * spans[display]) / columns
        val px = along * (header + tilePx.coerceAtLeast(1f))
        return if (px < header) ScrubberRowTarget(line, px.toInt()) else ScrubberRowTarget(row, (px - header).toInt())
    }

    private fun lineStart(display: Int): Int {
        var start = display
        while (start > 0 && column[start] > 0) start--
        return start
    }

    /** The line of titles above the row starting at [row], [row] itself when it is one, or -1. */
    private fun titleLineOf(row: Int): Int = when {
        titles[row] -> row
        row > 0 && titles[row - 1] -> lineStart(row - 1)
        else -> -1
    }
}

/** A grid position: the item to scroll to and how many pixels past the top of its line. */
data class ScrubberRowTarget(val display: Int, val scrollPx: Int)

/**
 * The row that stays where it is although the photos above it no longer fill theirs. Rows on screen must not change
 * columns because of something above them (a page loaded there with more rows than the day counts promised, photos
 * that arrived, stacks that opened for a selection), so the row above is left short instead. It closes as soon as
 * everything from here on is below the screen (see [TimelinePlanner.closeSeam]).
 */
internal class TimelineSeam(var key: String? = null)

/**
 * Plans the display order for [entries] (a Paging snapshot, null for an unloaded placeholder), or null when the
 * plain layout (each header on its own line, tiles one after another) already shows it.
 *
 * Days flow: a day starts right after the previous one, in whatever column that is. Each month starts a new row,
 * which keeps the month evident and means that a photo added or removed never moves another month. Month and year
 * headers take a line of their own, as their groups are long and rarely leave a gap.
 *
 * Only a part of the timeline is loaded, so the column of the first loaded row comes from, in this order: the rows
 * shown before ([onScreen], then [rowStarts]), so loading and dropping pages never moves a photo to another column;
 * and [dayRank], the counts of the whole timeline, which know how many photos of the month are not loaded.
 */
internal fun planTimelinePacks(
    entries: List<TimelineEntry?>,
    columns: Int,
    snapshot: Any = entries,
    /** Photos to show larger, with their size; none by default. */
    featured: (TimelineMedia) -> FeaturedSize? = { null },
    /** Keys that started a row in the previous plan; replaced with this plan's. */
    rowStarts: MutableSet<String> = HashSet(),
    /** Keys of the grid items on screen, from the top. */
    onScreen: List<String> = emptyList(),
    seam: TimelineSeam = TimelineSeam(),
    /** Nothing is left to load above the first entry; only needed where [dayRank] does not know its day. */
    startsAtTop: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault(),
    dayRank: (Long) -> DayRank?,
): TimelinePlan? {
    val previousStarts = rowStarts.toHashSet()
    rowStarts.clear()
    val held = heldRow(entries, onScreen, previousStarts)
    val oldSeam = seam.key
    seam.key = null
    val out = PlanBuilder(entries.size, columns)
    var i = 0
    while (i < entries.size) {
        val header = entries[i] as? TimelineEntry.DayHeader
        if (header != null && header.granularity != TimelineGrouping.Day) {
            out.wideHeader(i++)
            continue
        }
        val section = sectionAt(entries, i, zone)
        val rank = if (i == 0) rankOfFirst(entries, zone, dayRank) else 0
        val fromItsStart = rank == 0 || (rank == null && startsAtTop)
        var rows = section.rows(columns, (rank ?: 0) % columns, -1, featured)
        val heldTile = if (held < 0) -1 else section.tileOf(held)
        // The rows shown before decide, unless they started where the month does.
        val hold = when {
            heldTile >= 0 -> heldTile
            fromItsStart || previousStarts.isEmpty() -> -1
            else -> (0 until section.size).firstOrNull { entries[section.tile(it)]?.stableKey in previousStarts } ?: -1
        }
        if (hold >= 0 && !rows.startAt(hold)) {
            val moved = if (fromItsStart) null else (0 until columns).firstNotNullOfOrNull { column ->
                section.rows(columns, column, -1, featured).takeIf { it.startAt(hold) }
            }
            if (moved != null) rows = moved else if (heldTile >= 0) {
                val phase = (rank ?: 0) % columns
                val old = (0 until heldTile).firstOrNull { oldSeam != null && entries[section.tile(it)]?.stableKey == oldSeam }
                val kept = old?.let { tile -> section.rows(columns, phase, tile, featured).takeIf { it.startAt(heldTile) } }
                rows = kept ?: section.rows(columns, phase, heldTile, featured)
                seam.key = entries[section.tile(rows.seam)]?.stableKey
            }
        }
        for (tile in rows.starts.toArray()) entries[section.tile(tile)]?.let { rowStarts += it.stableKey }
        out.add(section, rows)
        i = section.end
    }
    return out.build(snapshot)
}

/**
 * Source index of the first row start on screen, or -1 when there is nothing to hold on to. It must have about a
 * screenful above it: closer to the top the reader would never scroll far enough up for the short row to close.
 */
private fun heldRow(entries: List<TimelineEntry?>, onScreen: List<String>, previousStarts: Set<String>): Int {
    val key = onScreen.firstOrNull { it in previousStarts } ?: return -1
    val index = entries.indexOfFirst { it?.stableKey == key }
    return if (index < onScreen.size) -1 else index
}

/** Items of the month shown before the first entry, or null when the counts cannot tell. */
private fun rankOfFirst(entries: List<TimelineEntry?>, zone: ZoneId, dayRank: (Long) -> DayRank?): Int? {
    val headerAt = entries.indexOfFirst { it is TimelineEntry.DayHeader }
    val header = entries.getOrNull(headerAt) as? TimelineEntry.DayHeader ?: return null
    if (header.granularity == TimelineGrouping.Year) return null
    if (headerAt == 0) return if (header.granularity == TimelineGrouping.Day) dayRank(header.epochDay)?.before else 0
    val day = (entries[0] as? TimelineEntry.Media)?.value?.epochDay(zone) ?: return null
    val rank = dayRank(day) ?: return null
    var loaded = 0
    for (index in 0 until headerAt) {
        val media = (entries[index] as? TimelineEntry.Media)?.value ?: return null
        if (media.epochDay(zone) != day) break
        // Copies being saved and items of hidden folders are not in the counts.
        if (media.pendingSaveId == null && !media.isHiddenOverlay) loaded++
    }
    return rank.before + (rank.count - loaded).coerceAtLeast(0)
}

private fun TimelineMedia.epochDay(zone: ZoneId) = Instant.ofEpochMilli(timelineSortMillis).atZone(zone).toLocalDate().toEpochDay()

private fun monthOf(epochDay: Long) = LocalDate.ofEpochDay(epochDay).let { it.year * 12 + it.monthValue }

/** The tiles that flow together from [start]: those of one month, or everything up to the next month or year header. */
private fun sectionAt(entries: List<TimelineEntry?>, start: Int, zone: ZoneId): Section {
    val section = Section(entries)
    // Without a header above, only the photo's own date tells the month.
    var month = if (start > 0) null else (entries[0] as? TimelineEntry.Media)?.value?.let { monthOf(it.epochDay(zone)) }
    var header = -1
    var i = start
    while (i < entries.size) {
        val entry = entries[i]
        if (entry is TimelineEntry.DayHeader) {
            if (entry.granularity != TimelineGrouping.Day) break
            val next = monthOf(entry.epochDay)
            if (month != null && next != month) break
            month = next
            // A day whose items are all on their way elsewhere has no photo to stand above, so it gets no title.
            header = i
        } else {
            section.add(i, header)
            header = -1
        }
        i++
    }
    section.end = i
    return section
}

/** Media that flow without gaps, with the day header that starts at each one (or none). */
private class Section(private val entries: List<TimelineEntry?>) {
    private val tiles = IntList(64)
    private val headers = IntList(64)
    private val days = IntList(64)
    var end = 0
    val size: Int get() = tiles.size

    fun add(tile: Int, header: Int) {
        days.add(if (header >= 0) size else if (size == 0) -1 else days[size - 1])
        tiles.add(tile)
        headers.add(header)
    }

    fun tile(index: Int): Int = tiles[index]

    /** Header of the day that starts at the tile [index]. */
    fun header(index: Int): Int = headers[index]

    /** Tile where the day of the tile [index] starts, or -1 when that day has no title here. */
    fun day(index: Int): Int = days[index]

    /** Index of the tile at [source], or -1. */
    fun tileOf(source: Int): Int = tiles.indexOf(source)

    /**
     * Lays the tiles out row by row from column [phase], turning each photo with a [featured] size into a block with
     * the regular tiles around it. A block uses a run of consecutive items and fills its rows, so what follows does
     * not depend on it: laying out again from any row start gives the same rows. A block whose items are not all
     * there yet stays as regular rows. The tile at [seam] starts a row even if the one above is short.
     */
    fun rows(columns: Int, phase: Int, seam: Int, featured: (TimelineMedia) -> FeaturedSize?): Rows {
        val rows = Rows(size, seam)
        var row = 0
        if (phase > 0 && size > 0) {
            rows.cell(-1, phase)
            val next = minOf(if (seam > 0) seam else size, columns - phase)
            while (row < next) rows.cell(row++, 1)
            rows.endRow()
        }
        while (row < size) {
            val limit = if (seam > row) seam else size
            rows.starts.add(row)
            val block = blockAt(row, limit, columns, featured)
            if (block == null) {
                val next = minOf(limit, row + columns)
                while (row < next) rows.cell(row++, 1)
                rows.endRow()
            } else {
                block.place(row, columns, rows)
                row += block.shape.items(columns)
            }
        }
        return rows
    }

    /** The block for the first featured photo that fits one starting at [row], or null for a regular row. */
    private fun blockAt(row: Int, limit: Int, columns: Int, featured: (TimelineMedia) -> FeaturedSize?): Block? {
        if (columns < 2) return null
        // Further than this a photo belongs to a later row in every shape.
        val reach = minOf(limit, row + 1 + maxOf(columns, (columns - 2) * 3))
        for (photo in row until reach) {
            val media = (entries[tiles[photo]] as? TimelineEntry.Media)?.value?.takeIf { it.pendingSaveId == null } ?: continue
            val size = featured(media) ?: continue
            for (shape in featuredShapes(media, size, columns)) {
                val items = shape.items(columns)
                if (shape.width > columns || photo >= row + items || row + items > limit) continue
                val first = (photo - row) * 2 <= items - 1
                Block(photo, shape, first).takeIf { fits(it, row, columns) }?.let { return it }
                Block(photo, shape, !first).takeIf { fits(it, row, columns) }?.let { return it }
            }
            return null
        }
        return null
    }

    /**
     * A block may take in photos of several days, as long as reading it row by row still meets the days in order and
     * no title would have to go between two rows of the larger photo.
     */
    private fun fits(block: Block, row: Int, columns: Int): Boolean {
        val end = row + block.shape.items(columns)
        if ((row + 1 until end).all { headers[it] < 0 }) return true
        val laidOut = Rows(end - row, -1).also { block.place(row, columns, it) }
        var latest = if (headers[row] >= 0) row - 1 else days[row]
        var from = 0
        for (index in 0 until laidOut.ends.size) {
            val to = laidOut.ends[index]
            val inside = (from until to).any { laidOut.stripRow(it) > 0 }
            for (cell in from until to) {
                if (laidOut.stripRow(cell) > 0) continue
                val day = days[laidOut.tiles[cell]]
                if (day < latest || (day > latest && inside)) return false
                latest = day
            }
            from = to
        }
        return true
    }
}

/** A featured photo and the regular tiles that complete its rows; [first] puts it before them. */
private class Block(val photo: Int, val shape: FeaturedShape, val first: Boolean) {
    fun place(row: Int, columns: Int, rows: Rows) {
        val others = (row until row + shape.items(columns)).filter { it != photo }
        fun strip(index: Int) = rows.cell(photo, shape.width, FeaturedStrip(index, shape.width, shape.height))
        fun tiles(items: List<Int>) = items.forEach { rows.cell(it, 1) }
        if (shape.width == columns) {
            if (!first) { tiles(others); rows.endRow() }
            repeat(shape.height) { strip(it); rows.endRow() }
            if (first) { tiles(others); rows.endRow() }
        } else {
            others.chunked(columns - shape.width).forEachIndexed { index, beside ->
                if (first) strip(index)
                tiles(beside)
                if (!first) strip(index)
                rows.endRow()
            }
        }
    }
}

/** Rows of cells; a cell is a tile of the section (-1 for a hole) with its span. */
private class Rows(capacity: Int, val seam: Int) {
    val tiles = IntList(capacity)
    val spans = IntList(capacity)
    /** Cell count at the end of each row. */
    val ends = IntList(capacity / 2)
    /** Tiles that start a run of whole rows, in order. */
    val starts = IntList(capacity / 2)
    val strips = HashMap<Int, FeaturedStrip>()

    fun cell(tile: Int, span: Int, strip: FeaturedStrip? = null) {
        if (strip != null) strips[tiles.size] = strip
        tiles.add(tile)
        spans.add(span)
    }

    fun endRow() = ends.add(tiles.size)
    fun startAt(tile: Int): Boolean = starts.indexOf(tile) >= 0
    /** Row of the featured photo a cell shows; 0 for a regular tile. */
    fun stripRow(cell: Int): Int = if (strips.isEmpty()) 0 else strips[cell]?.row ?: 0
}

/** Turns laid out sections into grid items, adding the lines of titles and the fillers that keep rows apart. */
private class PlanBuilder(private val entries: Int, private val columns: Int) {
    private val source = IntList(entries + entries / 4)
    private val spans = IntList(entries + entries / 4)
    private val titles = IntList(64)
    private val strips = HashMap<Int, FeaturedStrip>()
    private var used = 0
    private var seam = -1
    /** Something the plain layout would not show the same way. */
    private var changed = false
    /** Headers of the days that start in the row being added, with their columns. */
    private val starting = ArrayList<Pair<Int, Int>>()

    private fun item(value: Int, span: Int) {
        source.add(value)
        spans.add(span)
        used = (used + span) % columns
    }

    fun wideHeader(index: Int) {
        titles.add(source.size)
        // It takes the whole line, so it never slips into the row above.
        used = 0
        item(index, columns)
    }

    /** Leaves the rest of the row empty, so what comes next does not slip into it. */
    private fun closeRow() {
        if (used == 0) return
        changed = true
        item(-1 - source[source.size - 1], columns - used)
    }

    fun add(section: Section, rows: Rows) {
        var from = 0
        var titled = -1
        for (row in 0 until rows.ends.size) {
            val to = rows.ends[row]
            starting.clear()
            var column = 0
            for (cell in from until to) {
                val tile = rows.tiles[cell]
                val day = if (tile < 0 || rows.stripRow(cell) > 0) -1 else section.day(tile)
                // Above whichever photo of the day comes first: a larger one can go ahead of the others.
                if (day > titled) {
                    starting += section.header(day) to column
                    titled = day
                }
                column += rows.spans[cell]
            }
            // A title as wide as the grid takes a new line by itself.
            if (starting.size == 1 && starting[0].second == 0) used = 0 else closeRow()
            if (rows.seam >= 0 && rows.tiles[from] == rows.seam) seam = source.size
            starting.forEachIndexed { index, (header, at) ->
                if (index == 0 && at > 0) {
                    titles.add(source.size)
                    item(HeaderFillerBase - header, at)
                }
                val span = (starting.getOrNull(index + 1)?.second ?: columns) - at
                if (span < columns) changed = true
                titles.add(source.size)
                item(header, span)
            }
            for (cell in from until to) {
                val tile = rows.tiles[cell]
                rows.strips[cell]?.let { strips[source.size] = it; changed = true }
                if (tile < 0) {
                    changed = true
                    item(-1 - section.tile(0), rows.spans[cell])
                } else {
                    item(section.tile(tile), rows.spans[cell])
                }
            }
            from = to
        }
    }

    fun build(snapshot: Any): TimelinePlan? {
        val items = source.toArray()
        val displayOf = IntArray(entries) { -1 }
        // A featured photo appears several times: its first row stands for it.
        for (display in items.indices.reversed()) items[display].let { if (it >= 0) displayOf[it] = display }
        // A header without a title stands where the next entry is.
        var next = items.lastIndex.coerceAtLeast(0)
        for (index in displayOf.indices.reversed()) {
            if (displayOf[index] < 0) { displayOf[index] = next; changed = true }
            next = displayOf[index]
        }
        if (!changed) return null
        val lines = BooleanArray(items.size)
        for (index in 0 until titles.size) lines[titles[index]] = true
        return TimelinePlan(snapshot, columns, items, spans.toArray(), displayOf, lines, strips, seam)
    }
}

/** Minimal growable int list; the plans can hold tens of thousands of entries. */
private class IntList(capacity: Int) {
    private var data = IntArray(capacity.coerceAtLeast(8))
    var size = 0
        private set

    fun add(value: Int) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    operator fun get(index: Int): Int = data[index]

    /** Position of [value] in an ascending list, or -1. */
    fun indexOf(value: Int): Int = data.binarySearch(value, 0, size).coerceAtLeast(-1)

    fun toArray(): IntArray = data.copyOf(size)
}

/**
 * Builds the plan for each snapshot once and hands the same instance to everyone who asks, so the
 * grid, the drag brush and the scrubber always agree on the layout of the snapshot they hold.
 * It outlives changes of the counts: what it remembers of the rows shown keeps them in place. Main thread only.
 */
class TimelinePlanner(val columns: Int) {
    private var featured: Map<MediaKey, FeaturedSize> = emptyMap()
    private var counts: TimelineGroupCounts? = null
    private var startsAtTop = false
    private var onScreen: () -> List<String> = { emptyList() }
    private val rowStarts = HashSet<String>()
    private val seam = TimelineSeam()
    private var lastSnapshot: Any? = null
    private var lastPlan: TimelinePlan? = null

    /** Raised when the same snapshot has to be laid out again, so the grid reads the new plan. */
    private var closedSeams by mutableIntStateOf(0)
    private var plannedAt = 0

    /** What the next plans follow; [onScreen] gives the keys of the grid items on screen, from the top. */
    internal fun update(
        featured: Map<MediaKey, FeaturedSize>,
        counts: TimelineGroupCounts?,
        startsAtTop: Boolean,
        onScreen: () -> List<String>,
    ) {
        this.onScreen = onScreen
        if (this.featured === featured && this.counts === counts && this.startsAtTop == startsAtTop) return
        this.featured = featured
        this.counts = counts
        this.startsAtTop = startsAtTop
        lastSnapshot = null
    }

    fun planFor(snapshot: ItemSnapshotList<TimelineEntry>): TimelinePlan? {
        if (snapshot === lastSnapshot && plannedAt == closedSeams) return lastPlan
        lastSnapshot = snapshot
        plannedAt = closedSeams
        lastPlan = planTimelinePacks(
            snapshot, columns, snapshot, { featured[it.key] }, rowStarts, onScreen(), seam, startsAtTop,
        ) { day -> counts?.rank(day) }
        return lastPlan
    }

    /** Closes the short row once it and everything below it are under the last item on screen, where nobody sees it. */
    internal fun closeSeam(lastVisible: Int) {
        val row = lastPlan?.seam ?: return
        if (row < 0 || row <= lastVisible) return
        seam.key = null
        closedSeams++
    }
}

/** Plan for [snapshot], or null when the planner is null or the plain layout is enough. */
internal fun TimelinePlanner?.planOf(snapshot: ItemSnapshotList<TimelineEntry>): TimelinePlan? = this?.planFor(snapshot)

/** The entry at grid index [display]; null for a filler or an unloaded row. */
internal fun ItemSnapshotList<TimelineEntry>.entryAtDisplay(plan: TimelinePlan?, display: Int): TimelineEntry? {
    val sourceIndex = plan?.sourceAt(display) ?: display
    return if (sourceIndex < 0) null else getOrNull(sourceIndex)
}

/** Key of the entry to come back to when the grid changes its columns: the one at [display], or the next one for a filler. */
internal fun ItemSnapshotList<TimelineEntry>.anchorKeyAt(plan: TimelinePlan?, display: Int): String? =
    getOrNull(plan?.firstSourceFrom(display) ?: display)?.stableKey
