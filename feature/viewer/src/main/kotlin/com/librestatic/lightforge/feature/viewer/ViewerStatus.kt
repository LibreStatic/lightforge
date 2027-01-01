package com.librestatic.lightforge.feature.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** What the app says about work going on elsewhere. The viewer draws it below its top bar, away from its actions. */
val LocalViewerStatus = staticCompositionLocalOf<@Composable () -> Unit> { {} }
