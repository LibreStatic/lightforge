package com.librestatic.lightforge.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val FadeWidth = 32.dp

/**
 * Fades out the edge of a sideways row where there is more to scroll to, so a cut chip reads as "there is more"
 * and not as a broken one. Put it before the scroll modifier, or on a LazyRow with the same [state].
 */
@Composable
fun Modifier.sidewaysFade(state: ScrollableState): Modifier {
    val start by animateFloatAsState(if (state.canScrollBackward) 1f else 0f, label = "fadeStart")
    val end by animateFloatAsState(if (state.canScrollForward) 1f else 0f, label = "fadeEnd")
    return this
        .graphicsLayer {
            // The fade erases pixels, so the row needs a layer of its own while there is one.
            compositingStrategy = if (start > 0f || end > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        }
        .drawWithContent {
            drawContent()
            val width = minOf(FadeWidth.toPx(), size.width / 4)
            val leftToRight = layoutDirection == LayoutDirection.Ltr
            val left = if (leftToRight) start else end
            val right = if (leftToRight) end else start
            if (left > 0f) {
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 1f - left), Color.Black), 0f, width),
                    size = Size(width, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (right > 0f) {
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Black, Color.Black.copy(alpha = 1f - right)), size.width - width, size.width,
                    ),
                    topLeft = Offset(size.width - width, 0f),
                    size = Size(width, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
}

/** Sideways scrolling with [sidewaysFade], for a row of chips or buttons. */
@Composable
fun Modifier.fadingHorizontalScroll(state: ScrollState = rememberScrollState()): Modifier =
    sidewaysFade(state).horizontalScroll(state)
