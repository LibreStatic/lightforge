package com.librestatic.lightforge.feature.onboarding

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingLayoutPolicyTest {
    private fun twoPane(w: Int, h: Int) = onboardingTwoPane(w.dp, h.dp)

    @Test fun phonePortraitKeepsOneColumn() {
        assertFalse(twoPane(360, 800))
        assertFalse(twoPane(411, 914))
    }

    @Test fun mediumPortraitTabletKeepsOneColumn() {
        assertFalse(twoPane(600, 900))
        assertFalse(twoPane(839, 1200))
    }

    @Test fun expandedWidthUsesTwoPanes() {
        assertTrue(twoPane(840, 600))
        assertTrue(twoPane(1000, 800))
        assertTrue(twoPane(1280, 800))
    }

    @Test fun landscapePhoneUsesTwoPanes() {
        assertTrue(twoPane(800, 360))
        assertTrue(twoPane(700, 479))
    }

    @Test fun narrowShortWindowKeepsOneColumn() {
        assertFalse(twoPane(699, 360))
        assertFalse(twoPane(640, 300))
    }

    @Test fun shortMediumWindowAtHeightBoundaryKeepsOneColumn() {
        assertFalse(twoPane(800, 480))
    }
}
