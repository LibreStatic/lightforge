package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.data.GalleryActivityEvent
import com.librestatic.lightforge.core.data.GalleryActivityType
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesGroupingTest {
    private val zone = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 11, 9)

    private fun event(id: Long, daysAgo: Long, hour: Int = 12, minute: Int = 0) = GalleryActivityEvent(
        id, GalleryActivityType.Archived,
        today.minusDays(daysAgo).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli(), 1, null,
    )

    private fun groups(vararg events: GalleryActivityEvent) =
        groupActivityEvents(events.toList(), today, zone).map { it.first to it.second.map(GalleryActivityEvent::id) }

    @Test fun bucketsByLocalDay() {
        assertEquals(
            listOf(
                UpdatesGroup.Today to listOf(1L),
                UpdatesGroup.Yesterday to listOf(2L),
                UpdatesGroup.ThisWeek to listOf(3L, 4L),
                UpdatesGroup.Earlier to listOf(5L),
            ),
            groups(event(1, 0), event(2, 1), event(3, 2), event(4, 6), event(5, 7)),
        )
    }

    private fun trashed(id: Long, minute: Int, count: Long = 1, type: GalleryActivityType = GalleryActivityType.Trashed) =
        GalleryActivityEvent(id, type, today.atTime(12, minute).atZone(zone).toInstant().toEpochMilli(), count, null)

    @Test fun burstsOfTheSameKindMergeIntoOneEvent() {
        // Newest first, as the repository returns them.
        val merged = mergeBurstEvents((7 downTo 1).map { trashed(it.toLong(), it) })
        assertEquals(1, merged.size)
        assertEquals(7L, merged.single().itemCount)
        assertEquals(7L, merged.single().id)
    }

    @Test fun distantOrDifferentEventsStayApart() {
        val far = mergeBurstEvents(listOf(trashed(2, 50), trashed(1, 5)))
        assertEquals(listOf(2L, 1L), far.map { it.id })
        val mixed = mergeBurstEvents(listOf(trashed(3, 11), trashed(2, 10, type = GalleryActivityType.Restored), trashed(1, 9)))
        assertEquals(listOf(3L, 2L, 1L), mixed.map { it.id })
    }

    @Test fun anUndoneTrashLeavesNothingBehind() {
        // Trash, Undo, trash again, Undo: only the older, kept trash burst remains.
        val events = listOf(
            trashed(5, 14, type = GalleryActivityType.Restored), trashed(4, 13),
            trashed(3, 12, type = GalleryActivityType.Restored), trashed(2, 11),
            trashed(1, 2, count = 3),
        )
        assertEquals(listOf(1L), dropUndoneTrash(events).map { it.id })
    }

    @Test fun aLateOrPartialRestoreIsNotAnUndo() {
        val late = listOf(trashed(2, 30, type = GalleryActivityType.Restored), trashed(1, 5))
        assertEquals(listOf(2L, 1L), dropUndoneTrash(late).map { it.id })
        val partial = listOf(trashed(2, 6, type = GalleryActivityType.Restored), trashed(1, 5, count = 3))
        assertEquals(listOf(2L, 1L), dropUndoneTrash(partial).map { it.id })
    }

    @Test fun emptyGroupsAreHidden() {
        assertEquals(listOf(UpdatesGroup.Earlier to listOf(1L)), groups(event(1, 30)))
        assertTrue(groups().isEmpty())
    }

    @Test fun localMidnightSplitsDays() {
        assertEquals(UpdatesGroup.Today, groups(event(1, 0, 0, 0)).single().first)
        assertEquals(UpdatesGroup.Yesterday, groups(event(1, 1, 23, 59)).single().first)
    }

    @Test fun dstDayStillCountsAsOneDay() {
        // 2026-11-01 is the 25-hour fall-back day in New York.
        val now = LocalDate.of(2026, 11, 2)
        val lateOnTransition = ZonedDateTime.of(2026, 11, 1, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(UpdatesGroup.Yesterday, updatesGroupOf(lateOnTransition, now, zone))
        val earlyOnTransition = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(UpdatesGroup.Yesterday, updatesGroupOf(earlyOnTransition, now, zone))
    }

    @Test fun futureEventsReadAsToday() {
        assertEquals(UpdatesGroup.Today, groups(event(1, -2)).single().first)
    }

    @Test fun keepsIncomingOrderInsideAGroup() {
        assertEquals(listOf(9L, 3L, 5L), groups(event(9, 0, 15), event(3, 0, 10), event(5, 0, 8)).single().second)
    }

    @Test fun everyTypeHasAnAction() {
        GalleryActivityType.entries.forEach { updatesActionFor(it) }
        assertEquals(UpdatesAction.OpenTrash, updatesActionFor(GalleryActivityType.Deleted))
    }
}
