package com.librestatic.lightforge.core.model

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DateEditPlannerTest {
    private val utc = ZoneId.of("UTC")
    private val ny = ZoneId.of("America/New_York")
    private val madrid = ZoneId.of("Europe/Madrid")

    private fun key(id: Long) = MediaKey("external", id)
    private fun millis(text: String, zone: ZoneId) = ZonedDateTime.parse("$text[${zone.id}]").toInstant().toEpochMilli()
    private fun at(millis: Long, zone: ZoneId): String = java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime().toString()
    private fun one(original: Long, mode: DateEditMode, zone: ZoneId): Long =
        DateEditPlanner.plan(listOf(DateEditInput(key(1), original)), mode, zone).single().newMillis

    @Test fun emptyInputGivesEmptyPlan() = assertEquals(emptyList<DateEditChange>(), DateEditPlanner.plan(emptyList(), DateEditMode.Shift(1, 0, 0), utc))

    @Test fun plusOneDayAcrossSpringForwardKeepsWallClock() {
        val original = millis("2024-03-09T12:00:00-05:00", ny)
        assertEquals("2024-03-10T12:00", at(one(original, DateEditMode.Shift(1, 0, 0), ny), ny))
        val madridOriginal = millis("2024-03-30T12:00:00+01:00", madrid)
        assertEquals("2024-03-31T12:00", at(one(madridOriginal, DateEditMode.Shift(1, 0, 0), madrid), madrid))
    }

    @Test fun plusOneDayAcrossFallBackKeepsWallClock() {
        val original = millis("2024-11-02T12:00:00-04:00", ny)
        val moved = one(original, DateEditMode.Shift(1, 0, 0), ny)
        assertEquals("2024-11-03T12:00", at(moved, ny))
        assertEquals(25L * 3_600_000L, moved - original)
        val madridOriginal = millis("2024-10-26T12:00:00+02:00", madrid)
        assertEquals("2024-10-27T12:00", at(one(madridOriginal, DateEditMode.Shift(1, 0, 0), madrid), madrid))
    }

    @Test fun hoursAreElapsedTimeAcrossSpringForward() {
        val original = millis("2024-03-10T01:30:00-05:00", ny)
        // 01:30 EST + 1 h elapsed is 03:30 EDT.
        assertEquals("2024-03-10T03:30", at(one(original, DateEditMode.Shift(0, 1, 0), ny), ny))
    }

    @Test fun hoursAreElapsedTimeAcrossFallBack() {
        val original = millis("2024-11-03T00:30:00-04:00", ny)
        assertEquals(3_600_000L * 2, one(original, DateEditMode.Shift(0, 2, 0), ny) - original)
        assertEquals("2024-11-03T01:30", at(one(original, DateEditMode.Shift(0, 2, 0), ny), ny))
    }

    @Test fun monthAndYearRollover() {
        val original = millis("2023-12-31T23:30:00Z", utc)
        assertEquals("2024-01-01T00:00", at(one(original, DateEditMode.Shift(0, 0, 30), utc), utc))
        assertEquals("2024-02-29T23:30", at(one(original, DateEditMode.Shift(60, 0, 0), utc), utc))
    }

    @Test fun negativeShifts() {
        val original = millis("2024-03-01T00:15:00Z", utc)
        assertEquals("2024-02-29T00:15", at(one(original, DateEditMode.Shift(-1, 0, 0), utc), utc))
        assertEquals("2024-02-28T22:45", at(one(original, DateEditMode.Shift(-1, -1, -30), utc), utc))
    }

    @Test fun mixedSignsCombine() {
        val original = millis("2024-06-10T12:00:00Z", utc)
        assertEquals("2024-06-12T10:00", at(one(original, DateEditMode.Shift(3, -26, 0), utc), utc))
    }

    @Test fun shiftPreservesInputOrder() {
        val inputs = listOf(DateEditInput(key(3), 3_000_000_000L), DateEditInput(key(1), 1_000_000_000L))
        val out = DateEditPlanner.plan(inputs, DateEditMode.Shift(0, 0, 1), utc)
        assertEquals(listOf(key(3), key(1)), out.map { it.key })
        assertEquals(listOf(3_000_060_000L, 1_000_060_000L), out.map { it.newMillis })
        assertEquals(listOf(3_000_000_000L, 1_000_000_000L), out.map { it.originalMillis })
    }

    @Test fun keepOrderPreservesGapsWithUnsortedInput() {
        val inputs = listOf(
            DateEditInput(key(1), 5_000_000L),
            DateEditInput(key(2), 1_000_000L),
            DateEditInput(key(3), 3_000_000L),
        )
        val out = DateEditPlanner.plan(inputs, DateEditMode.SetExact(10_000_000L, keepOrder = true), utc)
        assertEquals(listOf(key(1), key(2), key(3)), out.map { it.key })
        assertEquals(listOf(14_000_000L, 10_000_000L, 12_000_000L), out.map { it.newMillis })
    }

    @Test fun keepOrderTiesStayTied() {
        val inputs = listOf(DateEditInput(key(1), 2_000L), DateEditInput(key(2), 2_000L), DateEditInput(key(3), 9_000L))
        val out = DateEditPlanner.plan(inputs, DateEditMode.SetExact(50_000L, keepOrder = true), utc)
        assertEquals(listOf(50_000L, 50_000L, 57_000L), out.map { it.newMillis })
    }

    @Test fun setExactWithoutKeepOrderCollapsesAll() {
        val inputs = listOf(DateEditInput(key(1), 5_000L), DateEditInput(key(2), 1_000L))
        val out = DateEditPlanner.plan(inputs, DateEditMode.SetExact(77_000L, keepOrder = false), utc)
        assertEquals(listOf(77_000L, 77_000L), out.map { it.newMillis })
    }

    @Test fun singleItemGetsExactTime() {
        assertEquals(42_000L, one(9_000_000L, DateEditMode.SetExact(42_000L, keepOrder = true), utc))
    }

    @Test fun rejectsNonPositiveResults() {
        val inputs = listOf(DateEditInput(key(1), 1_000L))
        for (mode in listOf(DateEditMode.Shift(0, 0, -1), DateEditMode.SetExact(0L, true), DateEditMode.SetExact(-5L, false))) {
            try {
                DateEditPlanner.plan(inputs, mode, utc)
                fail("expected IllegalArgumentException for $mode")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!.isNotBlank())
            }
        }
    }
}
