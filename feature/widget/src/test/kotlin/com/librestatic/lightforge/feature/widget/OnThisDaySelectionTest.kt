package com.librestatic.lightforge.feature.widget

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnThisDaySelectionTest {
    private val zone = ZoneId.of("UTC")
    private fun start(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun nearestYearWithPhotoWins() {
        val today = LocalDate.of(2026, 11, 9)
        val covers = mapOf(start(LocalDate.of(2023, 11, 9)) to 7L, start(LocalDate.of(2020, 11, 9)) to 9L)
        val result = OnThisDaySelection.select(today, zone) { from, _ -> covers[from] }
        assertEquals(OnThisDayMemory(3, 7L), result)
    }

    @Test fun windowIsExactlyOneLocalDay() {
        val windows = mutableListOf<Pair<Long, Long>>()
        OnThisDaySelection.select(LocalDate.of(2026, 3, 1), zone) { from, to -> windows += from to to; null }
        assertEquals(OnThisDaySelection.MAX_YEARS, windows.size)
        assertEquals(start(LocalDate.of(2025, 3, 1)) to start(LocalDate.of(2025, 3, 2)), windows.first())
    }

    @Test fun nothingWithinTenYearsIsEmpty() {
        val old = start(LocalDate.of(2015, 11, 9)) // 11 years back: out of range
        assertNull(OnThisDaySelection.select(LocalDate.of(2026, 11, 9), zone) { from, _ -> if (from == old) 1L else null })
    }

    @Test fun leapDayFallsBackToFebruary28() {
        val seen = mutableListOf<Long>()
        OnThisDaySelection.select(LocalDate.of(2028, 2, 29), zone) { from, _ -> seen += from; null }
        assertEquals(start(LocalDate.of(2027, 2, 28)), seen.first())
    }
}
