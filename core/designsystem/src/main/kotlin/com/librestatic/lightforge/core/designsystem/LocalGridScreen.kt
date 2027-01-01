package com.librestatic.lightforge.core.designsystem

import androidx.compose.runtime.staticCompositionLocalOf
import com.librestatic.lightforge.core.preferences.GridScreen

/**
 * The screen the app is on, which decides whose column count the photo grids use. Provided once at the app
 * root, next to [LocalThumbnailTileSettings]; null where it is not known, which uses the shared count.
 */
val LocalGridScreen = staticCompositionLocalOf<GridScreen?> { null }
