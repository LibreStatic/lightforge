package com.librestatic.lightforge.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val FadeHeight = 40.dp
private val BarWidth = 4.dp
private val BarMinHeight = 24.dp

/**
 * Shows that a short page goes on: its edge fades where there is more to read, and a thin bar at the
 * side tells how much. Neither is drawn when everything fits. Put it before the scroll modifier.
 */
@Composable
fun Modifier.verticalScrollCue(state: ScrollState): Modifier {
    val top by animateFloatAsState(if (state.canScrollBackward) 1f else 0f, label = "fadeTop")
    val bottom by animateFloatAsState(if (state.canScrollForward) 1f else 0f, label = "fadeBottom")
    val bar = MaterialTheme.colorScheme.onSurfaceVariant
    return this
        .drawWithContent {
            drawContent()
            if (state.maxValue in 1 until Int.MAX_VALUE) {
                val width = BarWidth.toPx()
                val height = maxOf(BarMinHeight.toPx(), size.height * size.height / (size.height + state.maxValue))
                drawRoundRect(
                    bar,
                    topLeft = Offset(
                        if (layoutDirection == LayoutDirection.Ltr) size.width - width else 0f,
                        (size.height - height) * state.value / state.maxValue,
                    ),
                    size = Size(width, height),
                    cornerRadius = CornerRadius(width / 2),
                    alpha = 0.6f,
                )
            }
        }
        .graphicsLayer {
            // The fade erases pixels, so the page needs a layer of its own while there is one.
            compositingStrategy = if (top > 0f || bottom > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        }
        .drawWithContent {
            drawContent()
            val height = minOf(FadeHeight.toPx(), size.height / 4)
            if (top > 0f) {
                drawRect(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 1f - top), Color.Black), 0f, height),
                    size = Size(size.width, height),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (bottom > 0f) {
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Black, Color.Black.copy(alpha = 1f - bottom)), size.height - height, size.height,
                    ),
                    topLeft = Offset(0f, size.height - height),
                    size = Size(size.width, height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
}
