package com.librestatic.lightforge

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.librestatic.lightforge.core.designsystem.LocalGalleryTopBarWindowInsets

/**
 * The top bar of a route as part of that route's screen. A bar outside the screens changes the moment the route does:
 * it pushes down the screen that is leaving and draws the new title over the old one.
 */
internal fun withRouteTopBar(
    bar: @Composable (SurfaceRoute) -> Unit,
    controls: @Composable (SurfaceRoute) -> Unit,
    shown: Boolean,
): @Composable (SurfaceRoute) -> Unit = { route ->
    // The shell has already cleared the status bar for what it holds, except on the screens that go edge to edge:
    // there the bar keeps clear of it by itself, or its buttons end under the system's and cannot be tapped.
    if (shown) {
        if (surfaceIsFullBleed(route)) bar(route)
        else CompositionLocalProvider(LocalGalleryTopBarWindowInsets provides WindowInsets(0, 0, 0, 0)) { bar(route) }
    }
    controls(route)
}
