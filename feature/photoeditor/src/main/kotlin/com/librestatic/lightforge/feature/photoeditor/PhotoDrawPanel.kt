package com.librestatic.lightforge.feature.photoeditor

import com.librestatic.lightforge.core.designsystem.sidewaysFade
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.EditorAdjustmentSlider
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.model.DrawBrush
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.model.DrawShapeKind
import com.librestatic.lightforge.core.model.RedactMode
import com.librestatic.lightforge.core.model.RedactRegion
import kotlin.math.roundToInt

/** A text layer being typed: [layerId] is null for a new one. */
private data class TextEdit(val layerId: String?, val initial: String)

/** The Draw tab's inspector: tool carousel, the selected layer, the layer list and the active tool's controls. */
@Composable
internal fun PhotoDrawControls(controller: PhotoDrawController) {
    val tool = controller.state.tool
    val layers = controller.layers
    val selected = controller.selected
    var textEdit by remember { mutableStateOf<TextEdit?>(null) }

    // A tool picked from the editor's search may sit past the right edge (the emoji one is last): bring it into view.
    val toolsState = rememberLazyListState()
    LaunchedEffect(tool) {
        val index = PhotoDrawTool.entries.indexOf(tool)
        if (index >= 0 && toolsState.layoutInfo.visibleItemsInfo.none { it.index == index }) toolsState.animateScrollToItem(index)
    }
    LazyRow(
        state = toolsState,
        horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        modifier = Modifier.sidewaysFade(toolsState).testTag("photo-draw-tools"),
    ) {
        items(PhotoDrawTool.entries) { entry ->
            PhotoToolTile(
                icon = entry.icon,
                label = stringResource(entry.labelRes),
                selected = entry == tool,
                onClick = { controller.selectTool(entry) },
                testTag = "photo-draw-tool-${entry.token}",
            )
        }
    }

    // What the tool adds goes right under it: below the layers it could be out of view, as if the tool did nothing.
    when (tool) {
        PhotoDrawTool.Text -> DrawActionRow(
            icon = GalleryIcons.TextFields,
            label = stringResource(R.string.photo_editor_draw_add_text),
            enabled = controller.frame != null && canAddLayer(layers),
            testTag = "photo-draw-add-text",
            onClick = { textEdit = TextEdit(null, "") },
        )
        PhotoDrawTool.Image -> DrawActionRow(
            icon = GalleryIcons.AddPhotoAlternate,
            label = stringResource(R.string.photo_editor_draw_choose_image),
            enabled = controller.frame != null && canAddLayer(layers) && controller.pickImage != null,
            testTag = "photo-draw-choose-image",
            onClick = {
                controller.pickImage?.invoke { picked ->
                    val frame = controller.frame ?: return@invoke
                    imageLayer(picked.uri, picked.width, picked.height, cascadedCenter(controller.center(), controller.layers), frame.sourceWidth, frame.sourceHeight)
                        ?.let(controller::add)
                }
            },
        )
        PhotoDrawTool.Emoji -> DrawEmojiStickers { emoji ->
            if (controller.frame != null) controller.add(stickerLayer(emoji, cascadedCenter(controller.center(), controller.layers)))
        }
        else -> Unit
    }

    DrawLayerRow(controller, layers, selected, onEditText = { layer -> textEdit = TextEdit(layer.id, layer.text) })

    val style = controller.shownStyle
    val colorTarget = tool.hasColor || selected is DrawLayer.Stroke || selected is DrawLayer.Shape || selected is DrawLayer.Text
    if (colorTarget) {
        DrawColorRow(style.colorArgb) { controller.updateStyle(style.copy(colorArgb = it), final = true) }
    }
    val widthTarget = tool.hasStrokeWidth || selected is DrawLayer.Stroke || selected is DrawLayer.Shape ||
        (selected as? DrawLayer.Redact)?.region is RedactRegion.Brush
    val opacityTarget = tool.hasOpacity || selected is DrawLayer.Stroke || selected is DrawLayer.Shape || selected is DrawLayer.Image
    val widthSlider: @Composable (Modifier) -> Unit = { sliderModifier ->
        EditorAdjustmentSlider(
            modifier = sliderModifier,
            label = stringResource(R.string.photo_editor_draw_width),
            value = style.strokeWidth.coerceIn(DrawStrokeWidthRange),
            onValueChange = { controller.updateStyle(style.copy(strokeWidth = it), final = false) },
            onValueChangeFinished = controller::commitPreview,
            valueRange = DrawStrokeWidthRange,
            neutral = tool.defaultStrokeWidth(),
            displayValue = { "${(it * 1000).roundToInt()}" },
            testTag = "photo-draw-width",
        )
    }
    val opacitySlider: @Composable (Modifier) -> Unit = { sliderModifier ->
        EditorAdjustmentSlider(
            modifier = sliderModifier,
            label = stringResource(R.string.photo_editor_draw_opacity),
            value = style.opacity,
            onValueChange = { controller.updateStyle(style.copy(opacity = it), final = false) },
            onValueChangeFinished = controller::commitPreview,
            valueRange = 0.1f..1f,
            neutral = 1f,
            displayValue = { "${(it * 100).roundToInt()}%" },
            testTag = "photo-draw-opacity",
        )
    }
    if (widthTarget && opacityTarget) {
        BoxWithConstraints {
            // Side by side when each keeps a usable length at the current text size.
            if (maxWidth / LocalDensity.current.fontScale >= 300.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Lg)) {
                    widthSlider(Modifier.weight(1f))
                    opacitySlider(Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md)) {
                    widthSlider(Modifier)
                    opacitySlider(Modifier)
                }
            }
        }
    } else {
        if (widthTarget) widthSlider(Modifier)
        if (opacityTarget) opacitySlider(Modifier)
    }
    if (tool.isRedact || selected is DrawLayer.Redact) {
        EditorAdjustmentSlider(
            label = stringResource(R.string.photo_editor_draw_intensity),
            value = style.intensity,
            onValueChange = { controller.updateStyle(style.copy(intensity = it), final = false) },
            onValueChangeFinished = controller::commitPreview,
            valueRange = 0f..1f,
            neutral = 0.55f,
            displayValue = { "${(it * 100).roundToInt()}%" },
            testTag = "photo-draw-intensity",
        )
    }
    if (tool.isRegion) {
        Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.photo_editor_draw_region_shape), style = MaterialTheme.typography.labelLarge)
            FilterChip(
                selected = !style.regionOval,
                onClick = { controller.updateStyle(style.copy(regionOval = false), final = true) },
                label = { Text(stringResource(R.string.photo_editor_draw_rectangle)) },
                modifier = Modifier.testTag("photo-draw-region-rectangle"),
            )
            FilterChip(
                selected = style.regionOval,
                onClick = { controller.updateStyle(style.copy(regionOval = true), final = true) },
                label = { Text(stringResource(R.string.photo_editor_draw_oval)) },
                modifier = Modifier.testTag("photo-draw-region-oval"),
            )
        }
    }
    if (tool.canFill || (selected as? DrawLayer.Shape)?.kind.let { it == DrawShapeKind.Rectangle || it == DrawShapeKind.Oval }) {
        FilterChip(
            selected = style.filled,
            onClick = { controller.updateStyle(style.copy(filled = !style.filled), final = true) },
            label = { Text(stringResource(R.string.photo_editor_draw_filled)) },
            modifier = Modifier.testTag("photo-draw-filled"),
        )
    }
    val hint = when (tool.gesture) {
        PhotoDrawGesture.Erase -> R.string.photo_editor_draw_eraser_hint
        PhotoDrawGesture.Place -> if (selected == null && layers.isNotEmpty()) R.string.photo_editor_draw_select_hint else null
        else -> if (selected != null) R.string.photo_editor_draw_selected_hint else null
    }
    hint?.let {
        Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    textEdit?.let { edit ->
        DrawTextDialog(
            initial = edit.initial,
            onDismiss = { textEdit = null },
            onConfirm = { text ->
                textEdit = null
                val existing = layers.firstOrNull { it.id == edit.layerId } as? DrawLayer.Text
                when {
                    existing == null -> textLayer(text, controller.state.style, cascadedCenter(controller.center(), controller.layers))?.let(controller::add)
                    text.isBlank() -> controller.deleteSelected()
                    else -> controller.commit(layers.replacing(existing.copy(text = text.trim('\n', ' ').take(DrawLayer.MaxTextLength))))
                }
            },
        )
    }
}

