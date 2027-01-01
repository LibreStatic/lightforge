package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.data.GalleryActivityEvent
import com.librestatic.lightforge.core.data.GalleryActivityType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Day buckets of the Updates screen, newest first. Same thresholds as the timeline's day labels. */
enum class UpdatesGroup { Today, Yesterday, ThisWeek, Earlier }

/** Where an event's single action leads; the host maps it to a route. */
enum class UpdatesAction { OpenArchive, OpenTrash, OpenPhotos, OpenCleanup, OpenSettings }

fun updatesGroupOf(occurredAtMillis: Long, today: LocalDate, zone: ZoneId): UpdatesGroup {
    val day = Instant.ofEpochMilli(occurredAtMillis).atZone(zone).toLocalDate()
    return when (ChronoUnit.DAYS.between(day, today)) {
        // A future timestamp (clock change) reads as today rather than as old.
        in Long.MIN_VALUE..0L -> UpdatesGroup.Today
        1L -> UpdatesGroup.Yesterday
        in 2L..6L -> UpdatesGroup.ThisWeek
        else -> UpdatesGroup.Earlier
    }
}

/** Non-empty groups in display order; events keep their incoming order inside each group. */
fun groupActivityEvents(
    events: List<GalleryActivityEvent>,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): List<Pair<UpdatesGroup, List<GalleryActivityEvent>>> {
    val byGroup = events.groupBy { updatesGroupOf(it.occurredAtMillis, today, zone) }
    return UpdatesGroup.entries.mapNotNull { group -> byGroup[group]?.let { group to it } }
}

fun updatesActionFor(type: GalleryActivityType): UpdatesAction = when (type) {
    GalleryActivityType.Archived -> UpdatesAction.OpenArchive
    GalleryActivityType.Trashed, GalleryActivityType.Deleted -> UpdatesAction.OpenTrash
    GalleryActivityType.Unarchived, GalleryActivityType.Restored, GalleryActivityType.Imported, GalleryActivityType.Exported -> UpdatesAction.OpenPhotos
    GalleryActivityType.AnalysisCompleted -> UpdatesAction.OpenCleanup
    GalleryActivityType.AnalysisFailed -> UpdatesAction.OpenSettings
}
