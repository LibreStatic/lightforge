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
