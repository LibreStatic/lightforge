package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineMedia
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelinePackingTest {
    private var nextId = 0L

    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    private fun media() = TimelineEntry.Media(
        TimelineMedia(
            key = MediaKey("external_primary", ++nextId),
            kind = MediaKind.Image,
            generationModified = 1,
            timelineSortMillis = nextId,
            width = 10,
            height = 10,
            durationMillis = 0,
        ),
    )

    /** A snapshot of days (epoch day to item count), newest first, with the real counts. */
    private fun timeline(vararg days: Pair<Long, Int>): List<TimelineEntry?> =
        days.flatMap { (d, n) -> listOf<TimelineEntry>(TimelineEntry.DayHeader(d)) + List(n) { media() } }

    private fun counts(vararg days: Pair<Long, Int>): (Long) -> Int? = days.toMap()::get

    private fun plan(columns: Int, vararg days: Pair<Long, Int>, entries: List<TimelineEntry?> = timeline(*days)) =
        planTimelinePacks(entries, columns, dayCount = counts(*days))

    /** Spans of the plan in display order, filler as "F". */
    private fun TimelinePlan.layout(entries: List<TimelineEntry?>): List<String> = (0 until size).map { d ->
        val s = sourceAt(d)
        when {
            isHeaderFiller(d) -> "HF${spanAt(d)}"
            isFiller(d) -> "F${spanAt(d)}"
            entries[s] is TimelineEntry.DayHeader -> "H${spanAt(d)}"
            else -> "t"
        }
    }

    @Test
    fun emptyTileSlotsAnchorOnTheirOwnRow() {
        val days = arrayOf(day(2026, 9, 28) to 1, day(2026, 9, 27) to 1)
        val entries = timeline(*days)
        val plan = planTimelinePacks(entries, 6, dayCount = counts(*days))!!
        val gaps = (0 until plan.size).filter(plan::isTileGap)
        assertTrue(gaps.isNotEmpty())
        gaps.forEach { gap ->
            val before = (gap - 1 downTo 0).first { !plan.isFiller(it) }
            assertEquals(plan.sourceAt(before), plan.anchorSourceAt(gap))
        }
    }

    @Test
    fun denseColumnsWidenTheSlotSoHeadersStayReadable() {
        assertEquals(2, timelinePackMinSlot(cellDp = 140f))
        assertEquals(3, timelinePackMinSlot(cellDp = 70f))
        assertEquals(4, timelinePackMinSlot(cellDp = 56f))
        // Three 68 dp cells plus their two gaps reach the header width.
        assertEquals(3, timelinePackMinSlot(cellDp = 68f, gapDp = 4f))
    }

    @Test
    fun twoShortDaysShareARowWithFillerAfterEachDay() {
        val days = arrayOf(day(2026, 9, 28) to 2, day(2026, 9, 27) to 3)
        val entries = timeline(*days)
        val plan = plan(6, *days, entries = entries)!!
        assertEquals(listOf("H2", "H3", "HF1", "t", "t", "t", "t", "t", "F1"), plan.layout(entries))
    }

    @Test
    fun packStartsOnAFreshRowAfterAPartialDayInAnotherMonth() {
        val days = arrayOf(day(2026, 8, 2) to 1, day(2026, 7, 31) to 1, day(2026, 7, 17) to 2)
        val entries = timeline(*days)
        val plan = plan(6, *days, entries = entries)!!
        assertEquals(
            listOf("H6", "t", "HF5", "H2", "H2", "HF2", "t", "F1", "t", "t", "F2"),
            plan.layout(entries),
        )
        assertEquals(2, plan.firstSourceFrom(2))
        assertEquals(2, plan.fillerOwner(2))
        assertEquals(4, plan.fillerOwner(5))
        assertEquals(listOf(2, 7, 10), (0 until plan.size).filter(plan::isTileGap))
    }

    @Test
    fun anchorAndPinchTargetFollowTheSamePhotoAcrossColumnChangesAndPrepend() {
        val days = arrayOf(day(2026, 9, 28) to 2, day(2026, 9, 27) to 3)
        val items = timeline(*days).filterNotNull()
        val snapshot = androidx.paging.ItemSnapshotList(0, 0, items)
        val target = items[1]
        val key = snapshot.anchorKeyAt(null, 1)
        for (columns in listOf(6, 5, 4)) {
            val planner = TimelinePlanner(columns, dayCount = counts(*days))
            val plan = planner.planFor(snapshot)
            val display = plan?.displayOf(1) ?: 1
            assertEquals(key, snapshot.anchorKeyAt(plan, display))
            assertEquals(target, snapshot.entryAtDisplay(plan, display))
            val prefix = timeline(day(2026, 10, 1) to 1).filterNotNull()
            val updated = androidx.paging.ItemSnapshotList(0, 0, prefix + items)
            val next = planner.planFor(updated)
            val moved = prefix.size + 1
            assertEquals(key, updated.anchorKeyAt(next, next?.displayOf(moved) ?: moved))
        }
    }

    @Test
    fun exactFitLeavesNoFiller() {
        val days = arrayOf(day(2026, 9, 28) to 2, day(2026, 9, 27) to 4)
        val entries = timeline(*days)
        val plan = plan(6, *days, entries = entries)!!
        assertEquals(listOf("H2", "H4") + List(6) { "t" }, plan.layout(entries))
    }

    @Test
    fun singleItemDaysTakeTheMinimumSlotAndFillTheRestOfTheRow() {
        val days = arrayOf(day(2026, 9, 28) to 1, day(2026, 9, 27) to 1, day(2026, 9, 26) to 1)
        val entries = timeline(*days)
        val plan = plan(8, *days, entries = entries)!!
        // Three 2-wide slots; the 2 spare columns are a filler in the header row and in the tile row.
        assertEquals(listOf("H2", "H2", "H2", "HF2", "t", "F1", "t", "F1", "t", "F3"), plan.layout(entries))
        assertEquals(8, (0 until 4).sumOf { plan.spanAt(it) })
    }

    @Test
    fun aPackNeverCrossesAMonthBoundary() {
        val days = arrayOf(day(2026, 10, 1) to 1, day(2026, 9, 30) to 1)
        val entries = timeline(*days)
        assertNull(plan(8, *days, entries = entries))
    }

    @Test
    fun monthBoundaryStartsANewPack() {
        val days = arrayOf(
            day(2026, 10, 2) to 1, day(2026, 10, 1) to 2,
            day(2026, 9, 30) to 1, day(2026, 9, 29) to 1,
        )
        val entries = timeline(*days)
        val plan = plan(6, *days, entries = entries)!!
        val headers = (0 until plan.size).filter { !plan.isFiller(it) && entries[plan.sourceAt(it)] is TimelineEntry.DayHeader }
        // Two packs of two headers each, never one pack of four.
        assertEquals(4, headers.size)
        // Entries: 0 hdr(Oct 2), 1 tile, 2 hdr(Oct 1), 3-4 tiles, 5 hdr(Sep 30), 6 tile, 7 hdr(Sep 29), 8 tile.
        assertEquals(0, plan.displayOf(0))
        assertEquals(1, plan.displayOf(2))
        assertEquals(plan.displayOf(5) + 1, plan.displayOf(7))
        assertTrue(plan.displayOf(5) > plan.displayOf(4))
    }

    @Test
    fun overflowStartsTheNextRow() {
        val days = arrayOf(day(2026, 9, 28) to 3, day(2026, 9, 27) to 3, day(2026, 9, 26) to 1)
        val entries = timeline(*days)
        val plan = plan(6, *days, entries = entries)!!
        // First two days fill the row; the third stays on its own, unchanged.
        val third = entries.indexOfFirst { it is TimelineEntry.DayHeader && it.epochDay == day(2026, 9, 26) }
        assertEquals(plan.size - 2, plan.displayOf(third))
        assertEquals(6, plan.spanAt(plan.displayOf(third)))
    }

    @Test
    fun aDayWiderThanTheRowStaysAlone() {
        val days = arrayOf(day(2026, 9, 28) to 9, day(2026, 9, 27) to 1)
        assertNull(plan(6, *days))
    }

    @Test
    fun fewerThanFourColumnsNeverPack() {
        val days = arrayOf(day(2026, 9, 28) to 1, day(2026, 9, 27) to 1)
        assertNull(plan(3, *days))
    }

    @Test
    fun anUnloadedRowInThePackKeepsThePlainLayout() {
        val days = arrayOf(day(2026, 9, 28) to 2, day(2026, 9, 27) to 2)
        val entries = timeline(*days).toMutableList()
        entries[4] = null
        assertNull(plan(6, *days, entries = entries))
    }

    @Test
    fun aPackWhoseLastDayIsStillLoadingIsLeftAlone() {
        val days = arrayOf(day(2026, 9, 28) to 2, day(2026, 9, 27) to 2)
        val entries = timeline(*days).dropLast(1) + null
        assertNull(plan(6, *days, entries = entries))
    }

    @Test
    fun rowsThatDisagreeWithTheCountsAreLeftAlone() {
        val entries = timeline(day(2026, 9, 28) to 3, day(2026, 9, 27) to 1)
        // The index claims 2 items for the first day, the rows hold 3.
        assertNull(planTimelinePacks(entries, 6, dayCount = counts(day(2026, 9, 28) to 2, day(2026, 9, 27) to 1)))
    }

    @Test
    fun monthHeadersAreNotPacked() {
        val entries = listOf<TimelineEntry?>(
            TimelineEntry.DayHeader(day(2026, 9, 1), TimelineGrouping.Month), media(),
            TimelineEntry.DayHeader(day(2026, 8, 1), TimelineGrouping.Month), media(),
        )
        assertNull(planTimelinePacks(entries, 6) { 1 })
    }

    @Test
    fun theLayoutIsABijectionThatKeepsEachDaysOrder() {
        val days = arrayOf(
            day(2026, 9, 28) to 2, day(2026, 9, 27) to 1, day(2026, 9, 26) to 3,
            day(2026, 8, 31) to 1, day(2026, 8, 30) to 1, day(2026, 8, 29) to 7, day(2026, 8, 28) to 2,
        )
        val entries = timeline(*days)
        val plan = plan(8, *days, entries = entries)!!
        val shown = (0 until plan.size).filter { !plan.isFiller(it) }.map { plan.sourceAt(it) }
        assertEquals(entries.indices.toSet(), shown.toSet())
        assertEquals(entries.size, shown.size)
        // Tiles of one day keep their order, and displayOf is the inverse of sourceAt.
        for (s in entries.indices) assertEquals(s, plan.sourceAt(plan.displayOf(s)))
        for (s in 1 until entries.size) {
            if (entries[s] is TimelineEntry.Media && entries[s - 1] is TimelineEntry.Media) {
                assertTrue(plan.displayOf(s) > plan.displayOf(s - 1))
            }
        }
        // No span exceeds the row, and a pack's header row and tile rows end exactly on the edge.
        var used = 0
        for (d in 0 until plan.size) {
            assertTrue(plan.spanAt(d) in 1..8)
            if (plan.isFiller(d)) assertTrue(used + plan.spanAt(d) <= 8)
            used = if (used + plan.spanAt(d) > 8) plan.spanAt(d) else used + plan.spanAt(d)
            if (used == 8) used = 0
        }
    }

    @Test
    fun fillerKeysBelongToTheirDayHeader() {
        val days = arrayOf(day(2026, 9, 28) to 1, day(2026, 9, 27) to 1)
        val entries = timeline(*days)
        val plan = plan(8, *days, entries = entries)!!
        val fillers = (0 until plan.size).filter { plan.isFiller(it) }
        assertEquals(setOf(0, 2), fillers.map { plan.fillerOwner(it) }.toSet())
        // The last day owns a header-row and a tile-row filler; they are told apart by kind.
        val ofLast = fillers.filter { plan.fillerOwner(it) == 2 }
        assertEquals(2, ofLast.size)
        assertEquals(setOf(true, false), ofLast.map { plan.isHeaderFiller(it) }.toSet())
        assertNotNull(entries[plan.fillerOwner(fillers.first())] as? TimelineEntry.DayHeader)
    }

    @Test
    fun everyHeaderSpansExactlyItsSlotAndTheLeftoverIsFiller() {
        val days = arrayOf(day(2026, 9, 28) to 2, day(2026, 9, 27) to 1, day(2026, 9, 26) to 3)
        val entries = timeline(*days)
        val plan = plan(8, *days, entries = entries)!!
        val headers = (0 until plan.size).filter { !plan.isFiller(it) && entries[plan.sourceAt(it)] is TimelineEntry.DayHeader }
        assertEquals(listOf(2, 2, 3), headers.map { plan.spanAt(it) })
        val headerFiller = (0 until plan.size).single { plan.isHeaderFiller(it) }
        assertEquals(1, plan.spanAt(headerFiller))
        assertEquals(headers.last() + 1, headerFiller)
        assertEquals(8, (0..headerFiller).sumOf { plan.spanAt(it) })
        assertTrue(plan.inFirstRow(headerFiller))
        assertTrue(!plan.inFirstRow(headerFiller + 1))
        // The last day's tile row ends with a filler for the same leftover column.
        assertEquals(1, plan.spanAt(plan.size - 1).also { assertTrue(plan.isFiller(plan.size - 1)) })
    }
}
