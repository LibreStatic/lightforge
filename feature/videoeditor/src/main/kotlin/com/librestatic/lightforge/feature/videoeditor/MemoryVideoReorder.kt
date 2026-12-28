package com.librestatic.lightforge.feature.videoeditor

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Long press and drag to reorder a row of photos keyed by their id. */
@Stable
internal class MemoryVideoReorderState(
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val edge: Float,
    private val reducedMotion: Boolean,
    private val onMove: (id: String, target: String) -> Unit,
) {
    var draggedId by mutableStateOf<String?>(null)
        private set
    private var settlingId by mutableStateOf<String?>(null)
    private val settle = Animatable(0f)
    /** Where the start of the dragged photo should be, in the coordinates of the row's items. */
    private var start by mutableFloatStateOf(0f)
    private var pointer = 0f
    /** Place the dragged photo had when it last moved: the row still reports it until it lays out. */
    private var staleIndex = -1

    private fun item(id: String): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    /** True while [id] is lifted or still gliding back into its place. */
    fun isLifted(id: String): Boolean = draggedId == id || settlingId == id

    fun translation(id: String): Float = when (id) {
        draggedId -> item(id)?.let { start - it.offset } ?: 0f
        settlingId -> settle.value
        else -> 0f
    }

    fun begin(position: Float): Boolean {
        val inItems = position + list.layoutInfo.viewportStartOffset
        val hit = list.layoutInfo.visibleItemsInfo.firstOrNull { inItems >= it.offset && inItems < it.offset + it.size } ?: return false
        settlingId = null
        start = hit.offset.toFloat()
        pointer = position
        staleIndex = -1
        draggedId = hit.key as String
        return true
    }

    fun drag(amount: Float, position: Float) {
        if (draggedId == null) return
        start += amount
        pointer = position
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
            settle.animateTo(0f)
            if (settlingId == id) settlingId = null
        }
    }

    private fun moveToTarget() {
        val id = draggedId ?: return
        val dragged = item(id) ?: return
        if (dragged.index == staleIndex) return
        staleIndex = -1
        val center = start + dragged.size / 2f
        val target = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != id && center >= it.offset && center < it.offset + it.size } ?: return
        staleIndex = dragged.index
        // The row follows its first visible photo by key; hold the scroll where the person left it.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        onMove(id, target.key as String)
    }

    /** Scrolls while the photo is held near either end, so it can reach any place. */
    suspend fun scrollWhileDragging() {
        while (draggedId != null) {
            withFrameNanos { }
            val width = list.layoutInfo.viewportSize.width
            val depth = when {
                pointer < edge -> pointer - edge
                pointer > width - edge -> pointer - (width - edge)
                else -> 0f
            }.coerceIn(-edge, edge) / edge
            val step = depth * abs(depth) * edge / 6f
            if (step != 0f && list.scrollBy(step) != 0f) moveToTarget()
        }
    }
}

@Composable
internal fun rememberMemoryVideoReorderState(list: LazyListState, onMove: (id: String, target: String) -> Unit): MemoryVideoReorderState {
    val scope = rememberCoroutineScope()
    val edge = with(LocalDensity.current) { 48.dp.toPx() }
    val reducedMotion = rememberGalleryReducedMotion()
    val currentMove by rememberUpdatedState(onMove)
    val state = remember(list, edge, reducedMotion) {
        MemoryVideoReorderState(list, scope, edge, reducedMotion) { id, target -> currentMove(id, target) }
    }
    LaunchedEffect(state, state.draggedId) { state.scrollWhileDragging() }
    return state
}

/** Goes on the row itself, without horizontal content padding, so positions match its items. */
@Composable
internal fun Modifier.memoryVideoReorder(state: MemoryVideoReorderState, enabled: Boolean): Modifier {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state, enabled) { if (!enabled) state.end() }
    if (!enabled) return this
    return pointerInput(state) {
        detectDragGesturesAfterLongPress(
            onDragStart = { if (state.begin(it.x)) haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
            onDrag = { change, amount ->
                if (state.draggedId != null) change.consume()
                state.drag(amount.x, change.position.x)
            },
            onDragEnd = state::end,
            onDragCancel = state::end,
        )
    }
}