@Composable
internal fun DrawActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, testTag: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag(testTag)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, Modifier.padding(start = GallerySpacing.Sm))
    }
}

/** The layer list (scrolls sideways) and, for the selected layer, its edit and delete actions. */
@Composable
private fun DrawLayerRow(
    controller: PhotoDrawController,
    layers: List<DrawLayer>,
    selected: DrawLayer?,
    onEditText: (DrawLayer.Text) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (layers.isEmpty()) {
            // A small tonal plate so the empty layer list reads as a placeholder, not a stray label.
            Surface(
                modifier = Modifier.padding(end = GallerySpacing.Sm).size(32.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(GalleryIcons.Layers, contentDescription = null, modifier = Modifier.size(18.dp)) }
            }
        }
        if (layers.isEmpty()) {
            Text(
                stringResource(R.string.photo_editor_draw_no_layers),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        } else {
            val layersState = rememberLazyListState()
            LazyRow(
                state = layersState,
                horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).sidewaysFade(layersState).testTag("photo-draw-layers"),
            ) {
                item { Text(stringResource(R.string.photo_editor_draw_layers, layers.size), style = MaterialTheme.typography.labelLarge) }
                // Topmost first, like the layer list of any editor.
                items(layers.asReversed(), key = { it.id }) { layer ->
                    FilterChip(
                        selected = layer.id == selected?.id,
                        onClick = { controller.select(if (layer.id == selected?.id) null else layer.id) },
                        label = { Text(layerLabel(layer), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp)) },
                        leadingIcon = { Icon(layerIcon(layer), contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("photo-draw-layer-${layer.id}"),
                    )
                }
            }
        }
        if (selected is DrawLayer.Text) {
            IconButton(onClick = { onEditText(selected) }, modifier = Modifier.testTag("photo-draw-edit-text")) {
                Icon(GalleryIcons.Edit, contentDescription = stringResource(R.string.photo_editor_draw_edit_text))
            }
        }
        if (selected != null) {
            IconButton(onClick = controller::deleteSelected, modifier = Modifier.testTag("photo-draw-delete-selected")) {
                Icon(GalleryIcons.Trash, contentDescription = stringResource(R.string.photo_editor_draw_delete_layer))
            }
        }
        // Its place is for the selected layer's own actions while there is one.
        if (layers.isNotEmpty() && selected == null) {
            TextButton(
                onClick = {
                    controller.select(null)
                    controller.commit(emptyList())
                },
                modifier = Modifier.testTag("photo-draw-clear-all"),
            ) { Text(stringResource(R.string.photo_editor_draw_clear_all)) }
        }
    }
}

