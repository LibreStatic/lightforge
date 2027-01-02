package com.librestatic.lightforge.feature.photos

import androidx.paging.ItemSnapshotList
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.TimelineYearTick
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineScrubberStateTest {
    private val today = LocalDate.of(2026, 9, 28)
    private var nextMediaId = 0L

    private fun media() = TimelineEntry.Media(
        TimelineMedia(
            key = MediaKey("external_primary", ++nextMediaId),
            kind = MediaKind.Image,
            generationModified = 1,
            timelineSortMillis = nextMediaId,
            width = 10,
            height = 10,
            durationMillis = 0,
        ),
    )

    private val patterns = mapOf("EEEdMMM" to "EEE, d MMM", "EEEdMMMy" to "EEE, d MMM y", "MMMy" to "MMM y")
    private fun format(date: LocalDate) = formatScrubberDate(
        date.toEpochDay(), today, Locale.ENGLISH, "Today", "Yesterday",
    ) { patterns.getValue(it) }

    @Test fun `deadband follows a moving finger but ignores a resting tremor`() {
        val deadband = ScrubberDeadband(deadbandPx = 4f)
        deadband.reset(100f)
        assertTrue(deadband.accept(101f))
        assertTrue(deadband.accept(101.5f))
        // Rocking back and forth around the resting point barely moves the grid.
        assertFalse(deadband.accept(99f))
        assertFalse(deadband.accept(101.5f))
        assertTrue(deadband.accept(102f))
        assertFalse(deadband.accept(99f))
        assertEquals(102f, deadband.applied)
        // A deliberate turn back beyond the deadband is followed.
        assertTrue(deadband.accept(97f))
        assertEquals(97f, deadband.applied)
    }

    @Test fun `day target walks the header then each row with pixel offsets`() {
        // 7 items in 3 columns: a 40 px header and 3 rows of 100 px, 340 px in all.
        assertEquals(ScrubberDayTarget(-1, 0), scrubberDayTarget(0f, 7, 3, 40f, 100f))
        assertEquals(ScrubberDayTarget(-1, 34), scrubberDayTarget(0.1f, 7, 3, 40f, 100f))
        assertEquals(ScrubberDayTarget(0, 45), scrubberDayTarget(0.25f, 7, 3, 40f, 100f))
        assertEquals(ScrubberDayTarget(3, 30), scrubberDayTarget(0.5f, 7, 3, 40f, 100f))
        assertEquals(ScrubberDayTarget(6, 100), scrubberDayTarget(1f, 7, 3, 40f, 100f))
        // Without a header the first row starts at the top.
        assertEquals(ScrubberDayTarget(0, 0), scrubberDayTarget(0f, 7, 3, 0f, 100f))
    }

    @Test fun `today and yesterday use the relative labels`() {
        assertEquals("Today", format(today))
        assertEquals("Yesterday", format(today.minusDays(1)))
    }

    @Test fun `year only appears outside the current year`() {
        assertEquals("Fri, 20 Feb", format(LocalDate.of(2026, 2, 20)))
        assertEquals("Mon, 17 Mar 2025", format(LocalDate.of(2025, 3, 17)))
    }

    @Test fun `month bubble shows month and year`() {
        assertEquals(
            "Jul 2025",
            formatScrubberMonth(LocalDate.of(2025, 7, 3).toEpochDay(), Locale.ENGLISH) { patterns.getValue(it) },
        )
    }

    @Test fun `invalid platform pattern falls back to ISO date`() {
        val text = formatScrubberDate(
            LocalDate.of(2025, 3, 17).toEpochDay(), today, Locale.ENGLISH, "Today", "Yesterday",
        ) { "'" }
        assertEquals("2025-03-17", text)
    }

    @Test fun `ticks keep the minimum gap and stay inside the track`() {
        val ticks = listOf(0f, 0.01f, 0.02f, 0.5f, 0.99f, 1f).mapIndexed { i, f -> TimelineYearTick(2026 - i, f) }
        val placed = layoutYearTicks(ticks, heightPx = 1000f, minGapPx = 40f)
        assertEquals(ticks.size, placed.size)
        placed.zipWithNext().forEach { (a, b) -> assertTrue(b.y - a.y >= 40f - 1e-3f) }
        assertTrue(placed.first().y >= 0f)
        assertTrue(placed.last().y <= 1000f)
    }

    @Test fun `ticks that cannot fit are thinned instead of overlapping`() {
        val ticks = (0 until 60).map { TimelineYearTick(2026 - it, it / 60f) }
        val placed = layoutYearTicks(ticks, heightPx = 400f, minGapPx = 40f)
        assertTrue(placed.size <= 11)
        placed.zipWithNext().forEach { (a, b) -> assertTrue(b.y - a.y >= 40f - 1e-3f) }
        assertEquals(2026, placed.first().year)
    }

    @Test fun `handle offset and fraction round trip`() {
        assertEquals(250f, scrubberHandleOffset(0.5f, 500f), 0f)
        assertEquals(0.5f, scrubberFraction(250f, 500f), 0f)
        assertEquals(1f, scrubberFraction(900f, 500f), 0f)
        assertEquals(0f, scrubberFraction(10f, 0f), 0f)
    }

    @Test fun `packed scrub keeps its destination day while the pack header row is visible`() {
        val days = listOf(28, 27, 26).map { LocalDate.of(2026, 9, it).toEpochDay() } +
            LocalDate.of(2026, 8, 31).toEpochDay()
        val counts = days.associateWith { 1 }
        val entries = days.flatMap { day ->
            listOf<TimelineEntry>(TimelineEntry.DayHeader(day)) + List(counts.getValue(day)) { media() }
        }
        val snapshot = ItemSnapshotList(0, 0, entries)
        val plan = planTimelinePacks(snapshot, columns = 8, snapshot = snapshot) { counts[it] }!!
        val headerOf = { day: Long -> entries.indexOfFirst { it is TimelineEntry.DayHeader && it.epochDay == day } }
        val (dayA, dayB, dayC, dayD) = days
        val headerA = headerOf(dayA)
        val headerB = headerOf(dayB)
        val headerC = headerOf(dayC)
        val headerD = headerOf(dayD)
        // The first three short days share the pack's header row; the fourth stands alone.
        assertEquals(plan.displayOf(headerA) + 1, plan.displayOf(headerB))
        assertEquals(plan.displayOf(headerB) + 1, plan.displayOf(headerC))
        val timeline = TimelineIndex(days.map { TimelineDayBucket(it, counts.getValue(it)) })

        val destinationC = RestingPosition(dayC, timeline.fractionOf(dayC, 0.5f))
        // Releasing a scrub on the third day lands on the pack's header row, whose first visible
        // item is the first day's header; the destination must not fall back to the first day.
        assertEquals(destinationC, plan.packedRestingPosition(headerC, destinationC, plan.displayOf(headerA)))
        assertEquals(destinationC, plan.packedRestingPosition(headerC, destinationC, plan.displayOf(headerC)))
        val destinationB = RestingPosition(dayB, timeline.fractionOf(dayB, 0.25f))
        assertEquals(destinationB, plan.packedRestingPosition(headerB, destinationB, plan.displayOf(headerA)))

        // Once another row is visible, normal navigation decides; a standalone day keeps nothing.
        val tileRow = plan.displayOf(entries.indexOfFirst { it is TimelineEntry.Media })
        assertNull(plan.packedRestingPosition(headerC, destinationC, tileRow))
        assertNull(plan.packedRestingPosition(headerC, destinationC, plan.displayOf(headerD)))
        assertNull(plan.packedRestingPosition(headerD, destinationC, plan.displayOf(headerA)))
        assertNull(plan.packedRestingPosition(headerD, destinationC, plan.displayOf(headerD)))
    }
}
