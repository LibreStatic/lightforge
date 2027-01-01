package com.librestatic.lightforge.feature.trash

import org.junit.Assert.assertEquals
import org.junit.Test

class TrashDaysLeftTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_780_000_000_000L

    @Test
    fun aStartedDayCountsAsAWholeOne() {
        assertEquals(1, trashDaysLeft(now + 1, now))
        assertEquals(1, trashDaysLeft(now + day, now))
        assertEquals(2, trashDaysLeft(now + day + 1, now))
        assertEquals(30, trashDaysLeft(now + 30 * day, now))
    }

    @Test
    fun nothingIsLeftOnceTheMomentPassed() {
        assertEquals(0, trashDaysLeft(now, now))
        assertEquals(0, trashDaysLeft(now - day, now))
    }
}
