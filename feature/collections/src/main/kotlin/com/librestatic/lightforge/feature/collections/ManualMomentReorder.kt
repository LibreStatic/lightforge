package com.librestatic.lightforge.feature.collections

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Long press and drag to reorder the photos of a grid whose photo items are keyed by their id. */
@Stable
internal class ManualMomentReorderState(
    private val grid: LazyGridState,
    private val scope: CoroutineScope,
    private val edge: Float,
    private val reducedMotion: Boolean,
    private val movable: (id: Any) -> Boolean,
    private val onMove: (id: String, target: String) -> Unit,
) {
    var draggedId by mutableStateOf<String?>(null)
        private set
    private var settlingId by mutableStateOf<String?>(null)
    private val settle = Animatable(Offset.Zero, Offset.VectorConverter)

    /** Top-left corner the dragged tile should have, in the coordinates of the grid's items. */
    private var corner by mutableStateOf(Offset.Zero)
    private var pointerY = 0f

    /** Index the dragged photo had when it last moved: the grid still reports it until it lays out. */
    private var staleIndex = -1

    private fun item(id: String): LazyGridItemInfo? = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    /** True while [id] is lifted or still gliding back into its place. */
    fun isLifted(id: String): Boolean = draggedId == id || settlingId == id

    fun translation(id: String): Offset = when (id) {
        draggedId -> item(id)?.let { corner - it.offset.toOffset() } ?: Offset.Zero
        settlingId -> settle.value
        else -> Offset.Zero
    }

    fun start(position: Offset): Boolean {
        val inItems = position + Offset(0f, grid.layoutInfo.viewportStartOffset.toFloat())
        val hit = grid.layoutInfo.visibleItemsInfo.firstOrNull { movable(it.key) && it.contains(inItems) } ?: return false
        settlingId = null
        corner = hit.offset.toOffset()
        pointerY = position.y
        staleIndex = -1
        draggedId = hit.key as String
        return true
    }

    fun drag(amount: Offset, position: Offset) {
        if (draggedId == null) return
        corner += amount
        pointerY = position.y
        moveToTarget()
    }

    fun end() {
        val id = draggedId ?: return
        val from = translation(id)
        draggedId = null
        if (reducedMotion) return
        settlingId = id
        scope.launch {
            settle.snapTo(from)
            settle.animateTo(Offset.Zero)
            if (settlingId == id) settlingId = null
        }
    }

    private fun moveToTarget() {
        val id = draggedId ?: return
        val dragged = item(id) ?: return
        if (dragged.index == staleIndex) return
        staleIndex = -1
        val center = corner + Offset(dragged.size.width / 2f, dragged.size.height / 2f)
        val target = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key != id && movable(it.key) && it.contains(center) } ?: return
        staleIndex = dragged.index
        // The grid follows its first visible photo by key; hold the scroll where the person left it.
        grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        onMove(id, target.key as String)
    }

    /** Scrolls while the photo is held near the top or bottom edge, so it can reach any place. */
    suspend fun scrollWhileDragging() {
        while (draggedId != null) {
            withFrameNanos { }
            val height = grid.layoutInfo.viewportSize.height
            val depth = when {
                pointerY < edge -> pointerY - edge
                pointerY > height - edge -> pointerY - (height - edge)
                else -> 0f
            }.coerceIn(-edge, edge) / edge
            // Slow where the zone starts, so a photo can still be dropped in the last visible row.
            val step = depth * abs(depth) * edge / 10f
            if (step != 0f && grid.scrollBy(step) != 0f) moveToTarget()
        }
    }

    private fun LazyGridItemInfo.contains(point: Offset): Boolean {
        val corner: IntOffset = offset
        return point.x >= corner.x && point.x < corner.x + size.width && point.y >= corner.y && point.y < corner.y + size.height
    }
}

@Composable
internal fun rememberManualMomentReorderState(
    grid: LazyGridState,
    movable: (Any) -> Boolean,
    onMove: (id: String, target: String) -> Unit,
): ManualMomentReorderState {
    val scope = rememberCoroutineScope()
    val edge = with(LocalDensity.current) { 48.dp.toPx() }
    val reducedMotion = rememberGalleryReducedMotion()
    val currentMovable by rememberUpdatedState(movable)
    val currentMove by rememberUpdatedState(onMove)
    val state = remember(grid, edge, reducedMotion) {
        ManualMomentReorderState(grid, scope, edge, reducedMotion, { currentMovable(it) }, { id, target -> currentMove(id, target) })
    }
    LaunchedEffect(state, state.draggedId) { state.scrollWhileDragging() }
    return state
}

/** Goes on the grid itself, without horizontal content padding, so positions match its items. */
@Composable
internal fun Modifier.manualMomentReorder(state: ManualMomentReorderState, enabled: Boolean): Modifier {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state, enabled) { if (!enabled) state.end() }
    if (!enabled) return this
    return pointerInput(state) {
        detectDragGesturesAfterLongPress(
            onDragStart = { if (state.start(it)) haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
            onDrag = { change, amount ->
                if (state.draggedId != null) change.consume()
                state.drag(amount, change.position)
            },
            onDragEnd = state::end,
            onDragCancel = state::end,
        )
    }
}
