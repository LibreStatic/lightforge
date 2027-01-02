package com.librestatic.lightforge.feature.videoeditor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedSlowMotionSectionTest {
    @Test
    fun startsCollapsedWhenNothingInsideIsUsed() {
        assertFalse(shouldStartAdvancedSlowMotionExpanded(hasSegments = false, interpolating = false, hasPendingMarkIn = false))
    }

    @Test
    fun startsExpandedForSegmentsInterpolationOrPendingMark() {
        assertTrue(shouldStartAdvancedSlowMotionExpanded(true, false, false))
        assertTrue(shouldStartAdvancedSlowMotionExpanded(false, true, false))
        assertTrue(shouldStartAdvancedSlowMotionExpanded(false, false, true))
    }
}
