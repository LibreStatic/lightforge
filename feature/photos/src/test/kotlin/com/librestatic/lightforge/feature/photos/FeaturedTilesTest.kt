package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturedTilesTest {
    private fun media(id: Long, width: Int = 4000, height: Int = 4000) = TimelineEntry.Media(
        TimelineMedia(MediaKey("external_primary", id), MediaKind.Image, 1, id, width, height, 0),
    )

    /** A header and [count] square photos numbered from 1. */
    private fun day(count: Int, vararg shaped: Pair<Long, Pair<Int, Int>>): List<TimelineEntry> =
        listOf<TimelineEntry>(TimelineEntry.DayHeader(1)) + (1L..count).map { id ->
            shaped.toMap()[id]?.let { media(id, it.first, it.second) } ?: media(id)
        }

    private fun plan(
        entries: List<TimelineEntry>,
        columns: Int,
        sizes: Map<Long, FeaturedSize>,
        starts: MutableSet<String> = HashSet(),
    ) = planTimelinePacks(entries, columns, entries, { sizes[it.key.mediaStoreId] }, starts) { null }

    /** The grid as text, one string per row: photo ids, with a featured one repeated over the tiles it covers. */
    private fun TimelinePlan.rows(entries: List<TimelineEntry>): List<String> {
        val rows = ArrayList<MutableList<String>>()
        var used = columns
        for (display in 0 until size) {
            if (used + spanAt(display) > columns) { rows += ArrayList<String>(); used = 0 }
            used += spanAt(display)
            val name = when (val entry = entries.getOrNull(sourceAt(display))) {
                is TimelineEntry.Media -> entry.value.key.mediaStoreId.toString() + (stripAt(display)?.let { ":${it.row}" } ?: "")
                is TimelineEntry.DayHeader -> "H"
                null -> "_"
            }
            repeat(if (name == "H") 1 else spanAt(display)) { rows.last() += name }
        }
        return rows.map { it.joinToString(" ") }
    }

    @Test
    fun aMediumPhotoTakesTwoByTwoWithItsNeighboursBeside() {
        val entries = day(7)
        assertEquals(
            listOf("H", "1:0 1:0 2", "1:1 1:1 3", "4 5 6", "7"),
            plan(entries, 3, mapOf(1L to FeaturedSize.Medium))!!.rows(entries),
        )
        assertEquals(
            listOf("H", "1 3:0 3:0", "2 3:1 3:1", "4 5 6", "7"),
            plan(entries, 3, mapOf(3L to FeaturedSize.Medium))!!.rows(entries),
        )
    }

    @Test
    fun aLargePhotoTakesTheBlockThatSuitsItsShape() {
        val portrait = day(4, 1L to (3000 to 4000))
        assertEquals(
            listOf("H", "1:0 1:0 2", "1:1 1:1 3", "1:2 1:2 4"),
            plan(portrait, 3, mapOf(1L to FeaturedSize.Large))!!.rows(portrait),
        )
        val landscape = day(4, 4L to (4000 to 3000))
        assertEquals(
            listOf("H", "1 2 3", "4:0 4:0 4:0", "4:1 4:1 4:1"),
            plan(landscape, 3, mapOf(4L to FeaturedSize.Large))!!.rows(landscape),
        )
        val square = day(4)
        assertEquals(
            listOf("H", "1:0 1:0 1:0", "1:1 1:1 1:1", "1:2 1:2 1:2", "2 3 4"),
            plan(square, 3, mapOf(1L to FeaturedSize.Large))!!.rows(square),
        )
    }

    @Test
    fun aBlockThatWouldLeaveAHoleShrinksOrStaysRegular() {
        val three = day(3, 1L to (3000 to 4000))
        assertEquals(listOf("H", "1:0 1:0 2", "1:1 1:1 3"), plan(three, 3, mapOf(1L to FeaturedSize.Large))!!.rows(three))
        assertNull(plan(day(2), 3, mapOf(1L to FeaturedSize.Large)))
    }

    @Test
    fun everyPhotoIsShownOnceInEveryDensity() {
        val shapes = arrayOf(5L to (4000 to 3000), 17L to (3000 to 4000), 31L to (4000 to 4000), 44L to (4000 to 2250))
        val entries = day(53, *shapes)
        val sizes = shapes.associate { it.first to FeaturedSize.Large } + (24L to FeaturedSize.Medium)
        for (columns in 2..MaxFeaturedColumns) {
            val plan = plan(entries, columns, sizes)!!
            val shown = (0 until plan.size).filter { (plan.stripAt(it)?.row ?: 0) == 0 }.map(plan::sourceAt)
            assertEquals("columns=$columns", entries.indices.toList(), shown.sorted())
            assertEquals("columns=$columns", entries.indices.toList(), entries.indices.map { plan.sourceAt(plan.displayOf(it)) })
            // Only the last row of the day may be short.
            val rows = plan.rows(entries)
            rows.drop(1).dropLast(1).forEach { assertEquals("columns=$columns $it", columns, it.split(" ").size) }
            // Wide grids use more items per block, which can take in the next featured photo as a regular tile.
            val shownLarger = (0 until plan.size).count { plan.stripAt(it)?.row == 0 }
            assertTrue("columns=$columns", if (columns <= 4) shownLarger == 5 else shownLarger in 3..5)
        }
    }

    @Test
    fun rowsStayTheSameWhenTheTopOfTheDayIsDropped() {
        val entries = day(60, 20L to (3000 to 4000))
        val sizes = mapOf(4L to FeaturedSize.Medium, 20L to FeaturedSize.Large, 41L to FeaturedSize.Medium)
        val starts = HashSet<String>()
        val whole = plan(entries, 3, sizes, starts)!!.rows(entries)
        val rest = entries.drop(12)
        val after = plan(rest, 3, sizes, starts)!!.rows(rest)
        assertEquals(whole.takeLast(15), after.takeLast(15))
        // And again when more is dropped from what was already realigned.
        val less = rest.drop(7)
        assertEquals(whole.takeLast(12), plan(less, 3, sizes, starts)!!.rows(less).takeLast(12))
    }
}
