package com.librestatic.lightforge.feature.photos

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What is above the photos of a folder: it goes up with them, and a small pull back brings it over them wherever they
 * are, without moving them. It is in sight at the start of the list and stays as it is when the list moves by itself.
 */
@Composable
fun ReturningHeader(
    /** The list under it; null when there is none. */
    grid: LazyGridState?,
    /** With another one the header is in sight again. */
    key: Any?,
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** In sight wherever the list is, for as long as it is needed. */
    held: Boolean = false,
    /** With the height of the header, which the list leaves free above its first row. */
    content: @Composable (top: Dp) -> Unit,
) {
    val state = remember { ReturningHeaderState() }
    val still = rememberGalleryReducedMotion()
    val shownGrid = rememberUpdatedState(grid)
    state.still = still
    state.held = rememberTouchExploration() || held
    LaunchedEffect(key) { state.settle(0f) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused) { if (focused) state.settle(0f) }
    val cover: () -> Int = remember { { (state.height + state.top(shownGrid.value?.headerScrollPx() ?: 0)).roundToInt() } }
    SubcomposeLayout(modifier.fillMaxSize().clipToBounds().nestedScroll(state)) { limits ->
        val above =
            subcompose("header") {
                    // A finger on it moves the list as well.
                    val dragged = grid?.let { Modifier.scrollable(it, Orientation.Vertical, reverseDirection = true) } ?: Modifier
                    Box(dragged.onFocusChanged { focused = it.hasFocus }, propagateMinConstraints = true) { header() }
                }
                .map { it.measure(limits.copy(minHeight = 0)) }
        val height = above.maxOfOrNull { it.height } ?: 0
        state.height = height
        val under =
            subcompose("content") { CompositionLocalProvider(LocalTimelineTopCover provides cover) { content(height.toDp()) } }
                .map { it.measure(limits) }
        layout(limits.maxWidth, limits.maxHeight) {
            under.forEach { it.place(0, 0) }
            above.forEach { it.placeWithLayer(0, 0, zIndex = 1f) { translationY = state.top(shownGrid.value?.headerScrollPx() ?: 0) } }
        }
    }
}

@Stable
internal class ReturningHeaderState : NestedScrollConnection {
    var height by mutableIntStateOf(0)
    private var offset by mutableFloatStateOf(0f)
    var still = false

    /** How far the list has gone since it last turned back. */
    private var turned = 0f

    /** Always in sight, for who goes through the screen by touch: what is out of it cannot be found. */
    var held by mutableStateOf(false)

    /** Where it is, with the list at [scrolled] from its start: never with a hole between it and the first row. */
    fun top(scrolled: Int): Float = if (held) 0f else maxOf(offset, -scrolled.coerceAtMost(height).toFloat())

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) turned = if (turned * consumed.y < 0f) consumed.y else turned + consumed.y
        offset = (offset + consumed.y).coerceIn(-height.toFloat(), 0f)
        return Offset.Zero
    }

    /** Never left half way. A short pull is enough: it goes on to where the finger was taking it. */
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        val closes = if (abs(turned) >= height * ShortPull) turned < 0f else offset < -height / 2f
        turned = 0f
        settle(if (closes) -height.toFloat() else 0f)
        return Velocity.Zero
    }

    suspend fun settle(target: Float) {
        if (offset == target) return
        if (still) offset = target else animate(offset, target, animationSpec = tween(SettleMillis)) { value, _ -> offset = value }
    }

    private companion object {
        const val SettleMillis = 160

        /** Of the height; less than this can be a finger that is not still. */
        const val ShortPull = 0.12f
    }
}

@Composable
private fun rememberTouchExploration(): Boolean {
    val manager = LocalContext.current.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
    var on by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}
