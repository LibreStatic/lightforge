package com.librestatic.lightforge.feature.viewer

import androidx.core.view.WindowInsetsControllerCompat

/**
 * For screens that hide the system bars. The back gesture has to work at the first swipe: with the bars that show for a
 * moment instead, the system keeps that swipe for bringing them in and the person has to go back twice.
 */
internal const val HiddenSystemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
