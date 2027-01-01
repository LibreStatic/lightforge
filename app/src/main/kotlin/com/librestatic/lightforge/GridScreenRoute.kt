package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.window.layout.WindowMetricsCalculator
import com.librestatic.lightforge.core.designsystem.LocalGridScreen
import com.librestatic.lightforge.core.preferences.GridScreen
import com.librestatic.lightforge.core.preferences.withColumnsOn

/** The whole screen the activity is on, measured again when it is folded, unfolded or moved to another one. */
@Composable
internal fun rememberGridScreen(): GridScreen {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) {
        val bounds = WindowMetricsCalculator.getOrCreate().computeMaximumWindowMetrics(context).bounds
        GridScreen.of(bounds.width(), bounds.height(), context.resources.displayMetrics.density)
    }
}

/**
 * Keeps track of the screens the app is used on. [ready] is false until the first-run flag is settled:
 * storing anything before that would pass a new install for an old one and skip the welcome screens.
 */
@Composable
internal fun RememberGridScreenEffect(viewModel: GalleryViewModel, screen: GridScreen, known: Boolean, ready: Boolean) {
    LaunchedEffect(screen, known, ready) { if (ready && !known) viewModel.rememberGridScreen(screen) }
}

/** Stores a column count chosen in the timeline for the screen it was chosen on. */
@Composable
internal fun rememberGridColumnsChange(viewModel: GalleryViewModel): (Int) -> Unit {
    val screen = LocalGridScreen.current
    return remember(viewModel, screen) {
        { columns ->
            viewModel.updateGallerySettings { it.copy(thumbnails = it.thumbnails.withColumnsOn(screen, columns)) }
        }
    }
}