@Composable
private fun layerLabel(layer: DrawLayer): String = when (layer) {
    is DrawLayer.Stroke -> stringResource(
        if (layer.brush == DrawBrush.Highlighter) R.string.photo_editor_draw_highlighter else R.string.photo_editor_draw_pen,
    )
    is DrawLayer.Shape -> stringResource(
        when (layer.kind) {
            DrawShapeKind.Line -> R.string.photo_editor_draw_line
            DrawShapeKind.Arrow -> R.string.photo_editor_draw_arrow
            DrawShapeKind.Rectangle -> R.string.photo_editor_draw_rectangle
            DrawShapeKind.Oval -> R.string.photo_editor_draw_oval
        },
    )
    is DrawLayer.Redact -> stringResource(
        if (layer.mode == RedactMode.Blur) R.string.photo_editor_draw_blur_region else R.string.photo_editor_draw_pixelate_region,
    )
    is DrawLayer.Image -> stringResource(R.string.photo_editor_draw_image)
    is DrawLayer.Text -> layer.text.lineSequence().first()
    is DrawLayer.Sticker -> layer.emoji
}

private fun layerIcon(layer: DrawLayer) = when (layer) {
    is DrawLayer.Stroke -> if (layer.brush == DrawBrush.Highlighter) PhotoDrawTool.Highlighter.icon else PhotoDrawTool.Pen.icon
    is DrawLayer.Shape -> when (layer.kind) {
        DrawShapeKind.Line -> PhotoDrawTool.Line.icon
        DrawShapeKind.Arrow -> PhotoDrawTool.Arrow.icon
        DrawShapeKind.Rectangle -> PhotoDrawTool.Rectangle.icon
        DrawShapeKind.Oval -> PhotoDrawTool.Oval.icon
    }
    is DrawLayer.Redact -> if (layer.mode == RedactMode.Blur) PhotoDrawTool.BlurRegion.icon else PhotoDrawTool.PixelateRegion.icon
    is DrawLayer.Image -> PhotoDrawTool.Image.icon
    is DrawLayer.Text -> PhotoDrawTool.Text.icon
    is DrawLayer.Sticker -> PhotoDrawTool.Emoji.icon
}

@Composable
private fun DrawColorRow(selectedArgb: Int, onSelect: (Int) -> Unit) {
    val colorsState = rememberLazyListState()
    LazyRow(state = colorsState, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm), modifier = Modifier.sidewaysFade(colorsState).testTag("photo-draw-colors")) {
        items(PhotoDrawPalette.size) { index ->
            val argb = PhotoDrawPalette[index]
            val color = Color(argb)
            val chosen = argb == selectedArgb
            val description = stringResource(R.string.photo_editor_draw_color_swatch, index + 1)
            Box(
                Modifier
                    .size(40.dp)
                    .background(color, CircleShape)
                    .border(
                        if (chosen) 3.dp else 1.dp,
                        if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    )
                    .selectable(selected = chosen, role = Role.RadioButton, onClick = { onSelect(argb) })
                    .semantics { contentDescription = description }
                    .testTag("photo-draw-color-$index"),
                contentAlignment = Alignment.Center,
            ) {
                if (chosen) {
                    // The check sits on the swatch's own colour, so its tint follows that colour's luminance.
                    Icon(
                        GalleryIcons.Check,
                        contentDescription = null,
                        tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawTextDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.photo_editor_draw_text)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(DrawLayer.MaxTextLength) },
                placeholder = { Text(stringResource(R.string.photo_editor_draw_text_placeholder)) },
                minLines = 1,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth().testTag("photo-draw-text-field"),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, modifier = Modifier.testTag("photo-draw-text-confirm")) {
                Text(stringResource(R.string.photo_editor_draw_text_done))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.photo_editor_cancel)) }
        },
    )
}
