package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * A sideways drag over a video moves through it; the whole width is the whole video. Right is always
 * forward, as the time does not run the other way in languages that are read from the right.
 *
 * [onSeek] gets each position under the finger and [onEnd] the end of the drag, also a cancelled one.
 */
@Composable
internal fun Modifier.viewerDragToSeek(
    enabled: Boolean,
    key: Any?,
    positionMillis: Long,
    durationMillis: Long,
    onSeek: (Long) -> Unit,
    onEnd: () -> Unit,
): Modifier {
    val latestPosition by rememberUpdatedState(positionMillis)
    val latestDuration by rememberUpdatedState(durationMillis)
    val latestOnSeek by rememberUpdatedState(onSeek)
    val latestOnEnd by rememberUpdatedState(onEnd)
    if (!enabled) return this
    return pointerInput(key) {
        var from = 0L
        var travel = 0f
        var seeking = false
        fun end() {
            if (seeking) latestOnEnd()
            seeking = false
        }
        try {
            detectHorizontalDragGestures(
                onDragStart = { from = latestPosition; travel = 0f },
                onDragEnd = ::end,
                onDragCancel = ::end,
            ) { change, amount ->
                change.consume()
                travel += amount
                seeking = true
                latestOnSeek(dragSeekTargetMillis(from, travel, size.width.toFloat(), latestDuration))
            }
        } finally {
            end()
        }
    }
}
