package com.librestatic.lightforge.feature.photoeditor

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.editing.image.ContentResolverDrawBitmapLoader
import com.librestatic.lightforge.core.editing.image.DrawBitmapLoader
import com.librestatic.lightforge.core.editing.image.DrawGeometry
import com.librestatic.lightforge.core.editing.image.DrawLayerRasterizer
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.model.DrawPoint
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** A picture chosen for an image layer, with its pixel size (the layer keeps the aspect ratio). */
data class PhotoDrawImage(val uri: String, val width: Int, val height: Int)

/**
 * Holds what the Draw tab edits between the preview, the overlay and the panel. The layers themselves live in the
 * host's edit history: [committed] mirrors the recipe, [preview] shows a gesture in flight, and every finished gesture
 * hands the whole list to [applyLayers] (one undo step).
 */
@Stable
internal class PhotoDrawController(
    private val committedLayers: () -> List<DrawLayer>,
    private val applyLayers: (List<DrawLayer>) -> Unit,
) {
    var state by mutableStateOf(PhotoDrawState())
        private set

    /** Layers of the gesture or slider drag in flight; null when the recipe's own layers are shown. */
    var preview by mutableStateOf<List<DrawLayer>?>(null)

    /** Maps the screen to the source; null until the original preview (and so the source size) is known. */
    var frame: PhotoDrawFrame? = null

    /** Opens the host's image picker and reports the chosen picture; null when the host has none. */
    var pickImage: (((PhotoDrawImage) -> Unit) -> Unit)? = null

    val committed: List<DrawLayer> get() = committedLayers()
    val layers: List<DrawLayer> get() = preview ?: committed
    val selected: DrawLayer? get() = state.selectedIn(layers)

    /** The style the panel shows: the selection's own while a layer is selected, else the tool's. */
    val shownStyle: PhotoDrawStyle get() = selected?.let { styleOf(it, state.style) } ?: state.style

    fun selectTool(tool: PhotoDrawTool) { state = state.withTool(tool) }

    fun select(id: String?) { state = state.copy(selectedId = id) }

    /** A style edit; it restyles the selected layer too, and [final] (slider released, swatch tapped) commits it. */
    fun updateStyle(style: PhotoDrawStyle, final: Boolean) {
        state = state.copy(style = style)
        selected?.let { preview = layers.replacing(restyle(it, style)) }
        if (final) commitPreview()
    }

    fun commit(next: List<DrawLayer>) {
        preview = next
        applyLayers(next)
    }

    fun commitPreview() {
        val next = preview ?: return
        if (next == committed) preview = null else commit(next)
    }

    fun cancelPreview() { preview = null }

    /** Adds [layer] on top and selects it, unless the recipe is full. */
    fun add(layer: DrawLayer) {
        if (!canAddLayer(layers)) return
        select(layer.id)
        commit(layers + layer)
    }

    fun deleteSelected() {
        val layer = selected ?: return
        select(null)
        commit(layers.filterNot { it.id == layer.id })
    }

    /** The middle of the visible image in layer coordinates. */
    fun center(): DrawPoint {
        val current = frame ?: return DrawPoint(0.5f, 0.5f)
        val source = current.toSource(Offset(0.5f, 0.5f)) ?: return DrawPoint(0.5f, 0.5f)
        return drawPointOf(source, current.sourceWidth, current.sourceHeight)
    }
}

/** Geometry of [original] source pixels and [recipeGeometry] operations, drawn at the size of a preview bitmap. */
internal fun previewDrawGeometry(source: DrawGeometry, previewWidth: Int, previewHeight: Int): DrawGeometry {
    val matrix = Matrix(source.sourceToOutput)
    matrix.postScale(previewWidth.toFloat() / source.outputWidth, previewHeight.toFloat() / source.outputHeight)
    return DrawGeometry(source.sourceWidth, source.sourceHeight, previewWidth, previewHeight, matrix)
}

internal fun drawFrameOf(geometry: DrawGeometry): PhotoDrawFrame {
    val values = FloatArray(9)
    geometry.sourceToOutput.getValues(values)
    return PhotoDrawFrame(
        geometry.sourceWidth.toFloat(), geometry.sourceHeight.toFloat(),
        geometry.outputWidth.toFloat(), geometry.outputHeight.toFloat(), values,
    )
}

/** Keeps decoded image layers while the user drags them, so a drag does not decode the file on every frame. */
private class CachingDrawBitmapLoader(private val delegate: DrawBitmapLoader) : DrawBitmapLoader {
    private val cache = LruCache<String, Bitmap>(6)

    override fun load(uri: String, maxWidth: Int, maxHeight: Int): Bitmap? {
        val key = "$uri@${maxWidth / 64}x${maxHeight / 64}"
        cache.get(key)?.takeUnless { it.isRecycled }?.let { return it }
        return delegate.load(uri, maxWidth, maxHeight)?.also { cache.put(key, it) }
    }
}

