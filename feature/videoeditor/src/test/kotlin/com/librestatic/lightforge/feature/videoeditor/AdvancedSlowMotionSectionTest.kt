package com.librestatic.lightforge.feature.videoeditor

import androidx.compose.runtime.saveable.SaverScope
import com.librestatic.lightforge.core.editing.video.SlowMotionSegment
import org.junit.Assert.assertEquals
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
        assertFalse(AdvancedSlowMotionState().isExpanded(inUse = false))
        assertTrue(AdvancedSlowMotionState().isExpanded(inUse = true))
        assertTrue(AdvancedSlowMotionState(openedByUse = true).isExpanded(inUse = false))
        assertFalse(AdvancedSlowMotionState(userChoice = false, openedByUse = true).isExpanded(inUse = true))
        assertTrue(AdvancedSlowMotionState(userChoice = true).isExpanded(inUse = false))
    }

    @Test
    fun choiceSurvivesSaveAndRestore() {
        listOf(null, true, false).forEach { choice ->
            val saved = with(AdvancedSlowMotionState.Saver) {
                SaverScope { true }.save(AdvancedSlowMotionState(choice, openedByUse = true))
            }
            val restored = AdvancedSlowMotionState.Saver.restore(saved!!)!!
            assertEquals(choice, restored.userChoice)
            assertTrue(restored.openedByUse)
        }
    }
}
