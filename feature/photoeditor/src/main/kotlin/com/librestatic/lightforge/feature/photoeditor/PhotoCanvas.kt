package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.FLING_TIME_CONSTANT_SECONDS
import com.librestatic.lightforge.core.designsystem.MEDIA_EDITOR_DOUBLE_TAP_ZOOM
import com.librestatic.lightforge.core.designsystem.MEDIA_EDITOR_MAX_ZOOM
import com.librestatic.lightforge.core.designsystem.mediaEditorCoverScale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** How far the photo can be made smaller than fitted. */
internal const val PhotoCanvasMinZoom = 0.5f

/** Where the photo is drawn: [scale] over its fitted size, [offset] of its centre from the fitted position. */
internal data class CanvasTransform(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    companion object {
        val Identity = CanvasTransform()
    }
}

/**
 * The full-screen canvas in pixels. The photo of [content] size is fitted in the middle of [viewport], the part of
 * the [stage] the controls leave free; zooming and panning use the whole stage.
 */
internal data class CanvasLayout(val stage: Size = Size.Zero, val viewport: Rect = Rect.Zero, val content: Size = Size.Zero) {
    val coverScale: Float get() = mediaEditorCoverScale(content, stage)

    /** The same ceiling whether the photo fits or fills the screen. */
    val maxScale: Float get() = MEDIA_EDITOR_MAX_ZOOM * coverScale

    /** The position of each mode: fitted in the viewport, or covering the whole stage. */
    fun rest(fill: Boolean): CanvasTransform =
        if (fill) CanvasTransform(coverScale, stageCenter - viewport.center) else CanvasTransform.Identity

    private val stageCenter: Offset get() = Offset(stage.width / 2f, stage.height / 2f)

    /**
     * Allowed offsets at [scale]. [free]: any point of the photo, corners included, can be brought to the middle of
     * the screen, leaving empty space around it. Otherwise the photo stops when its edge reaches the viewport's edge.
     * The rest position of either mode is always allowed.
     */
    fun panRange(scale: Float, free: Boolean): Rect {
        val halfWidth = content.width * scale / 2f
        val halfHeight = content.height * scale / 2f
        val toCenter = stageCenter - viewport.center
        val range = if (free) {
            Rect(toCenter.x - halfWidth, toCenter.y - halfHeight, toCenter.x + halfWidth, toCenter.y + halfHeight)
        } else {
            val x = max(0f, halfWidth - viewport.width / 2f)
            val y = max(0f, halfHeight - viewport.height / 2f)
            Rect(-x, -y, x, y)
        }
        // Filling is only a rest position from its own scale on, so it does not loosen the limits below it.
        val fill = if (free || scale >= coverScale) toCenter else Offset.Zero
        return Rect(
            min(range.left, min(0f, fill.x)), min(range.top, min(0f, fill.y)),
            max(range.right, max(0f, fill.x)), max(range.bottom, max(0f, fill.y)),
        )
    }

    fun clamp(transform: CanvasTransform, free: Boolean): CanvasTransform {
        val scale = transform.scale.coerceIn(if (free) PhotoCanvasMinZoom else 1f, max(1f, maxScale))
        val range = panRange(scale, free)
        return CanvasTransform(
            scale,
            Offset(transform.offset.x.coerceIn(range.left, range.right), transform.offset.y.coerceIn(range.top, range.bottom)),
        )
    }

    /** One gesture frame: zooms by [factor] around [centroid] (stage pixels), then pans. */
    fun gesture(from: CanvasTransform, centroid: Offset, pan: Offset, factor: Float, free: Boolean): CanvasTransform {
        val scale = (from.scale * factor).coerceIn(if (free) PhotoCanvasMinZoom else 1f, max(1f, maxScale))
        val focus = (centroid - viewport.center - from.offset) * (1f - scale / from.scale)
        return clamp(CanvasTransform(scale, from.offset + pan + focus), free)
    }

    /** Where [transform] puts the photo, in stage pixels. */
    fun photoBounds(transform: CanvasTransform): Rect = Rect(
        viewport.center + transform.offset - Offset(content.width, content.height) * (transform.scale / 2f),
        content * transform.scale,
    )

