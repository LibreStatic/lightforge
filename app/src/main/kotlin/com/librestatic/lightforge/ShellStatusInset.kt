package com.librestatic.lightforge

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/**
 * Space under the floating messages. The selection bar and the floating navigation replace each
 * other, but the leaving one keeps its size until its exit ends; adding both would show a message
 * too high and drop it a moment later. With the navigation in place, [bottomOverlay] only counts
 * when [overlayStays] (a hint that sits above it).
 *
 * A message already on screen glides to a new position; with none, the space changes at once so the
 * next one appears where it will stay.
 */
@Composable
internal fun shellStatusBottomInset(
    navigationChrome: Dp,
    bottomOverlay: Dp,
    overlayStays: Boolean,
    snackbarHostState: SnackbarHostState,
): Dp {
    val target = shellStatusBottomTarget(navigationChrome, bottomOverlay, overlayStays)
    val inset by animateDpAsState(
        target,
        if (snackbarHostState.currentSnackbarData == null) snap() else spring(stiffness = StatusInsetStiffness),
        label = "status-inset",
    )
    return inset
}

internal fun shellStatusBottomTarget(navigationChrome: Dp, bottomOverlay: Dp, overlayStays: Boolean): Dp =
    if (overlayStays) navigationChrome + bottomOverlay else navigationChrome

/**
 * Full-bleed screens (viewer, editors) draw behind the system bars, so the scaffold gives their
 * messages no bottom inset. Without this, the three-button bar or the launcher taskbar covers the
 * message and its action.
 */
@Composable
internal fun Modifier.shellStatusSystemInset(route: SurfaceRoute): Modifier =
    if (surfaceIsFullBleed(route)) {
        windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.tappableElement).only(WindowInsetsSides.Bottom))
    } else this

private const val StatusInsetStiffness = 700f