/**
 * [base] with [layers] drawn over it by the same rasterizer the export uses, so the preview matches the saved file.
 * The work runs off the main thread; the previous result stays on screen until the next one is ready.
 */
@Composable
internal fun rememberDrawnPreview(base: Bitmap?, layers: List<DrawLayer>, geometry: DrawGeometry?, enabled: Boolean): Bitmap? {
    val context = LocalContext.current
    val loader = remember(context) { CachingDrawBitmapLoader(ContentResolverDrawBitmapLoader(context.contentResolver)) }
    if (base == null || !enabled || layers.isEmpty() || geometry == null) return base
    val request = rememberUpdatedState(Triple(base, layers, geometry))
    // A stroke in flight changes the layers faster than they rasterize. Each render runs to the end and the requests
    // that arrive meanwhile collapse into the newest one, so the stroke shows while the finger is still moving.
    val drawn by produceState<Bitmap?>(null) {
        snapshotFlow { request.value }.conflate().collect { (frame, frameLayers, frameGeometry) ->
            value = withContext(Dispatchers.Default) {
                runCatching {
                    val target = frame.copy(Bitmap.Config.ARGB_8888, true) ?: return@runCatching null
                    DrawLayerRasterizer.draw(
                        target, frameLayers, previewDrawGeometry(frameGeometry, frame.width, frame.height), imageLoader = loader,
                    )
                    target
                }.getOrNull()
            }
        }
    }
    return drawn ?: base
}

private sealed interface DrawMode {
    data class Handle(val layer: DrawLayer, val box: DrawBox) : DrawMode
    data class Delete(val layer: DrawLayer) : DrawMode
    data class Move(val layer: DrawLayer) : DrawMode
    data object Paint : DrawMode
    data object Idle : DrawMode
}

