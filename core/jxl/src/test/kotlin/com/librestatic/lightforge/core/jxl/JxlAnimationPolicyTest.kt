package com.librestatic.lightforge.core.jxl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JxlAnimationPolicyTest {
    @Test fun shortDelaysUseTheBrowserDefault() {
        assertEquals(100, JxlAnimationPolicy.frameDelayMs(0))
        assertEquals(100, JxlAnimationPolicy.frameDelayMs(10))
        assertEquals(20, JxlAnimationPolicy.frameDelayMs(20))
        assertEquals(3000, JxlAnimationPolicy.frameDelayMs(3000))
    }

    @Test fun zeroLoopsMeansForever() {
        assertTrue(JxlAnimationPolicy.shouldLoop(0, 1_000))
    }

    @Test fun finiteLoopsStopAfterTheLastPass() {
        assertTrue(JxlAnimationPolicy.shouldLoop(3, 2))
        assertFalse(JxlAnimationPolicy.shouldLoop(3, 3))
        assertFalse(JxlAnimationPolicy.shouldLoop(1, 1))
    }

    @Test fun cacheBudgetIsInclusive() {
        val budget = JxlAnimationPolicy.CACHE_BUDGET_BYTES
        assertTrue(JxlAnimationPolicy.fitsCache(budget - 10, 10))
        assertFalse(JxlAnimationPolicy.fitsCache(budget - 10, 11))
    }
}
