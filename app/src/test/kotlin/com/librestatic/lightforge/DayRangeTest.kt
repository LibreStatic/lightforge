package com.librestatic.lightforge

import com.librestatic.lightforge.core.selection.MediaQuery
import com.librestatic.lightforge.core.selection.SelectionSpec
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class DayRangeTest {
    private val utc = ZoneId.of("UTC")
    private val newYork = ZoneId.of("America/New_York")
    private fun hours(range: Pair<Long, Long>) = Duration.ofMillis(range.second - range.first).toHours()

    @Test fun utcDayIsTwentyFourHoursFromMidnight() {
        val day = LocalDate.of(2026, 11, 9).toEpochDay()
        val range = localDayRangeMillis(day, utc)
        assertEquals(day * 86_400_000L, range.first)
        assertEquals(24, hours(range))
    }

    @Test fun adjacentDaysStayOutsideSelection() {
        val (start, end) = localDayRangeMillis(LocalDate.of(2026, 3, 8).toEpochDay(), newYork)
        val selection = SelectionSpec.queryAll(MediaQuery(fromTimelineMillisInclusive = start, toTimelineMillisExclusive = end))
        assertEquals(false, selection.includesTimelineMillis(start - 1))
        assertEquals(true, selection.includesTimelineMillis(start))
        assertEquals(true, selection.includesTimelineMillis(end - 1))
        assertEquals(false, selection.includesTimelineMillis(end))
        assertEquals(true, SelectionSpec.queryAll(MediaQuery()).includesTimelineMillis(end))
        assertEquals(true, SelectionSpec.explicit().includesTimelineMillis(start - 1))
    }

    @Test fun onlyMembershipChangesInvalidateDaySelection() {
        val day = MediaQuery(fromTimelineMillisInclusive = 1, toTimelineMillisExclusive = 2)
        val selection = SelectionSpec.queryAll(day)
        assertEquals(false, selection.hasStaleDayFilters(MediaQuery(sort = MediaQuery.Sort.OldestFirst)))
        assertEquals(true, selection.hasStaleDayFilters(MediaQuery(kindFilter = MediaQuery.KindFilter.Images)))
        assertEquals(true, selection.hasStaleDayFilters(MediaQuery(folderMode = MediaQuery.FolderMode.OnlyIncluded)))
        assertEquals(false, SelectionSpec.explicit().hasStaleDayFilters(day))
    }

    @Test fun daysAreContiguous() {
        val day = LocalDate.of(2026, 11, 9).toEpochDay()
        assertEquals(localDayRangeMillis(day, newYork).second, localDayRangeMillis(day + 1, newYork).first)
    }

    @Test fun springForwardDayIsTwentyThreeHours() {
        assertEquals(23, hours(localDayRangeMillis(LocalDate.of(2026, 3, 8).toEpochDay(), newYork)))
    }

    @Test fun fallBackDayIsTwentyFiveHours() {
        assertEquals(25, hours(localDayRangeMillis(LocalDate.of(2026, 11, 1).toEpochDay(), newYork)))
    }

    @Test fun localMidnightOffsetsFromUtc() {
        val day = LocalDate.of(2026, 1, 15).toEpochDay()
        // New York is UTC-5 in January: local midnight is 05:00 UTC.
        assertEquals(day * 86_400_000L + 5 * 3_600_000L, localDayRangeMillis(day, newYork).first)
    }
}
