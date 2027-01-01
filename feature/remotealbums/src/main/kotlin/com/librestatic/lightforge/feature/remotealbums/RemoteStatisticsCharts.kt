package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Seconds from one side of the graph to the other. */
private const val GraphSeconds = 60

/** The last minute: what comes in with a whole line, what goes out with a cut one. The newest is at the right. */
@Composable
internal fun SpeedGraph(recent: List<RemoteTraffic>, top: Long, description: String, modifier: Modifier = Modifier) {
    val received = MaterialTheme.colorScheme.primary
    val sent = MaterialTheme.colorScheme.tertiary
    val lines = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(88.dp).semantics { contentDescription = description }) {
        val hairline = 1.dp.toPx()
        for (part in 0..2) {
            val y = (size.height - hairline) * part / 2 + hairline / 2
            drawLine(lines, Offset(0f, y), Offset(size.width, y), hairline)
        }
        if (recent.size < 2) return@Canvas
        val stroke = 2.dp.toPx()
        val room = size.height - stroke
        val step = size.width / (GraphSeconds - 1)

        fun line(of: (RemoteTraffic) -> Long) =
            Path().apply {
                recent.forEachIndexed { index, second ->
                    val x = size.width - (recent.lastIndex - index) * step
                    val y = stroke / 2 + room * (1 - (of(second).toFloat() / top).coerceIn(0f, 1f))
                    if (index == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
        val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        drawPath(line { it.sent }, sent, style = Stroke(stroke, join = StrokeJoin.Round, pathEffect = dashes))
        drawPath(line { it.received }, received, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** One bar divided by [parts]. The rows under it say the same in words. */
@Composable
internal fun PartsBar(parts: List<Pair<Color, Long>>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        val shown = parts.filter { it.second > 0 }
        if (shown.isEmpty()) return@Canvas
        val gap = 2.dp.toPx()
        val least = 3.dp.toPx()
        val room = size.width - gap * (shown.size - 1)
        val total = shown.sumOf { it.second }.toFloat()
        // The smallest ones stay visible, and the others give them the room.
        val wanted = shown.map { maxOf(least, room * it.second / total) }
        val scale = room / wanted.sum()
        var x = 0f
        shown.forEachIndexed { index, (color, _) ->
            val width = wanted[index] * scale
            val round = CornerRadius(4.dp.toPx())
            val square = CornerRadius.Zero
            val start = if (index == 0) round else square
            val end = if (index == shown.lastIndex) round else square
            val part = RoundRect(Rect(Offset(x, 0f), Size(width, size.height)), start, end, end, start)
            drawPath(Path().apply { addRoundRect(part) }, color)
            x += width + gap
        }
    }
}

/** One bar for each day; a tap or a finger moving along it chooses one. For a screen reader it is a slider. */
@Composable
internal fun DayBars(
    days: List<RemoteTraffic>,
    selected: Int,
    description: String,
    selectedDescription: String,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // What came in below, what went out above, in the colors of the speeds. The day chosen is the whole one.
    val strong = MaterialTheme.colorScheme.primary
    val other = MaterialTheme.colorScheme.tertiary
    val base = MaterialTheme.colorScheme.outlineVariant
    val select by rememberUpdatedState(onSelect)
    val current by rememberUpdatedState(selected)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(96.dp)
            .semantics {
                contentDescription = description
                stateDescription = selectedDescription
                progressBarRangeInfo = ProgressBarRangeInfo(selected.toFloat(), 0f..days.lastIndex.toFloat(), (days.size - 2).coerceAtLeast(0))
                setProgress { to ->
                    select(to.roundToInt().coerceIn(0, days.lastIndex))
                    true
                }
            }
            .onKeyEvent { event ->
                val by = if (event.key == Key.DirectionLeft) -1 else if (event.key == Key.DirectionRight) 1 else 0
                val next = current + by
                if (by == 0 || next !in days.indices) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) select(next)
                true
            }
            .focusable()
            .pointerInput(days.size) {
                detectTapGestures { select((it.x / size.width * days.size).toInt().coerceIn(0, days.lastIndex)) }
            }
            .pointerInput(days.size) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    select((change.position.x / size.width * days.size).toInt().coerceIn(0, days.lastIndex))
                }
            },
    ) {
        val top = days.maxOf { it.total }.coerceAtLeast(1).toFloat()
        val slot = size.width / days.size
        val gap = if (days.size > 31) 1.dp.toPx() else 2.dp.toPx()
        val width = (slot - gap).coerceAtMost(28.dp.toPx())
        val floor = size.height - 1.dp.toPx()
        drawLine(base, Offset(0f, floor), Offset(size.width, floor), 1.dp.toPx())
        days.forEachIndexed { index, day ->
            val x = slot * index + (slot - width) / 2
            if (day.total > 0) {
                val height = maxOf(2.dp.toPx(), floor * day.total / top)
                val round = CornerRadius(minOf(4.dp.toPx(), width / 2, height))
                val bar = Path().apply { addRoundRect(RoundRect(Rect(Offset(x, floor - height), Size(width, height)), round, round)) }
                val alpha = if (index == selected) 1f else 0.65f
                clipPath(bar) {
                    val received = height * day.received / day.total
                    drawRect(other.copy(alpha = alpha), Offset(x, floor - height), Size(width, height - received))
                    drawRect(strong.copy(alpha = alpha), Offset(x, floor - received), Size(width, received))
                }
            }
            // A day with nothing is chosen all the same.
            if (index == selected) drawLine(strong, Offset(x, floor), Offset(x + width, floor), 3.dp.toPx())
        }
    }
}
