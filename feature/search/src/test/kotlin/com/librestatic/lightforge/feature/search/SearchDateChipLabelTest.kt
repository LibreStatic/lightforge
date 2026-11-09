package com.librestatic.lightforge.feature.search

import com.librestatic.lightforge.core.search.DateChip
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchDateChipLabelTest {
    private fun chip(from: String, to: String) = DateChip(LocalDate.parse(from), LocalDate.parse(to), "x", "x")

    @Test
    fun collapsesWholeYearsAndMonths() {
        assertEquals("2019", dateChipLabel(chip("2019-01-01", "2019-12-31"), Locale.ENGLISH))
        assertEquals("March 2024", dateChipLabel(chip("2024-03-01", "2024-03-31"), Locale.ENGLISH))
        assertEquals("Marzo 2024", dateChipLabel(chip("2024-03-01", "2024-03-31"), Locale("es")))
        assertEquals("Jun 2023 – Aug 2023", dateChipLabel(chip("2023-06-01", "2023-08-31"), Locale.ENGLISH))
    }

    @Test
    fun singleDayAndFreeRange() {
        assertEquals("Jun 5, 2023", dateChipLabel(chip("2023-06-05", "2023-06-05"), Locale.US))
        assertEquals("Nov 2, 2026 – Nov 8, 2026", dateChipLabel(chip("2026-11-02", "2026-11-08"), Locale.US))
    }
}