/** Touch handling and selection chrome of the Draw tab, laid over the preview inside the zoom layer. */
@Composable
internal fun PhotoDrawOverlay(controller: PhotoDrawController, bitmapSize: IntSize, modifier: Modifier = Modifier) {
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val bounds = fittedImageBounds(containerSize, bitmapSize)
    val frame = controller.frame
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val handleRadius = with(density) { 20.dp.toPx() }
    val outline = MaterialTheme.colorScheme.primary
    val halo = MaterialTheme.colorScheme.surface
    val selected = controller.selected
    val deleteDescription = stringResource(R.string.photo_editor_draw_delete_layer)
    val transformDescription = stringResource(R.string.photo_editor_draw_transform_handle)
    val overlayDescription = stringResource(R.string.photo_editor_draw_overlay_description)

    fun screenOf(source: Offset): Offset {
        val fraction = frame?.toFraction(source) ?: return Offset.Zero
        return Offset(bounds.left + fraction.x * bounds.width, bounds.top + fraction.y * bounds.height)
    }

    Box(
        modifier
            .onSizeChanged { containerSize = it }
            .semantics { contentDescription = overlayDescription }
            .pointerInput(frame, bounds) {
                if (frame == null || bounds.isEmpty) return@pointerInput
                val width = frame.sourceWidth
                val height = frame.sourceHeight
                fun sourceAt(position: Offset): Offset? =
                    imagePointAt(position, bounds)?.let { frame.toSource(Offset(it.x, it.y)) }
                // Source pixels under one screen pixel, so tolerances in dp stay the same size on screen.
                val sourcePerScreen = run {
                    val a = frame.toSource(Offset(0.5f, 0.5f)) ?: return@run 1f
                    val b = frame.toSource(Offset(0.5f + 1f / bounds.width, 0.5f)) ?: return@run 1f
                    hypot(b.x - a.x, b.y - a.y).takeIf { it > 0f } ?: 1f
                }
                val slop = touchSlop * sourcePerScreen
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = sourceAt(down.position) ?: return@awaitEachGesture
                    val layers0 = controller.committed
                    val tool = controller.state.tool
                    val style = controller.state.style
                    val selection = controller.state.selectedIn(layers0)
                    var mode: DrawMode = DrawMode.Idle
                    if (selection != null) {
                        val box = layerBox(selection, width, height)
                        val corners = box.corners().map(::screenOf)
                        mode = when {
                            (corners[2] - down.position).getDistance() <= handleRadius -> DrawMode.Handle(selection, box)
                            (corners[0] - down.position).getDistance() <= handleRadius -> DrawMode.Delete(selection)
                            hitsLayer(selection, start, width, height, slop) -> DrawMode.Move(selection)
                            else -> DrawMode.Idle
                        }
                    }
                    if (mode == DrawMode.Idle) {
                        mode = if (tool.gesture == PhotoDrawGesture.Place) {
                            topLayerAt(layers0, start, width, height, slop)?.let { hit ->
                                controller.select(hit.id)
                                DrawMode.Move(hit)
                            } ?: DrawMode.Idle
                        } else DrawMode.Paint
                    }
                    down.consume()
                    var points = listOf(drawPointOf(start, width, height))
                    var moved = false
                    var cancelled = false
                    var last = down.position
                    do {
                        val event = awaitPointerEvent()
                        // A second finger or a change the zoom layer took makes this a pinch or pan: drop the gesture.
                        if (event.changes.count { it.pressed } >= 2 || event.changes.any { it.isConsumed }) {
                            controller.cancelPreview()
                            cancelled = true
                            do { val rest = awaitPointerEvent() } while (rest.changes.any { it.pressed })
                            break
                        }
                        event.changes.forEach { change ->
                            if (!change.pressed) return@forEach
                            last = change.position
                            if (!moved && (last - down.position).getDistance() > touchSlop) moved = true
                            val current = sourceAt(last)
                            if (moved && current != null) {
                                val point = drawPointOf(current, width, height)
                                when (val active = mode) {
                                    is DrawMode.Move -> controller.preview = layers0.replacing(
                                        active.layer.moved((current.x - start.x) / width, (current.y - start.y) / height),
                                    )
                                    is DrawMode.Handle -> controller.preview = layers0.replacing(
                                        active.layer.dragHandle(active.box.center, active.box.corners()[2], current),
                                    )
                                    DrawMode.Paint -> when (tool.gesture) {
                                        PhotoDrawGesture.Freehand -> {
                                            points = appendDrawPoint(points, point, width, height, 0.002f * minOf(width, height))
                                            freehandLayer(tool, points, style)?.let { controller.preview = layers0 + it }
                                        }
                                        PhotoDrawGesture.Drag -> dragLayer(tool, points.first(), point, style, width, height)
                                            ?.let { controller.preview = layers0 + it } ?: controller.cancelPreview()
                                        PhotoDrawGesture.Erase -> {
                                            points = appendDrawPoint(points, point, width, height, 0.002f * minOf(width, height))
                                            val gone = layersTouchedByPath(layers0, points, width, height, 2f * slop)
                                            controller.preview = layers0.filterNot { it.id in gone }
                                        }
                                        PhotoDrawGesture.Place -> Unit
                                    }
                                    else -> Unit
                                }
                            }
                            change.consume()
                        }
                    } while (event.changes.any { it.pressed })
                    if (cancelled) return@awaitEachGesture
                    when (val active = mode) {
                        is DrawMode.Delete -> if (!moved && (screenOf(layerBox(active.layer, width, height).corners()[0]) - last).getDistance() <= handleRadius * 1.5f) {
                            controller.select(null)
                            controller.commit(layers0.filterNot { it.id == active.layer.id })
                        }
                        is DrawMode.Move, is DrawMode.Handle -> if (moved) controller.commitPreview() else controller.cancelPreview()
                        DrawMode.Paint -> if (moved) {
                            if (controller.preview != null && controller.preview != layers0) {
                                controller.select(null)
                                controller.commitPreview()
                            } else controller.cancelPreview()
                        } else {
                            controller.cancelPreview()
                            val hit = topLayerAt(layers0, start, width, height, slop)
                            when {
                                tool == PhotoDrawTool.Eraser -> hit?.let { layer ->
                                    controller.select(null)
                                    controller.commit(layers0.filterNot { it.id == layer.id })
                                }
                                hit != null -> controller.select(hit.id)
                                tool.gesture == PhotoDrawGesture.Freehand && canAddLayer(layers0) -> {
                                    // A tap with a brush leaves a dot.
                                    freehandLayer(tool, points, style)?.let {
                                        controller.select(null)
                                        controller.commit(layers0 + it)
                                    }
                                }
                                else -> controller.select(null)
                            }
                        }
                        DrawMode.Idle -> {
                            controller.cancelPreview()
                            controller.select(null)
                        }
                    }
                }
            },
    ) {
        if (frame != null && !bounds.isEmpty && selected != null) {
            val corners = layerBox(selected, frame.sourceWidth, frame.sourceHeight).corners().map(::screenOf)
            Canvas(Modifier.fillMaxSize()) {
                val path = Path().apply {
                    moveTo(corners[0].x, corners[0].y)
                    corners.drop(1).forEach { lineTo(it.x, it.y) }
                    close()
                }
                drawPath(path, halo, style = Stroke(width = 4.dp.toPx()))
                drawPath(path, outline, style = Stroke(width = 2.dp.toPx()))
            }
            DrawHandle(corners[0], GalleryIcons.Close, deleteDescription, "photo-draw-handle-delete")
            DrawHandle(corners[2], GalleryIcons.RotateRight, transformDescription, "photo-draw-handle-transform")
        }
    }
}

@Composable
private fun DrawHandle(center: Offset, icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tag: String) {
    val size = 32.dp
    val half = with(LocalDensity.current) { (size / 2).roundToPx() }
    Box(
        Modifier
            .offset { IntOffset(center.x.roundToInt() - half, center.y.roundToInt() - half) }
            .size(size)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
    }
}
