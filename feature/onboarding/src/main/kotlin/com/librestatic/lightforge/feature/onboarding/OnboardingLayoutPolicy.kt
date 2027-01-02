package com.librestatic.lightforge.feature.onboarding

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryWindowClass
import com.librestatic.lightforge.core.designsystem.galleryWindowClass

/** Below this height (landscape phones) heroes get lower so the copy fits above the footer. */
internal val OnboardingShortWindowHeight = 480.dp

/** A landscape phone is wide enough for two panes from here, even though it is short. */
internal val OnboardingLandscapeTwoPaneWidth = 700.dp

/**
 * Whether the wizard splits into a hero pane and a text pane: Expanded windows (tablets, the
 * unfolded fold, landscape tablets) and landscape phones. Everything else keeps the phone column.
 */
internal fun onboardingTwoPane(width: Dp, height: Dp): Boolean =
    galleryWindowClass(width) == GalleryWindowClass.Expanded ||
        (height < OnboardingShortWindowHeight && width >= OnboardingLandscapeTwoPaneWidth)

/** The tallest feature sample, the dense timeline: five 30 dp rows and their 4 dp gaps. */
internal val OnboardingSampleContentHeight = 166.dp

/** Height of the feature sample card, in the hero pane or above the copy of the single column. */
internal fun onboardingSampleHeight(heroPane: Boolean, short: Boolean): Dp = when {
    heroPane -> if (short) 208.dp else 320.dp
    short -> 140.dp
    else -> 220.dp
}

/** How much to shrink a sample so that it fits in [available] height. Never enlarges it. */
internal fun onboardingSampleScale(available: Dp): Float =
    (available / OnboardingSampleContentHeight).coerceAtMost(1f)
