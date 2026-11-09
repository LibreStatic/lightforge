package com.librestatic.lightforge.feature.photos

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineDayLabelTest {
    private val today = LocalDate.of(2026, 11, 9)

    private fun label(date: LocalDate, now: LocalDate = today) = relativeDayLabel(date, now)

    @Test fun todayAndYesterday() {
        assertEquals(DayLabel.Today, label(today))
        assertEquals(DayLabel.Yesterday, label(today.minusDays(1)))
    }

    @Test fun twoToSixDaysAgoAreWeekdays() {
        for (n in 2L..6L) assertEquals(DayLabel.Weekday(today.minusDays(n)), label(today.minusDays(n)))
    }

    @Test fun sevenDaysAgoIsADateWithoutYear() {
        assertEquals(DayLabel.Date(today.minusDays(7), includeYear = false), label(today.minusDays(7)))
    }

    @Test fun futureDaysAreDatesNotRelative() {
        assertEquals(DayLabel.Date(today.plusDays(1), includeYear = false), label(today.plusDays(1)))
        assertEquals(DayLabel.Date(LocalDate.of(2027, 1, 3), includeYear = true), label(LocalDate.of(2027, 1, 3)))
    }

    @Test fun otherYearsShowTheYear() {
        assertEquals(DayLabel.Date(LocalDate.of(2025, 11, 9), includeYear = true), label(LocalDate.of(2025, 11, 9)))
    }

    @Test fun yearBoundaryKeepsRelativeLabels() {
        val newYear = LocalDate.of(2026, 1, 2)
        assertEquals(DayLabel.Yesterday, label(LocalDate.of(2026, 1, 1), newYear))
        assertEquals(DayLabel.Yesterday, label(LocalDate.of(2025, 12, 31), LocalDate.of(2026, 1, 1)))
        assertEquals(DayLabel.Weekday(LocalDate.of(2025, 12, 29)), label(LocalDate.of(2025, 12, 29), LocalDate.of(2026, 1, 1)))
        // Just past the weekday window and in the previous year: the year is shown.
        assertEquals(DayLabel.Date(LocalDate.of(2025, 12, 25), includeYear = true), label(LocalDate.of(2025, 12, 25), LocalDate.of(2026, 1, 2)))
    }

    @Test fun decemberThirtyFirstIsDatedWithoutYearWithinItsOwnYear() {
        val dec31 = LocalDate.of(2026, 12, 31)
        assertEquals(DayLabel.Date(LocalDate.of(2026, 12, 1), includeYear = false), label(LocalDate.of(2026, 12, 1), dec31))
        assertEquals(DayLabel.Date(LocalDate.of(2027, 1, 1), includeYear = true), label(LocalDate.of(2027, 1, 1), dec31))
    }

    @Test fun leapDayCountsRealDays() {
        val leap = LocalDate.of(2028, 2, 29)
        assertEquals(DayLabel.Yesterday, label(leap, LocalDate.of(2028, 3, 1)))
        assertEquals(DayLabel.Weekday(leap), label(leap, LocalDate.of(2028, 3, 2)))
        assertEquals(DayLabel.Weekday(leap), label(leap, LocalDate.of(2028, 3, 6)))
        assertEquals(DayLabel.Date(leap, includeYear = false), label(leap, LocalDate.of(2028, 3, 7)))
        assertEquals(DayLabel.Date(leap, includeYear = true), label(leap, LocalDate.of(2029, 3, 1)))
    }

    @Test fun leadingLetterIsCapitalizedForDisplay() {
        assertEquals("Lunes", capitalizeForDisplay("lunes", java.util.Locale("es")))
        assertEquals("Mardi", capitalizeForDisplay("mardi", java.util.Locale.FRENCH))
        assertEquals("Sabato", capitalizeForDisplay("sabato", java.util.Locale.ITALIAN))
        assertEquals("Monday", capitalizeForDisplay("Monday", java.util.Locale.ENGLISH))
    }

    @Test fun digitLeadingDatesAreUntouched() {
        assertEquals("9 nov", capitalizeForDisplay("9 nov", java.util.Locale("es")))
        assertEquals("Nov 9", capitalizeForDisplay("Nov 9", java.util.Locale.ENGLISH))
    }
}
