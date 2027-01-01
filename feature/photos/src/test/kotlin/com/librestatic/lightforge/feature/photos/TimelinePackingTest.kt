package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineMedia
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelinePackingTest {
    private var nextId = 0L

    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    private fun media(epochDay: Long = 0, id: Long = ++nextId) = TimelineEntry.Media(
        TimelineMedia(
            key = MediaKey("external_primary", id),
            kind = MediaKind.Image,
            generationModified = 1,
            timelineSortMillis = LocalDate.ofEpochDay(epochDay).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
            width = 10,
            height = 10,
            durationMillis = 0,
        ),
    )

    /** A snapshot of days (epoch day to item count), newest first, with the real counts. */
    private fun timeline(vararg days: Pair<Long, Int>): List<TimelineEntry?> =
        days.flatMap { (d, n) -> listOf<TimelineEntry>(TimelineEntry.DayHeader(d)) + List(n) { media(d) } }

    private fun ranks(vararg days: Pair<Long, Int>) =
        TimelineGroupCounts(TimelineIndex(days.map { TimelineDayBucket(it.first, it.second) }))::rank

    private fun plan(columns: Int, vararg days: Pair<Long, Int>, entries: List<TimelineEntry?> = timeline(*days)) =
        planTimelinePacks(entries, columns, zone = ZoneOffset.UTC, dayRank = ranks(*days))

    /** What one screen remembers between plans, as the planner does. */
    private inner class Screen(val columns: Int, val index: Array<Pair<Long, Int>>, val featured: Map<Long, FeaturedSize> = emptyMap()) {
        val rowStarts = HashSet<String>()
        val seam = TimelineSeam()
        fun show(entries: List<TimelineEntry?>, onScreen: List<String> = emptyList()): TimelinePlan? = planTimelinePacks(
            entries, columns, entries, { featured[it.key.mediaStoreId] }, rowStarts, onScreen, seam,
            zone = ZoneOffset.UTC, dayRank = ranks(*index),
        )
    }

    /** Column of every photo by key; a plain layout starts each day at the first one. */
    private fun columnsOf(plan: TimelinePlan?, entries: List<TimelineEntry?>, columns: Int): Map<String, Int> {
        var plain = 0
        return entries.mapIndexedNotNull { source, entry ->
            if (entry is TimelineEntry.DayHeader) { plain = 0; return@mapIndexedNotNull null }
            val column = plan?.let { it.columnAt(it.displayOf(source)) } ?: (plain++ % columns)
            entry?.let { it.stableKey to column }
        }.toMap()
    }

    /** The plan as rows: "9" is the title of the 9th and "=" the room it keeps, "." blank above photos, "_" a hole. */
    private fun TimelinePlan.rows(entries: List<TimelineEntry?>): List<String> {
        val rows = ArrayList<StringBuilder>()
        for (d in 0 until size) {
            if (columnAt(d) == 0) rows += StringBuilder()
            val entry = entries.getOrNull(sourceAt(d))
            rows.last().append(
                when {
                    isHeaderFiller(d) -> ".".repeat(spanAt(d))
                    isFiller(d) -> "_".repeat(spanAt(d))
                    entry is TimelineEntry.DayHeader ->
                        LocalDate.ofEpochDay(entry.epochDay).dayOfMonth.toString() + "=".repeat(spanAt(d) - 1)
                    else -> "o".repeat(spanAt(d))
                },
            )
        }
        return rows.map { it.toString() }
    }

    /** Every line but the last of a run is full, titles start over their first photo and nothing is lost. */
    private fun assertSound(plan: TimelinePlan, entries: List<TimelineEntry?>) {
        var used = 0
        for (d in 0 until plan.size) {
            assertTrue(plan.spanAt(d) in 1..plan.columns)
            if (used + plan.spanAt(d) > plan.columns) used = 0
            assertEquals(used, plan.columnAt(d))
            used += plan.spanAt(d)
        }
        for (s in entries.indices) assertEquals(s, plan.sourceAt(plan.displayOf(s)))
        for (s in 0 until entries.lastIndex) {
            val header = entries[s] as? TimelineEntry.DayHeader ?: continue
            if (header.granularity != TimelineGrouping.Day) continue
            val next = (s + 1 until entries.size).firstOrNull { entries[it] is TimelineEntry.DayHeader } ?: entries.size
            val photo = (s + 1 until next).minOf(plan::displayOf)
            assertEquals("title over its first photo", plan.columnAt(photo), plan.columnAt(plan.displayOf(s)))
            // The title's line is the one right above the photo's.
            var line = photo
            while (plan.columnAt(line) > 0) line--
            assertTrue(plan.displayOf(s) in 0 until line)
            assertTrue((plan.displayOf(s) until line).drop(1).all { plan.columnAt(it) > 0 })
        }
        val fillers = (0 until plan.size).filter(plan::isFiller).map { plan.isHeaderFiller(it) to plan.fillerOwner(it) }
        assertEquals("filler keys are unique", fillers.size, fillers.toSet().size)
    }

    @Test
    fun aDayStartsRightAfterTheOneBefore() {
        val days = arrayOf(day(2026, 9, 28) to 2, day(2026, 9, 27) to 3)
        val entries = timeline(*days)
        val plan = plan(6, *days, entries = entries)!!
        assertEquals(listOf("28=27===", "ooooo"), plan.rows(entries))
        assertEquals(listOf(2, 4), listOf(0, 3).map { plan.spanAt(plan.displayOf(it)) })
        assertSound(plan, entries)
    }

    @Test
    fun theApprovedMockup() {
        // 10 Jun 1, 9 Jun 3, 8 Jun 2, 7 Jun 9, 6 Jun 1, 5 Jun 1, 4 Jun 2, 3 Jun 5, on a phone with four columns.
        val days = listOf(10 to 1, 9 to 3, 8 to 2, 7 to 9, 6 to 1, 5 to 1, 4 to 2, 3 to 5)
            .map { (d, n) -> day(2026, 6, d) to n }.toTypedArray()
        val entries = timeline(*days)
        val plan = plan(4, *days, entries = entries)!!
        assertEquals(
            listOf("109==", "oooo", "8=7=", "oooo", "oooo", "...6", "oooo", "54=3", "oooo", "oooo"),
            plan.rows(entries),
        )
        assertSound(plan, entries)
    }

    @Test
    fun aRowWhereNoDayStartsHasNoTitleLine() {
        val days = arrayOf(day(2026, 9, 28) to 13)
        val entries = timeline(*days)
        // One day alone is what the plain layout shows already.
        assertNull(plan(4, *days, entries = entries))
        val two = arrayOf(day(2026, 9, 28) to 13, day(2026, 9, 27) to 4)
        val both = timeline(*two)
        val plan = plan(4, *two, entries = both)!!
        assertEquals(listOf("28===", "oooo", "oooo", "oooo", ".27==", "oooo", "o"), plan.rows(both))
    }

    @Test
    fun aRowCanHoldSeveralDayStarts() {
        val days = arrayOf(day(2026, 9, 28) to 1, day(2026, 9, 27) to 1, day(2026, 9, 26) to 1)
        val entries = timeline(*days)
        val plan = plan(8, *days, entries = entries)!!
        assertEquals(listOf("282726=====", "ooo"), plan.rows(entries))
        assertSound(plan, entries)
    }

    @Test
    fun flowsWithTwoAndThreeColumnsToo() {
        val days = arrayOf(day(2026, 9, 28) to 1, day(2026, 9, 27) to 2, day(2026, 9, 26) to 3)
        val entries = timeline(*days)
        assertEquals(listOf("2827", "oo", ".26", "oo", "oo"), plan(2, *days, entries = entries)!!.rows(entries))
        assertEquals(listOf("2827=", "ooo", "26==", "ooo"), plan(3, *days, entries = entries)!!.rows(entries))
        // One column: every photo has its row, so every day does.
        assertNull(plan(1, *days, entries = entries))
    }

    @Test
    fun aMonthStartsItsOwnRow() {
        val days = arrayOf(day(2026, 10, 1) to 1, day(2026, 9, 30) to 1)
        val entries = timeline(*days)
        // Nothing to flow: each of them has its row in the plain layout.
        assertNull(plan(8, *days, entries = entries))
        val more = arrayOf(
            day(2026, 10, 2) to 1, day(2026, 10, 1) to 2,
            day(2026, 9, 30) to 1, day(2026, 9, 29) to 1,
        )
        val both = timeline(*more)
        val plan = plan(6, *more, entries = both)!!
        assertEquals(listOf("21====", "ooo___", "3029====", "oo"), plan.rows(both))
        assertSound(plan, both)
    }

    @Test
    fun unloadedRowsFlowLikePhotosAndTheRestKeepsItsPlace() {
        val days = arrayOf(day(2026, 9, 28) to 2, day(2026, 9, 27) to 2)
        val entries = timeline(*days).toMutableList()
        val loaded = plan(6, *days, entries = entries)!!.rows(entries)
        entries[4] = null
        assertEquals(loaded, plan(6, *days, entries = entries)!!.rows(entries))
    }

    @Test
    fun loadedRowsWinOverCountsThatDisagree() {
        val entries = timeline(day(2026, 9, 28) to 3, day(2026, 9, 27) to 1)
        // The counts claim 2 items for the first day, the rows hold 3.
        val plan = planTimelinePacks(entries, 6, zone = ZoneOffset.UTC, dayRank = ranks(day(2026, 9, 28) to 2, day(2026, 9, 27) to 1))!!
        assertEquals(listOf("28==27==", "oooo"), plan.rows(entries))
    }

    @Test
    fun monthAndYearHeadersKeepTheirOwnLine() {
        for (grouping in listOf(TimelineGrouping.Month, TimelineGrouping.Year)) {
            val entries = listOf<TimelineEntry?>(
                TimelineEntry.DayHeader(day(2026, 9, 1), grouping), media(),
                TimelineEntry.DayHeader(day(2026, 8, 1), grouping), media(),
            )
            assertNull(planTimelinePacks(entries, 6) { DayRank(0, 1) })
        }
    }

    @Test
    fun theLayoutKeepsEveryEntryInOrder() {
        val days = arrayOf(
            day(2026, 9, 28) to 2, day(2026, 9, 27) to 1, day(2026, 9, 26) to 3,
            day(2026, 8, 31) to 1, day(2026, 8, 30) to 1, day(2026, 8, 29) to 7, day(2026, 8, 28) to 2,
        )
        val entries = timeline(*days)
        for (columns in 2..13) {
            val plan = plan(columns, *days, entries = entries)!!
            val shown = (0 until plan.size).filter { !plan.isFiller(it) }.map { plan.sourceAt(it) }
            assertEquals(entries.size, shown.size)
            assertEquals(entries.indices.toSet(), shown.toSet())
            val photos = shown.filter { entries[it] is TimelineEntry.Media }
            assertEquals("columns=$columns", photos.sorted(), photos)
            assertSound(plan, entries)
        }
    }

    @Test
    fun emptyAndSingleDayLibraries() {
        assertNull(plan(4, entries = emptyList()))
        val one = timeline(day(2026, 9, 28) to 1)
        assertNull(plan(4, day(2026, 9, 28) to 1, entries = one))
        // Photos alone, as in a stack: no titles and nothing to move.
        assertNull(plan(4, entries = List(9) { media(day(2026, 9, 28)) }))
    }

    @Test
    fun aDayWithoutPhotosGetsNoTitle() {
        val days = arrayOf(day(2026, 9, 28) to 1, day(2026, 9, 27) to 0, day(2026, 9, 26) to 1)
        val entries = timeline(*days)
        val plan = plan(4, *days, entries = entries)!!
        assertEquals(listOf("2826==", "oo"), plan.rows(entries))
        // Whoever looks for its header lands on what comes next.
        assertEquals(plan.displayOf(3), plan.displayOf(2))
    }

    /** September with days of every size: 61 photos over 12 days, below a busy October. */
    private val busy = arrayOf(
        day(2026, 10, 4) to 5, day(2026, 10, 2) to 9,
        day(2026, 9, 28) to 2, day(2026, 9, 27) to 1, day(2026, 9, 25) to 3, day(2026, 9, 24) to 1, day(2026, 9, 22) to 12,
        day(2026, 9, 21) to 2, day(2026, 9, 19) to 1, day(2026, 9, 18) to 17, day(2026, 9, 15) to 1, day(2026, 9, 14) to 14,
        day(2026, 9, 12) to 2, day(2026, 9, 10) to 5, day(2026, 8, 30) to 1, day(2026, 8, 3) to 6,
    )

    @Test
    fun theFirstLoadedDayStartsInItsColumnWhenTheRowsAboveAreNotLoaded() {
        val entries = timeline(*busy)
        for (columns in 2..13) {
            val whole = columnsOf(plan(columns, *busy, entries = entries), entries, columns)
            // A jump restarts the timeline at a day, or in the middle of one, with nothing remembered.
            for (top in 1 until entries.size) {
                val rest = entries.drop(top)
                if (rest.none { it is TimelineEntry.DayHeader }) continue
                val columnsAfter = columnsOf(plan(columns, *busy, entries = rest), rest, columns)
                for ((key, column) in columnsAfter) assertEquals("columns=$columns top=$top $key", whole[key], column)
            }
        }
    }

    @Test
    fun photosKeepTheirColumnWhenPagesAreDroppedAndLoadedAgain() {
        val entries = timeline(*busy)
        for (columns in 2..7) {
            val screen = Screen(columns, busy)
            val whole = columnsOf(screen.show(entries), entries, columns)
            for (top in listOf(20, 47, 33, 60, 18, 0)) {
                val rest = entries.drop(top)
                for ((key, column) in columnsOf(screen.show(rest), rest, columns)) {
                    assertEquals("columns=$columns top=$top $key", whole[key], column)
                }
            }
        }
    }

    @Test
    fun droppedRowsAreRememberedWhenThereAreNoCounts() {
        val entries = timeline(*busy)
        val screen = Screen(4, emptyArray())
        val whole = columnsOf(screen.show(entries), entries, 4)
        for (top in listOf(25, 40)) {
            val rest = entries.drop(top)
            for ((key, column) in columnsOf(screen.show(rest), rest, 4)) assertEquals("top=$top $key", whole[key], column)
        }
    }

    @Test
    fun aPageThatBringsMoreRowsThanCountedDoesNotMoveWhatIsOnScreen() {
        val september = busy.filter { LocalDate.ofEpochDay(it.first).monthValue == 9 }.toTypedArray()
        val entries = timeline(*september)
        val screen = Screen(4, september)
        val shown = entries.drop(40)
        val before = columnsOf(screen.show(shown), shown, 4)
        // The page above holds a copy being saved, which the counts do not know: the month has 62 items, not 61.
        val extra = entries.toMutableList().apply { add(5, media(day(2026, 9, 27), id = 9_999)) }
        val onScreen = shown.filterNotNull().drop(4).take(12).map { it.stableKey }
        val plan = screen.show(extra, onScreen)!!
        val after = columnsOf(plan, extra, 4)
        for (key in onScreen.filter { it in before }) assertEquals(key, before[key], after[key])
        assertSound(plan, extra)
        // The row above is short until it is off the screen; then everything closes up again.
        assertEquals(1, plan.rows(extra).count { '_' in it })
        assertTrue(plan.seam > 0)
        screen.seam.key = null
        val closed = screen.show(extra)!!
        assertEquals(0, closed.rows(extra).count { '_' in it })
        assertEquals(-1, closed.seam)
    }

    @Test
    fun theShortRowStaysWhereItIsWhileTheGridMovesOn() {
        val entries = timeline(day(2026, 9, 28) to 200)
        val screen = Screen(4, arrayOf(day(2026, 9, 28) to 200))
        screen.show(entries)
        val more = listOf(entries[0], media(day(2026, 9, 28), id = 9_999)) + entries.drop(1)
        fun keys(from: Int) = more.drop(from).take(12).map { it!!.stableKey }
        val first = screen.show(more, keys(41))!!
        assertTrue(first.seam > 0)
        val later = screen.show(more.toList(), keys(81))!!
        assertEquals(first.seam, later.seam)
    }

    @Test
    fun newPhotosAtTheTopFlowInWithoutAShortRow() {
        val entries = timeline(day(2026, 9, 28) to 30, day(2026, 9, 27) to 9)
        val screen = Screen(4, arrayOf(day(2026, 9, 28) to 30, day(2026, 9, 27) to 9))
        screen.show(entries)
        val more = listOf(entries[0], media(day(2026, 9, 28))) + entries.drop(1)
        val plan = screen.show(more, more.filterNotNull().drop(2).take(16).map { it.stableKey })!!
        assertTrue(plan.rows(more).none { '_' in it })
        assertSound(plan, more)
    }

    @Test
    fun aChangeInOneMonthDoesNotMoveTheOthers() {
        val entries = timeline(*busy)
        val whole = columnsOf(plan(4, *busy, entries = entries), entries, 4)
        val fewer = entries.filterIndexed { index, _ -> index != 1 }
        val after = columnsOf(plan(4, *busy, entries = fewer), fewer, 4)
        val september = entries.drop(16).filterIsInstance<TimelineEntry.Media>().map { it.stableKey }
        for (key in september) assertEquals(whole[key], after[key])
    }

    @Test
    fun featuredPhotosNeverSplitAroundATitleNorSwapDays() {
        val entries = timeline(*busy)
        val ids = entries.filterIsInstance<TimelineEntry.Media>().map { it.value.key.mediaStoreId }
        var larger = 0
        for (columns in 2..MaxFeaturedColumns) for (every in listOf(5, 7, 11)) for (offset in 0 until every) {
            val sizes = ids.filterIndexed { i, _ -> i % every == offset }
                .associateWith { if (it % 2 == 0L) FeaturedSize.Medium else FeaturedSize.Large }
            val plan = Screen(columns, busy, sizes).show(entries) ?: continue
            val label = "columns=$columns every=$every offset=$offset"
            var latest = -1
            for (d in 0 until plan.size) {
                val strip = plan.stripAt(d)
                if (strip != null && strip.row > 0) {
                    // The row above holds the previous part of the picture, in the same column.
                    val above = (d - 1 downTo 0).first { plan.stripAt(it)?.row == strip.row - 1 }
                    assertEquals(label, plan.sourceAt(d), plan.sourceAt(above))
                    assertEquals(label, plan.columnAt(d), plan.columnAt(above))
                    assertTrue(label, (above..d).none { plan.isHeaderFiller(it) || entries.getOrNull(plan.sourceAt(it)) is TimelineEntry.DayHeader })
                    continue
                }
                if (strip != null) larger++
                val source = plan.sourceAt(d)
                if (source < 0 || entries[source] !is TimelineEntry.Media) continue
                var header = source
                while (entries[header] !is TimelineEntry.DayHeader) header--
                assertTrue("$label: days in order", header >= latest)
                latest = header
            }
            assertEquals(label, entries.indices.toList(), entries.indices.map { plan.sourceAt(plan.displayOf(it)) })
            assertSound(plan, entries)
        }
        assertTrue("some photos are shown larger", larger > 100)
    }

    @Test
    fun theTitleGoesOverTheLargerPhotoWhenThatOneLeadsItsDay() {
        val days = arrayOf(day(2026, 9, 28) to 1, day(2026, 9, 27) to 3, day(2026, 9, 26) to 9)
        val entries = timeline(*days)
        // The second photo of the 26th goes ahead of the first one.
        val photo = (entries[8] as TimelineEntry.Media).value.key.mediaStoreId
        val plan = Screen(4, days, mapOf(photo to FeaturedSize.Medium)).show(entries)!!
        assertEquals(listOf("2827==", "oooo", "26===", "oooo", "oooo", "oooo"), plan.rows(entries))
        assertEquals(8, plan.sourceAt(plan.displayOf(6) + 1))
        assertSound(plan, entries)
    }

    @Test
    fun rowsBelowAFeaturedPhotoStayWhenItIsDropped() {
        val entries = timeline(day(2026, 9, 28) to 30, day(2026, 9, 27) to 3, day(2026, 9, 26) to 40, day(2026, 9, 25) to 2)
        val index = arrayOf(day(2026, 9, 28) to 30, day(2026, 9, 27) to 3, day(2026, 9, 26) to 40, day(2026, 9, 25) to 2)
        val photo = (entries[6] as TimelineEntry.Media).value.key.mediaStoreId
        val screen = Screen(4, index, mapOf(photo to FeaturedSize.Medium))
        val whole = columnsOf(screen.show(entries), entries, 4)
        val rest = entries.drop(25)
        for ((key, column) in columnsOf(screen.show(rest), rest, 4)) assertEquals(key, whole[key], column)
        // And the pages come back above without moving them.
        for ((key, column) in columnsOf(screen.show(entries), entries, 4)) assertEquals(key, whole[key], column)
    }

    @Test
    fun scrubbingGoesDownRowByRowAndThroughTheTitles() {
        val entries = timeline(*busy)
        val plan = plan(4, *busy, entries = entries)!!
        var last = -1L
        for (source in entries.indices) {
            if (entries[source] !is TimelineEntry.Media) continue
            for (fraction in listOf(0f, 0.5f, 0.99f)) {
                val target = plan.scrubTarget(source, fraction, headerPx = 48f, tilePx = 100f)
                assertEquals("lands on the start of a line", 0, plan.columnAt(target.display))
                val position = target.display * 1_000L + target.scrollPx
                assertTrue("source=$source fraction=$fraction", position >= last)
                last = position
            }
        }
        // The row "oooo" under "...6": the title is the first quarter-odd of it.
        val june = listOf(7 to 3, 6 to 1).map { (d, n) -> day(2026, 6, d) to n }.toTypedArray()
        val rows = timeline(*june)
        val short = plan(4, *june, entries = rows)!!
        assertEquals(0, short.scrubTarget(1, 0f, 48f, 100f).display)
        assertEquals(ScrubberRowTarget(2, 26), short.scrubTarget(3, 0f, 48f, 100f))
        assertEquals(0, short.titleOfRow(2))
    }

    @Test
    fun aRowStandsForTheFirstDayThatStartsInIt() {
        val days = arrayOf(day(2026, 9, 28) to 6, day(2026, 9, 27) to 1, day(2026, 9, 26) to 5)
        val entries = timeline(*days)
        val plan = plan(4, *days, entries = entries)!!
        assertEquals(listOf("28===", "oooo", "..2726", "oooo", "oooo"), plan.rows(entries))
        // Display: 0 title, 1-4 photos, 5 blank, 6-7 titles, 8-11 photos, 12-15 photos.
        assertEquals(0, plan.titleOfRow(1))
        assertEquals(listOf(7, 7, 7), listOf(5, 7, 8).map(plan::titleOfRow))
        assertEquals(-1, plan.titleOfRow(12))
        assertEquals(7, plan.firstSourceFrom(5))
        assertNotNull(entries[plan.firstSourceFrom(5)] as? TimelineEntry.DayHeader)
    }

    @Test
    fun fiftyThousandPhotosAreLaidOutQuickly() {
        val start = LocalDate.of(2026, 9, 28).toEpochDay()
        val sizes = intArrayOf(1, 3, 2, 9, 1, 1, 2, 5, 4, 60, 1, 22)
        val days = ArrayList<Pair<Long, Int>>()
        var total = 0
        while (total < 50_000) {
            val count = sizes[days.size % sizes.size]
            days += (start - days.size) to count
            total += count
        }
        val entries = timeline(*days.toTypedArray())
        val index = TimelineGroupCounts(TimelineIndex(days.map { TimelineDayBucket(it.first, it.second) }))
        val times = (1..8).map {
            val began = System.nanoTime()
            val plan = planTimelinePacks(entries, 4, zone = ZoneOffset.UTC, dayRank = index::rank)!!
            ((System.nanoTime() - began) / 1_000_000.0).also { assertTrue(plan.size > total) }
        }
        // The app keeps at most 720 entries loaded; planning those has to fit in a frame with room to spare.
        val window = entries.drop(entries.size / 2).take(720)
        val windowTimes = (1..50).map {
            val began = System.nanoTime()
            planTimelinePacks(window, 4, zone = ZoneOffset.UTC, dayRank = index::rank)
            (System.nanoTime() - began) / 1_000_000.0
        }
        println("PLAN_50000 best=%.1f ms first=%.1f ms; window of 720 best=%.2f ms".format(times.min(), times.first(), windowTimes.min()))
        assertTrue("50,000 photos took ${times.min()} ms", times.min() < 250)
        assertTrue("720 entries took ${windowTimes.min()} ms", windowTimes.min() < 8)
    }
}
