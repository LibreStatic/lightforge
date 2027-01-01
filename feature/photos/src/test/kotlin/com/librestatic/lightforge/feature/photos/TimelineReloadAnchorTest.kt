package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimelineReloadAnchorTest {
    private val shown = listOf(ShownRow("a", 300, -40), ShownRow("b", 301, -40), ShownRow("c", 304, 200))

    private fun place(reloaded: Boolean, selected: String?, vararg index: Pair<String, Int>) =
        placementAfterReload(shown, reloaded, { it == selected }, mapOf<Any, Int>(*index)::get)

    @Test
    fun firstSurvivingRowKeepsItsPlace() {
        assertEquals(RowPlacement(12, -40), place(false, null, "a" to 12, "b" to 13))
        assertEquals(RowPlacement(9, 200), place(true, null, "c" to 9))
        assertNull(place(false, null, "a" to 300))
    }

    @Test
    fun startingASelectionHoldsThePressedPhoto() {
        assertEquals(RowPlacement(25, 200), place(true, "c", "a" to 12, "c" to 25))
        // Later pages do not chase the selection.
        assertEquals(RowPlacement(12, -40), place(false, "c", "a" to 12, "c" to 25))
    }

    @Test
    fun nothingLeftStartsAtTheTopOfTheReloadedDay() {
        assertEquals(RowPlacement(0, 0), place(true, null))
        assertNull(place(false, null))
    }

    private fun day(epochDay: Long, count: Int, granularity: TimelineGrouping = TimelineGrouping.Day) =
        listOf<TimelineEntry>(TimelineEntry.DayHeader(epochDay, granularity)) + List(count) {
            TimelineEntry.Media(TimelineMedia(MediaKey("external_primary", epochDay * 1_000 + it), MediaKind.Image, 1,
                epochDay * 86_400_000L - it, 10, 10, 0))
        }

    @Test
    fun positionIsTheTopOfTheDayOnScreen() {
        val rows = day(20, 80) + day(19, 50)
        assertNull(timelinePosition(rows, 10, atNewest = true))
        assertEquals(TimelineAnchor(20, 10), timelinePosition(rows, 10, atNewest = false))
        assertEquals(TimelineAnchor(19, 4), timelinePosition(rows, 85, atNewest = true))
    }

    @Test
    fun deepInsideABigGroupStartsAtTheRowItself() {
        val rows = day(20, 400, TimelineGrouping.Month)
        assertEquals(20 * 86_400_000L - 299, timelinePosition(rows, 300, atNewest = true)?.fromMillis)
        assertEquals(TimelineAnchor(20, 100, 20 * 86_400_000L), timelinePosition(rows, 100, atNewest = true))
    }
}
