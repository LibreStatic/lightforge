package com.librestatic.lightforge

import com.librestatic.lightforge.core.selection.MediaQuery
import com.librestatic.lightforge.core.selection.SelectionSpec
import java.time.LocalDate
import java.time.ZoneId

/**
 * The timeline's local-day window as `[start, end)` epoch millis: local midnight to the next local
 * midnight, so DST days are 23 or 25 hours long. This matches the timeline SQL, which groups
 * `timelineSortMillis` with `strftime(..., 'unixepoch', 'localtime')`.
 */
internal fun localDayRangeMillis(epochDay: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> {
    val day = LocalDate.ofEpochDay(epochDay)
    return day.atStartOfDay(zone).toInstant().toEpochMilli() to
        day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

/** Match the same half-open interval as the selection query, even on adjacent loaded pages. */
internal fun SelectionSpec.includesTimelineMillis(millis: Long): Boolean {
    val query = (this as? SelectionSpec.QueryAll)?.querySnapshot ?: return true
    return query.fromTimelineMillisInclusive?.let { millis >= it } != false &&
        query.toTimelineMillisExclusive?.let { millis < it } != false
}

/** A change in which rows are visible invalidates a day selection. Sorting alone does not. */
internal fun SelectionSpec.hasStaleDayFilters(current: MediaQuery): Boolean {
    val query = (this as? SelectionSpec.QueryAll)?.querySnapshot ?: return false
    return query.scope == MediaQuery.Scope.Timeline && query.fromTimelineMillisInclusive != null &&
        (query.kindFilter != current.kindFilter || query.extraKinds != current.extraKinds ||
            query.folderMode != current.folderMode || query.folderRules != current.folderRules)
}
