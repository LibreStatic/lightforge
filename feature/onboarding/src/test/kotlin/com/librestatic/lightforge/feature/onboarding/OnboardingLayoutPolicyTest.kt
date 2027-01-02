package com.librestatic.lightforge.feature.onboarding

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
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

    @Test fun samplesKeepTheirSizeWhereTheCardHasRoom() {
        // 20 dp of padding above and below the sample.
        listOf(true to true, true to false, false to false).forEach { (heroPane, short) ->
            assertEquals(1f, onboardingSampleScale(onboardingSampleHeight(heroPane, short) - 40.dp), 0f)
        }
    }

    @Test fun shortSingleColumnShrinksSamplesToFit() {
        // 8 dp of padding above and below the sample.
        val available = onboardingSampleHeight(heroPane = false, short = true) - 16.dp
        val scale = onboardingSampleScale(available)
        assertTrue(scale < 1f)
        assertEquals(available.value, (OnboardingSampleContentHeight * scale).value, 0.01f)
    }
}
