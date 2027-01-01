package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The room at each side of the seek bar. */
internal val ScrubberEdge = 12.dp

/** Where on a bar with [edge] at each side the finger is, from 0 to 1. */
internal fun scrubFraction(x: Float, width: Float, edge: Float): Float =
    ((x - edge) / (width - 2 * edge).coerceAtLeast(1f)).coerceIn(0f, 1f)

/** Drags that start in the [edge] at each side of the bar move it too. [onScrub] gets null when the finger leaves. */
internal fun Modifier.scrubFromEdges(edge: Dp, onScrub: (Float?) -> Unit): Modifier = composed {
    val scrub by rememberUpdatedState(onScrub)
    pointerInput(edge) {
        val side = edge.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.position.x in side..size.width - side) return@awaitEachGesture
            down.consume()
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
            scrub(scrubFraction(drag.position.x, size.width.toFloat(), side))
            horizontalDrag(drag.id) {
                it.consume()
                scrub(scrubFraction(it.position.x, size.width.toFloat(), side))
            }
            scrub(null)
        }
    }
}
