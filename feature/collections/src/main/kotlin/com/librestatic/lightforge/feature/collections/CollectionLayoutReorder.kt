package com.librestatic.lightforge.feature.collections

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Drag a row by its handle to reorder a list whose movable rows are keyed by their id. */
@Stable
internal class CollectionReorderState(
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val edge: Float,
    private val reducedMotion: Boolean,
    private val movable: (id: Any) -> Boolean,
    private val onMove: (id: String, target: String) -> Unit,
    private val onDrop: () -> Unit,
) {
    var draggedId by mutableStateOf<String?>(null)
        private set
    private var settlingId by mutableStateOf<String?>(null)
    private val settle = Animatable(0f)

    /** Where the top of the lifted row should be, in the coordinates of the list's items. */
    private var top by mutableFloatStateOf(0f)

    /** Index the lifted row had when it last moved: the list still reports it until it lays out. */
    private var staleIndex = -1

    private fun item(id: String): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    /** True while [id] is lifted or still gliding back into its place. */
    fun isLifted(id: String): Boolean = draggedId == id || settlingId == id

    fun translation(id: String): Float = when (id) {
        draggedId -> item(id)?.let { top - it.offset } ?: 0f
        settlingId -> settle.value
        else -> 0f
    }

    fun start(y: Float): Boolean {
        val inItems = y + list.layoutInfo.viewportStartOffset
        val hit = list.layoutInfo.visibleItemsInfo
            .firstOrNull { movable(it.key) && inItems >= it.offset && inItems < it.offset + it.size } ?: return false
        settlingId = null
        top = hit.offset.toFloat()
        staleIndex = -1
        draggedId = hit.key as String
        return true
    }

    fun drag(amount: Float) {
        if (draggedId == null) return
        top += amount
        moveToTarget()
    }

    fun end() {
        val id = draggedId ?: return
        val from = translation(id)
        draggedId = null
        onDrop()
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
        val center = top + dragged.size / 2f
        val rows = list.layoutInfo.visibleItemsInfo.filter { movable(it.key) }
        // Past either end counts as the first or last row.
        val target = rows.firstOrNull { center < it.offset + it.size } ?: rows.lastOrNull() ?: return
        if (target.key == id) return
        staleIndex = dragged.index
        // The list follows its first visible row by key; hold the scroll where the person left it.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        onMove(id, target.key as String)
    }

    /** Scrolls while the row is held near the top or bottom edge, so it can reach any place. */
    suspend fun scrollWhileDragging() {
        while (true) {
            val id = draggedId ?: return
            // A quick drag can end before the list lays out its last move; finish it now that it has.
            moveToTarget()
            val size = item(id)?.size
            if (size == null) {
                withFrameNanos { }
                continue
            }
            val info = list.layoutInfo
            val depth = when {
                top < info.viewportStartOffset + edge -> top - (info.viewportStartOffset + edge)
                top + size > info.viewportEndOffset - info.afterContentPadding - edge ->
                    top + size - (info.viewportEndOffset - info.afterContentPadding - edge)
                else -> 0f
            }.coerceIn(-edge, edge) / edge
            // Slow where the zone starts, so a row can still be dropped next to the edge.
            val step = depth * abs(depth) * edge / 5f
            if (step != 0f && list.scrollBy(step) != 0f) {
                moveToTarget()
                withFrameNanos { }
            } else {
                // Away from the edges, or already at the end: nothing to do until the finger or the row moves.
                val rest = top to item(id)?.index
                snapshotFlow { top to item(id)?.index }.first { it != rest }
            }
        }
    }
}

@Composable
internal fun rememberCollectionReorderState(
    list: LazyListState,
    movable: (Any) -> Boolean,
    onMove: (id: String, target: String) -> Unit,
    onDrop: () -> Unit,
): CollectionReorderState {
    val scope = rememberCoroutineScope()
    val edge = with(LocalDensity.current) { 48.dp.toPx() }
    val reducedMotion = rememberGalleryReducedMotion()
    val currentMovable by rememberUpdatedState(movable)
    val currentMove by rememberUpdatedState(onMove)
    val currentDrop by rememberUpdatedState(onDrop)
    val state = remember(list, edge, reducedMotion) {
        CollectionReorderState(list, scope, edge, reducedMotion, { currentMovable(it) }, { id, target -> currentMove(id, target) }, { currentDrop() })
    }
    LaunchedEffect(state, state.draggedId) { state.scrollWhileDragging() }
    return state
}

/**
 * Goes on the list, which stays still while its rows move. A touch on the handles, at the end of each
 * row, lifts that row at once; anywhere else the list scrolls as usual.
 */
@Composable
internal fun Modifier.collectionReorder(state: CollectionReorderState): Modifier {
    val haptics = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return pointerInput(state, rtl) {
        val handle = CollectionDragHandleWidth.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val onHandle = if (rtl) down.position.x <= handle else down.position.x >= size.width - handle
            if (!onHandle || !state.start(down.position.y)) return@awaitEachGesture
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            down.consume()
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    val moved = change.positionChange().y
                    change.consume()
                    if (!change.pressed) break
                    state.drag(moved)
                }
            } finally {
                state.end()
            }
        }
    }
}

internal val CollectionDragHandleWidth = 52.dp
