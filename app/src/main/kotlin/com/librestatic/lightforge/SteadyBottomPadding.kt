package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay

/** Longer than the change from the navigation bar to the selection bar, and back. */
private const val BottomBarsSwapMillis = 600L

/**
 * [target], but it grows at once and shrinks only when it stays small. While the navigation bar leaves and the
 * selection bar arrives neither takes up room, and a list resting at its end jumped to fill the gap.
 */
@Composable
internal fun rememberSteadyBottomPadding(target: Dp): Dp {
    var held by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        if (target < held) delay(BottomBarsSwapMillis)
        held = target
    }
    return maxOf(held, target)
}