    /** [transform], made for the [old] layout, keeping the photo where it was on the screen in this one. */
    fun rebase(transform: CanvasTransform, old: CanvasLayout): CanvasTransform {
        if (old.content.width <= 0f || content.width <= 0f) return transform
        return CanvasTransform(
            transform.scale * old.content.width / content.width,
            transform.offset + old.viewport.center - viewport.center,
        )
    }
}

/**
 * Zoom and position of the photo. While nobody has moved it, it rests at the position of the current mode and follows
 * the layout. Resetting, or choosing a mode, always goes back to that position.
 */
@Stable
internal class PhotoCanvasState(private val scope: CoroutineScope, initial: CanvasTransform? = null) {
    var layout by mutableStateOf(CanvasLayout())
        private set
    var fill by mutableStateOf(false)
        private set
    private var moved by mutableStateOf(initial)
    private var locked by mutableStateOf(false)
    private var job: Job? = null

    val transform: CanvasTransform get() = if (locked) CanvasTransform.Identity else moved ?: layout.rest(fill)
    val isAtRest: Boolean get() = moved == null

    /** The zoom as people read it: 1 at the current mode's own position. */
    val relativeScale: Float get() = transform.scale / layout.rest(fill).scale

    /** One finger can move the photo once some of it is away from its fitted place. */
    val canPan: Boolean get() = transform.scale > 1.01f || transform.offset.getDistance() > 1f

    /** Takes the current sizes and mode; [lock] pins the photo to its fitted place (the crop tool). */
    fun update(layout: CanvasLayout, fill: Boolean, lock: Boolean) {
        if (lock) {
            stop()
            if (moved != null) moved = null
        }
        if (locked != lock) locked = lock
        if (this.fill != fill) this.fill = fill
        val old = this.layout
        if (old != layout) {
            // While the photo is on its way to rest the animation already aims at the new place.
            if (job?.isActive != true) moved?.let { moved = layout.rebase(it, old) }
            this.layout = layout
        }
    }

    /** Switches to a mode and goes to its position, also when the photo was zoomed or moved. */
    fun show(fill: Boolean) {
        val from = transform
        this.fill = fill
        animate(from) { layout.rest(fill) }
    }

    /** Back to the current mode's position. */
    fun reset() = show(fill)

