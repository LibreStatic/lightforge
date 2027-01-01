package com.librestatic.lightforge.feature.photos

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** How a day header names its day, before localisation. */
internal sealed interface DayLabel {
    data object Today : DayLabel
    data object Yesterday : DayLabel
    /** 2 to 6 days ago: the weekday alone is unambiguous. */
    data class Weekday(val date: LocalDate) : DayLabel
    /** Anything older (or in the future); the year is left out only within [today]'s year. */
    data class Date(val date: LocalDate, val includeYear: Boolean) : DayLabel
}

internal fun relativeDayLabel(date: LocalDate, today: LocalDate): DayLabel {
    val daysAgo = ChronoUnit.DAYS.between(date, today)
    return when (daysAgo) {
        0L -> DayLabel.Today
        1L -> DayLabel.Yesterday
        in 2L..6L -> DayLabel.Weekday(date)
        else -> DayLabel.Date(date, includeYear = date.year != today.year)
    }
}

/** Upper-cases a leading letter (es, fr, it and pt write weekdays and months in lowercase); digits stay as they are. */
internal fun capitalizeForDisplay(text: String, locale: Locale): String =
    text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
