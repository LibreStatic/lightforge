package com.librestatic.lightforge.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance

/**
 * The app's snackbar host.
 *
 * @param overBlack for the viewer, which is black in every theme: a light theme's dark snackbar would have no visible
 * edge there, so it uses the theme's light surface instead.
 */
@Composable
fun GallerySnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier, overBlack: Boolean = false) {
    SnackbarHost(hostState, modifier) { data ->
        val colors = MaterialTheme.colorScheme
        if (overBlack && colors.inverseSurface.luminance() < DarkContainerLuminance) {
            Snackbar(
                snackbarData = data,
                containerColor = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
                actionColor = colors.primary,
                actionContentColor = colors.primary,
                dismissActionContentColor = colors.onSurfaceVariant,
            )
        } else {
            Snackbar(data)
        }
    }
}

private const val DarkContainerLuminance = 0.5f
