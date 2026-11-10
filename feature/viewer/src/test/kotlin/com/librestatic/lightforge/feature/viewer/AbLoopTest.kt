package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AbLoopTest {
    @Test
    fun loopIsActiveOnlyWithBothPoints() {
        assertFalse(AbLoop.None.isActive)
        assertTrue(AbLoop.None.isEmpty)
        assertFalse(AbLoop.None.withStartAt(1_000).isActive)
        assertFalse(AbLoop.None.withEndAt(2_000).isActive)
        assertTrue(AbLoop.None.withStartAt(1_000).withEndAt(2_000).isActive)
    }

    @Test
    fun settingAPastBDropsB() {
        val loop = AbLoop(1_000, 3_000).withStartAt(2_600)
        assertEquals(AbLoop(2_600, null), loop)
        assertEquals(AbLoop(2_500, 3_000), AbLoop(1_000, 3_000).withStartAt(2_500))
    }

    @Test
    fun settingBBeforeADropsA() {
        assertEquals(AbLoop(null, 1_200), AbLoop(1_000, 3_000).withEndAt(1_200))
        assertEquals(AbLoop(1_000, 1_500), AbLoop(1_000, 3_000).withEndAt(1_500))
    }

    @Test
    fun pointsAreClampedToTheVideo() {
        assertEquals(0L, AbLoop.None.withStartAt(-5, 10_000).startMillis)
        assertEquals(10_000L, AbLoop.None.withEndAt(12_000, 10_000).endMillis)
    }

    @Test
    fun nudgeMovesByTheDeltaAndKeepsTheMinimumLength() {
        val loop = AbLoop(1_000, 2_000)
        assertEquals(1_100L, loop.nudgeStart(100).startMillis)
        assertEquals(900L, loop.nudgeStart(-100).startMillis)
        assertEquals(2_100L, loop.nudgeEnd(100, 10_000).endMillis)
        assertEquals(1_500L, AbLoop(1_000, 1_550).nudgeEnd(-100, 10_000).endMillis)
        assertEquals(1_050L, AbLoop(1_000, 1_550).nudgeStart(100).startMillis)
    }

    @Test
    fun nudgeIsClampedAtTheEdges() {
        assertEquals(0L, AbLoop(50, 2_000).nudgeStart(-100).startMillis)
        assertEquals(10_000L, AbLoop(1_000, 9_950).nudgeEnd(100, 10_000).endMillis)
        assertEquals(2_500L, AbLoop(1_000, 3_000).nudgeStart(5_000).startMillis)
    }

    @Test
    fun nudgingAMissingPointDoesNothing() {
        assertEquals(AbLoop(1_000, null), AbLoop(1_000, null).nudgeEnd(100))
        assertEquals(AbLoop(null, 1_000), AbLoop(null, 1_000).nudgeStart(100))
    }
}
