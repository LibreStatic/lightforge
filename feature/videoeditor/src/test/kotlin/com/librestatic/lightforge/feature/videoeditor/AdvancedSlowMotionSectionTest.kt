package com.librestatic.lightforge.feature.videoeditor

import com.librestatic.lightforge.core.editing.video.SlowMotionSegment
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedSlowMotionSectionTest {
    @Test
    fun freshClipIsNotInUseEvenThoughInterpolationIsOnByDefault() {
        assertFalse(isAdvancedSlowMotionInUse(VideoEditorContentState()))
        assertFalse(isAdvancedSlowMotionInUse(VideoEditorContentState(speed = 2f)))
    }

    @Test
    fun rangesPendingMarkAndEffectiveInterpolationAreInUse() {
        val segment = SlowMotionSegment(startMillis = 0, endMillis = 1_000)
        assertTrue(isAdvancedSlowMotionInUse(VideoEditorContentState(slowMotionSegments = listOf(segment))))
        assertTrue(isAdvancedSlowMotionInUse(VideoEditorContentState(slowMotionMarkInMillis = 500)))
        assertTrue(isAdvancedSlowMotionInUse(VideoEditorContentState(speed = 0.5f)))
        assertFalse(isAdvancedSlowMotionInUse(VideoEditorContentState(speed = 0.5f, interpolateSlowMotion = false)))
    }

    @Test
    fun followsUseUntilThePersonToggles() {
        assertFalse(isAdvancedSlowMotionExpanded(userChoice = null, openedByUse = false, inUse = false))
        assertTrue(isAdvancedSlowMotionExpanded(userChoice = null, openedByUse = false, inUse = true))
        assertTrue(isAdvancedSlowMotionExpanded(userChoice = null, openedByUse = true, inUse = false))
        assertFalse(isAdvancedSlowMotionExpanded(userChoice = false, openedByUse = true, inUse = true))
        assertTrue(isAdvancedSlowMotionExpanded(userChoice = true, openedByUse = false, inUse = false))
    }
}