    /** Slides a photo that is past its edges back to them. */
    fun bringInside() {
        val from = moved ?: return
        if (layout.clamp(from, free = false) != from) animate(from, toRest = false) { layout.clamp(from, free = false) }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun gesture(centroid: Offset, pan: Offset, factor: Float, free: Boolean) {
        stop()
        moved = layout.gesture(transform, centroid, pan, factor, free)
    }

    fun doubleTap(position: Offset, free: Boolean) {
        if (!isAtRest) return reset()
        val rest = layout.rest(fill)
        val target = layout.gesture(rest, position, Offset.Zero, MEDIA_EDITOR_DOUBLE_TAP_ZOOM, free)
        animate(rest, toRest = false) { target }
    }

    /** The fingers left: settle when the photo is all but at rest, else glide on. */
    fun release(velocity: Offset, free: Boolean, snapDistance: Float, minimumFling: Float) {
        val current = moved ?: return
        val rest = layout.rest(fill)
        if (abs(current.scale / rest.scale - 1f) < 0.03f && (current.offset - rest.offset).getDistance() < snapDistance) return reset()
        if (abs(velocity.x) < minimumFling && abs(velocity.y) < minimumFling) return
        stop()
        job = scope.launch {
            AnimationState(Offset.VectorConverter, current.offset, velocity).animateDecay(FlingDecay) {
                val next = layout.clamp(current.copy(offset = value), free)
                moved = next
                if (next.offset.x != value.x && next.offset.y != value.y) cancelAnimation()
            }
        }
    }

    private fun animate(from: CanvasTransform, toRest: Boolean = true, target: () -> CanvasTransform) {
        stop()
        moved = from
        job = scope.launch {
            animate(0f, 1f, animationSpec = tween(290, easing = FastOutSlowInEasing)) { progress, _ ->
                val to = target()
                moved = CanvasTransform(from.scale + (to.scale - from.scale) * progress, lerp(from.offset, to.offset, progress))
            }
            if (toRest) moved = null
        }
    }

    private companion object {
        /** The same glide as the viewer's; 4.2 is the base friction of Compose's exponential decay. */
        val FlingDecay = exponentialDecay<Offset>(frictionMultiplier = 1f / (4.2f * FLING_TIME_CONSTANT_SECONDS))
    }
}

/** A change in any of [keys] starts over at rest. */
@Composable
internal fun rememberPhotoCanvasState(vararg keys: Any?, initial: CanvasTransform? = null): PhotoCanvasState {
    val scope = rememberCoroutineScope()
    return remember(scope, *keys) { PhotoCanvasState(scope, initial) }
}

/** Draws this element, laid out in the canvas' viewport, where [state] puts the photo. */
internal fun Modifier.photoCanvasLayer(state: PhotoCanvasState): Modifier = graphicsLayer {
    val transform = state.transform
    scaleX = transform.scale
    scaleY = transform.scale
    translationX = transform.offset.x
    translationY = transform.offset.y
}

/**
 * Pinch, pan and double tap for the whole stage. A transform is consumed in the initial pass, so the tool overlays
 * inside the photo see it as taken and drop what the first finger had started.
 */
internal fun Modifier.photoCanvasGestures(
    state: PhotoCanvasState,
    enabled: Boolean,
    singleFingerPan: Boolean,
    doubleTapZoom: Boolean,
    free: Boolean,
): Modifier = pointerInput(state, enabled, singleFingerPan, doubleTapZoom, free) {
    if (enabled) detectCanvasGestures(state, singleFingerPan, doubleTapZoom, free)
}

private suspend fun PointerInputScope.detectCanvasGestures(
    state: PhotoCanvasState,
    singleFingerPan: Boolean,
    doubleTapZoom: Boolean,
    free: Boolean,
) {
    var lastTapTime = 0L
    var lastTapPosition = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var transforming = false
        var maxPointers = 1
        var pendingPan = Offset.Zero
        var trackedPointerId: PointerId? = null
        var wandered = false
        var lastUptime = down.uptimeMillis
        val velocityTracker = VelocityTracker()
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            // One stable pointer feeds the velocity, so a lifting finger cannot fake a spike.
            if (trackedPointerId == null) trackedPointerId = event.changes.firstOrNull { it.pressed }?.id
            event.changes.firstOrNull { it.id == trackedPointerId }?.let(velocityTracker::addPointerInputChange)
            val pressed = event.changes.count { it.pressed }
            maxPointers = max(maxPointers, pressed)
            event.changes.firstOrNull()?.let { lastUptime = it.uptimeMillis }
            var pan = event.calculatePan()
            if (!transforming) {
                if (pressed >= 2) {
                    transforming = true
                } else if (pressed == 1 && maxPointers == 1) {
                    if ((event.changes.first().position - down.position).getDistance() > viewConfiguration.touchSlop) wandered = true
                    if (singleFingerPan && state.canPan) {
                        pendingPan += pan
                        if (pendingPan.getDistance() > viewConfiguration.touchSlop) {
                            transforming = true
                            pan = pendingPan
                        }
                    }
                }
                if (transforming) state.stop()
            }
            if (transforming) {
                val factor = event.calculateZoom()
                if (factor != 1f || pan != Offset.Zero) state.gesture(event.calculateCentroid(), pan, factor, free)
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })

        if (transforming) {
            val velocity = velocityTracker.calculateVelocity()
            state.release(Offset(velocity.x, velocity.y), free, snapDistance = 12.dp.toPx(), minimumFling = 50.dp.toPx())
        } else if (doubleTapZoom && maxPointers == 1 && !wandered &&
            lastUptime - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
        ) {
            val isSecondTap = lastTapTime != 0L &&
                down.uptimeMillis - lastTapTime <= viewConfiguration.doubleTapTimeoutMillis &&
                (down.position - lastTapPosition).getDistance() < 100.dp.toPx()
            if (isSecondTap) {
                lastTapTime = 0L
                state.doubleTap(down.position, free)
            } else {
                lastTapTime = lastUptime
                lastTapPosition = down.position
            }
        } else {
            lastTapTime = 0L
        }
    }
}
