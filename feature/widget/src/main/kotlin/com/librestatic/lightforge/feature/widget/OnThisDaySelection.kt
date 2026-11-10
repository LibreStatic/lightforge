package com.librestatic.lightforge.feature.widget

import java.time.LocalDate
import java.time.ZoneId

/** A memory worth showing: the cover photo of the same calendar day [yearsAgo] years back. */
internal data class OnThisDayMemory(val yearsAgo: Int, val coverMediaStoreId: Long)

/**
 * Pure selection mirroring GalleryHighlightsRepository's YearsAgo logic: the nearest of the last
 * [MAX_YEARS] years that has a showable photo on [today]'s date. [coverFor] receives the day's
 * [start, end) window in epoch millis and returns the cover's media id, or null when the day has
 * nothing that may be shown (trashed, inaccessible and archived items are already excluded there).
 */
internal object OnThisDaySelection {
    const val MAX_YEARS = 10

    fun select(today: LocalDate, zone: ZoneId, coverFor: (startMillis: Long, endMillis: Long) -> Long?): OnThisDayMemory? {
        for (years in 1..MAX_YEARS) {
            val date = today.minusYears(years.toLong())
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            coverFor(start, end)?.let { return OnThisDayMemory(years, it) }
        }
        return null
    }
}
