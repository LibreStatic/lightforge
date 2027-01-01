package com.librestatic.lightforge.feature.videoeditor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons

private val ExportActionGap = 8.dp
private val ExportActionSidePadding = 12.dp

/** What a button needs besides its text: the padding, the icon and the space after it. */
private val ExportActionBesideExtra = ExportActionSidePadding * 2 + 18.dp + 8.dp

/**
 * The two ways out of an export, always side by side: stop it, or (the main one) leave it running. With large text or
 * long words the icons go above the labels, and as a last resort the labels shrink until no word is cut.
 */
@Composable
internal fun ExportActions(
    onCancel: () -> Unit,
    cancelTag: String,
    backgroundTag: String,
    modifier: Modifier = Modifier,
    onContinueInBackground: (() -> Unit)? = null,
) {
    val cancelLabel = stringResource(R.string.video_editor_cancel_export)
    val backgroundLabel = stringResource(R.string.video_export_background)
    val style = MaterialTheme.typography.labelLarge.copy(textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val room = maxWidth - ExportActionGap
        val fit = remember(room, cancelLabel, backgroundLabel, style, density, measurer) {
            fun width(text: String, scale: Float) = with(density) {
                measurer.measure(text, style.scaled(scale), softWrap = false, maxLines = 1).size.width.toDp().value + 1f
            }
            exportActionsFit(
                room = room.value,
                lines = listOf(cancelLabel, backgroundLabel).map { width(it, 1f) + ExportActionBesideExtra.value },
                words = { scale ->
                    listOf(cancelLabel, backgroundLabel).map { label ->
                        label.split(' ').maxOf { width(it, scale) } + ExportActionSidePadding.value * 2
                    }
                },
            )
        }
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(ExportActionGap, Alignment.End),
        ) {
            val padding = PaddingValues(horizontal = ExportActionSidePadding, vertical = 8.dp)
            val size = Modifier.fillMaxHeight().heightIn(min = 48.dp)
            // A tall button with round ends would crowd the last line of its label.
            val shape = if (fit.iconBeside) ButtonDefaults.shape else MaterialTheme.shapes.large
            // Outlined in the colour of the container's text, so it reads on any container.
            OutlinedButton(
                onClick = onCancel,
                modifier = (if (onContinueInBackground != null) size.width(fit.widths[0].dp) else size).testTag(cancelTag),
                shape = shape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current),
                border = BorderStroke(1.dp, LocalContentColor.current),
                contentPadding = padding,
            ) { ExportActionLabel(cancelLabel, GalleryIcons.Close, fit, style) }
            onContinueInBackground?.let { leave ->
                Button(
                    onClick = leave,
                    modifier = size.width(fit.widths[1].dp).testTag(backgroundTag),
                    shape = shape,
                    contentPadding = padding,
                ) { ExportActionLabel(backgroundLabel, GalleryIcons.PictureInPicture, fit, style) }
            }
        }
    }
}

@Composable
private fun ExportActionLabel(label: String, icon: ImageVector, fit: ExportActionsFit, style: TextStyle) {
    if (fit.iconBeside) {
        Icon(icon, contentDescription = null, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 8.dp), style = style, maxLines = 1)
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, Modifier.size(18.dp))
            Text(label, style = style.scaled(fit.textScale))
        }
    }
}

private fun TextStyle.scaled(scale: Float): TextStyle =
    if (scale == 1f) this else copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)

/** How the two buttons share a row; [widths] are in dp, in the order of the labels. */
internal data class ExportActionsFit(val iconBeside: Boolean, val textScale: Float, val widths: List<Float>)

/**
 * @param room the width both buttons share, in dp.
 * @param lines the width each button needs with its icon and its whole label in one line.
 * @param words the width each button needs for the longest word of its label, for a text scale.
 */
internal fun exportActionsFit(room: Float, lines: List<Float>, words: (Float) -> List<Float>): ExportActionsFit {
    if (lines.sum() <= room) return ExportActionsFit(true, 1f, shareWidth(room, lines))
    var scale = 1f
    while (scale > MinExportTextScale && words(scale).sum() > room) scale -= 0.05f
    return ExportActionsFit(false, scale, shareWidth(room, words(scale)))
}

/** Halves when both needs fit in one; otherwise each gets what it needs and an equal part of the rest. */
private fun shareWidth(room: Float, needs: List<Float>): List<Float> {
    val half = room / needs.size
    if (needs.all { it <= half }) return needs.map { half }
    val spare = (room - needs.sum()) / needs.size
    return needs.map { (it + spare).coerceAtLeast(0f) }
}

private const val MinExportTextScale = 0.5f
