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
    val byGroup = mergeBurstEvents(dropUndoneTrash(events)).groupBy { updatesGroupOf(it.occurredAtMillis, today, zone) }
    return UpdatesGroup.entries.mapNotNull { group -> byGroup[group]?.let { group to it } }
}

/** Events of one kind closer together than this read as one burst ("7 sent to Trash"). */
const val UpdatesBurstWindowMillis = 10 * 60 * 1000L

private fun GalleryActivityType.mergesInBursts() = when (this) {
    GalleryActivityType.Archived, GalleryActivityType.Unarchived, GalleryActivityType.Trashed,
    GalleryActivityType.Restored, GalleryActivityType.Deleted -> true
    else -> false
}

/** A restore this soon after a move to trash of the same count is that move's Undo. */
const val UpdatesUndoWindowMillis = 2 * 60 * 1000L

/**
 * Drops each move to trash that was undone right away together with its restore (newest first:
 * the restore comes just before its trash), so tapping Undo leaves nothing behind in Updates.
 */
fun dropUndoneTrash(events: List<GalleryActivityEvent>): List<GalleryActivityEvent> {
    val kept = ArrayList<GalleryActivityEvent>(events.size)
    var index = 0
    while (index < events.size) {
        val event = events[index]
        val older = events.getOrNull(index + 1)
        if (older != null && event.type == GalleryActivityType.Restored && older.type == GalleryActivityType.Trashed &&
            event.itemCount == older.itemCount && event.occurredAtMillis - older.occurredAtMillis in 0..UpdatesUndoWindowMillis
        ) {
            index += 2
        } else {
            kept += event
            index++
        }
    }
    return kept
}

/**
 * Folds consecutive events (newest first) of the same countable type and detail that happened within
 * [UpdatesBurstWindowMillis] of each other into one event: the newest id and time, the summed count.
 */
fun mergeBurstEvents(events: List<GalleryActivityEvent>): List<GalleryActivityEvent> {
    val merged = ArrayList<GalleryActivityEvent>(events.size)
    var oldestMerged = 0L
    for (event in events) {
        val last = merged.lastOrNull()
        if (last != null && event.type.mergesInBursts() && last.type == event.type && last.detail == event.detail &&
            oldestMerged - event.occurredAtMillis in 0..UpdatesBurstWindowMillis
        ) {
            merged[merged.lastIndex] = last.copy(itemCount = last.itemCount + event.itemCount)
            oldestMerged = event.occurredAtMillis
        } else {
            merged += event
            oldestMerged = event.occurredAtMillis
        }
    }
    return merged
}

fun updatesActionFor(type: GalleryActivityType): UpdatesAction = when (type) {
    GalleryActivityType.Archived, GalleryActivityType.Unarchived -> UpdatesAction.OpenArchive
    GalleryActivityType.Trashed, GalleryActivityType.Deleted -> UpdatesAction.OpenTrash
    GalleryActivityType.Restored, GalleryActivityType.Imported, GalleryActivityType.Exported -> UpdatesAction.OpenPhotos
    GalleryActivityType.AnalysisCompleted -> UpdatesAction.OpenCleanup
    GalleryActivityType.AnalysisFailed -> UpdatesAction.OpenSettings
}
