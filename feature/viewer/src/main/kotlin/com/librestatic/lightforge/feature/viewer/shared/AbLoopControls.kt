package com.librestatic.lightforge.feature.viewer.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.feature.viewer.AbLoop
import com.librestatic.lightforge.feature.viewer.R
import java.util.Locale

const val AB_LOOP_CHIP_TEST_TAG = "ab_loop_chip"
const val AB_LOOP_SECTION_TEST_TAG = "ab_loop_section"
const val AB_LOOP_MARKERS_TEST_TAG = "ab_loop_markers"

/** What the A-B section can do; the viewer wires these to its video controller. */
internal class AbLoopActions(
    val onSetA: () -> Unit,
    val onSetB: () -> Unit,
    val onNudgeA: (Long) -> Unit,
    val onNudgeB: (Long) -> Unit,
    val onClear: () -> Unit,
)

/** "m:ss.t" for a point of the loop; tenths are what the fine-tune buttons move by. */
internal fun formatAbLoopTime(millis: Long, locale: Locale = Locale.getDefault()): String {
    val tenths = millis.coerceAtLeast(0L) / 100L
    val seconds = tenths / 10L
    return String.format(locale, "%d:%02d.%d", seconds / 60L, seconds % 60L, tenths % 10L)
}

/** Small "A-B" tag shown next to the speed chip while the loop runs; opens the sheet that edits it. */
@Composable
internal fun AbLoopChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.viewer_ab_loop_active_description)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .defaultMinSize(minWidth = 48.dp)
            .testTag(AB_LOOP_CHIP_TEST_TAG)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .background(GalleryOverlayTokens.Content.copy(alpha = 0.16f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                stringResource(R.string.viewer_ab_loop_short),
                style = MaterialTheme.typography.labelLarge,
                color = GalleryOverlayTokens.Content,
            )
        }
    }
}

/** The "A-B loop" block of the speed sheet: set A and B from the playhead, fine-tune them, clear. */
@Composable
internal fun AbLoopSection(loop: AbLoop, actions: AbLoopActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag(AB_LOOP_SECTION_TEST_TAG), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.viewer_ab_loop),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            TextButton(onClick = actions.onClear, enabled = !loop.isEmpty, modifier = Modifier.testTag("ab_loop_clear")) {
                Text(stringResource(R.string.viewer_ab_loop_clear))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AbLoopPoint(
                modifier = Modifier.weight(1f),
                tag = "a",
                setLabel = stringResource(R.string.viewer_ab_loop_set_a),
                millis = loop.startMillis,
                onSet = actions.onSetA,
                onNudge = actions.onNudgeA,
                earlierDescription = stringResource(R.string.viewer_ab_loop_a_earlier),
                laterDescription = stringResource(R.string.viewer_ab_loop_a_later),
            )
            AbLoopPoint(
                modifier = Modifier.weight(1f),
                tag = "b",
                setLabel = stringResource(R.string.viewer_ab_loop_set_b),
                millis = loop.endMillis,
                onSet = actions.onSetB,
                onNudge = actions.onNudgeB,
                earlierDescription = stringResource(R.string.viewer_ab_loop_b_earlier),
                laterDescription = stringResource(R.string.viewer_ab_loop_b_later),
            )
        }
    }
}

@Composable
private fun AbLoopPoint(
    tag: String,
    setLabel: String,
    millis: Long?,
    onSet: () -> Unit,
    onNudge: (Long) -> Unit,
    earlierDescription: String,
    laterDescription: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalButton(
            onClick = onSet,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ab_loop_set_$tag"),
        ) { Text(setLabel) }
        Text(
            text = millis?.let { formatAbLoopTime(it) } ?: stringResource(R.string.viewer_ab_loop_not_set),
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("ab_loop_time_$tag"),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onNudge(-AbLoop.NudgeMillis) },
                enabled = millis != null,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .testTag("ab_loop_${tag}_earlier")
                    .semantics { contentDescription = earlierDescription },
            ) { Text(stringResource(R.string.viewer_ab_loop_nudge_earlier), maxLines = 1) }
            OutlinedButton(
                onClick = { onNudge(AbLoop.NudgeMillis) },
                enabled = millis != null,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .testTag("ab_loop_${tag}_later")
                    .semantics { contentDescription = laterDescription },
            ) { Text(stringResource(R.string.viewer_ab_loop_nudge_later), maxLines = 1) }
        }
    }
}

/**
 * A and B drawn over a seek bar as brackets with the span between them shaded. Fills its parent,
 * which must be the bar's box; positions follow the layout direction like the slider's own.
 */
@Composable
internal fun AbLoopMarkers(
    loop: AbLoop,
    durationMillis: Long,
    modifier: Modifier = Modifier,
    /** Space the slider keeps free at both ends of its track for the thumb. */
    trackInset: androidx.compose.ui.unit.Dp = 2.dp,
    /** False for a bar that does not mirror its own playhead in RTL. */
    followLayoutDirection: Boolean = true,
) {
    if (loop.isEmpty || durationMillis <= 0L) return
    val color = GalleryOverlayTokens.Content
    Canvas(modifier.fillMaxSize().testTag(AB_LOOP_MARKERS_TEST_TAG)) {
        val inset = trackInset.toPx()
        val trackWidth = (size.width - 2 * inset).coerceAtLeast(0f)
        val rtl = followLayoutDirection && layoutDirection == LayoutDirection.Rtl
        fun xAt(millis: Long): Float {
            val fraction = (millis.toFloat() / durationMillis.toFloat()).coerceIn(0f, 1f)
            return if (rtl) size.width - inset - fraction * trackWidth else inset + fraction * trackWidth
        }
        val inward = if (rtl) -1f else 1f
        val a = loop.startMillis?.let(::xAt)
        val b = loop.endMillis?.let(::xAt)
        if (a != null && b != null) {
            val left = minOf(a, b)
            drawRect(
                color = color.copy(alpha = 0.22f),
                topLeft = Offset(left, size.height / 2f - 2.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(kotlin.math.abs(b - a), 4.dp.toPx()),
            )
        }
        a?.let { drawBracket(it, inward, color) }
        b?.let { drawBracket(it, -inward, color) }
    }
}

private fun DrawScope.drawBracket(x: Float, inward: Float, color: androidx.compose.ui.graphics.Color) {
    val half = 9.dp.toPx()
    val stroke = 2.dp.toPx()
    val cy = size.height / 2f
    drawLine(color, Offset(x, cy - half), Offset(x, cy + half), strokeWidth = stroke)
    val tick = 5.dp.toPx() * inward
    drawLine(color, Offset(x, cy - half), Offset(x + tick, cy - half), strokeWidth = stroke)
    drawLine(color, Offset(x, cy + half), Offset(x + tick, cy + half), strokeWidth = stroke)
}
