package com.librestatic.lightforge.feature.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion

internal const val DemoAspect = 1.85f

/** Each page's illustration. With reduced motion it stays on its last frame. */
@Composable
internal fun GestureDemo(feature: Highlight, modifier: Modifier = Modifier) {
    val reduced = rememberGalleryReducedMotion()
    val progress = remember { Animatable(0f) }
    LaunchedEffect(reduced) {
        if (!reduced) progress.animateTo(1f, repeatable(3, tween(1500), RepeatMode.Reverse))
    }
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.aspectRatio(DemoAspect).background(colors.primaryContainer, MaterialTheme.shapes.large)) {
        val demo = Demo(this, colors.onPrimaryContainer, if (reduced) 1f else progress.value)
        demo.box(56f, 14f, 208f, 144f, .08f)
        feature.demo.invoke(demo)
    }
}

/** Shapes on a 320 unit wide board; [t] runs from 0 to 1. */
internal class Demo(private val scope: DrawScope, private val ink: Color, val t: Float) {
    private val unit = scope.size.width / 320f

    private fun at(x: Float, y: Float) = Offset(x * unit, y * unit)

    /** How far a step that starts at [from] and lasts [length] has gone. */
    fun step(from: Float, length: Float = .4f) = ((t - from) / length).coerceIn(0f, 1f)

    fun mix(from: Float, to: Float, amount: Float = t) = from + (to - from) * amount

    fun box(x: Float, y: Float, w: Float, h: Float, alpha: Float = .4f, corner: Float = 8f) =
        scope.drawRoundRect(ink, at(x, y), Size(w * unit, h * unit), CornerRadius(corner * unit), alpha = alpha)

    fun frame(x: Float, y: Float, w: Float, h: Float, alpha: Float = 1f, corner: Float = 10f) =
        scope.drawRoundRect(
            ink, at(x, y), Size(w * unit, h * unit), CornerRadius(corner * unit),
            alpha = alpha, style = Stroke(3 * unit),
        )

    fun dot(x: Float, y: Float, radius: Float, alpha: Float = 1f) =
        scope.drawCircle(ink, radius * unit, at(x, y), alpha = alpha)

    fun ring(x: Float, y: Float, radius: Float, alpha: Float = 1f) =
        scope.drawCircle(ink, radius * unit, at(x, y), alpha = alpha, style = Stroke(3 * unit))

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, alpha: Float = 1f, width: Float = 4f) =
        scope.drawLine(ink, at(x1, y1), at(x2, y2), width * unit, StrokeCap.Round, alpha = alpha)

    fun arc(x: Float, y: Float, radius: Float, start: Float, sweep: Float, alpha: Float = 1f) =
        scope.drawArc(
            ink, start, sweep, false, at(x - radius, y - radius), Size(2 * radius * unit, 2 * radius * unit),
            alpha = alpha, style = Stroke(3 * unit),
        )

    fun play(x: Float, y: Float, size: Float, alpha: Float = 1f) {
        line(x, y - size, x, y + size, alpha)
        line(x, y - size, x + size * 1.5f, y, alpha)
        line(x, y + size, x + size * 1.5f, y, alpha)
    }

    fun check(x: Float, y: Float, alpha: Float = 1f) {
        line(x - 8, y, x - 2, y + 6, alpha)
        line(x - 2, y + 6, x + 10, y - 7, alpha)
    }

    /** A row of tiles, as in a photo grid. */
    fun row(x: Float, y: Float, count: Int, size: Float, gap: Float = 4f, alpha: Float = .4f) =
        repeat(count) { box(x + it * (size + gap), y, size, size, alpha, 5f) }

    fun phone(x: Float, y: Float, w: Float = 58f, h: Float = 112f) = frame(x, y, w, h)
}
