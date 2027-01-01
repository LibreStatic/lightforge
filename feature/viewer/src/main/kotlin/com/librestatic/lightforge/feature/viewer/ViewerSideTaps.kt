package com.librestatic.lightforge.feature.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.pageLeft
import androidx.compose.ui.semantics.pageRight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal const val VIEWER_END_HINT_TEST_TAG = "viewer-end-hint"

/** The light at a side of the viewer that says there is nothing further that way. */
internal data class ViewerEndHintPulse(val side: Int, val generation: Int)

/**
 * A tap close to a side of the screen shows the item on that side, at once and without a slide.
 *
 * It only moves the pages, like a swipe does, so whoever listens to them needs no other path, and
 * it never touches the controls: hidden ones stay hidden and visible ones stay visible.
 */
@Stable
internal class ViewerSideTaps(private val pagerState: PagerState, private val scope: CoroutineScope) {
    var enabled = false
    var rightToLeft = false
    private var run: ViewerSideTapRun? = null
    var endHint by mutableStateOf<ViewerEndHintPulse?>(null)
        private set

    /** -1 or 1 for a tap that belongs to a side, 0 for one that is a normal tap. */
    fun side(x: Float, width: Float, density: Float): Int =
        if (enabled && pagerState.pageCount > 1) viewerTapSide(x, width, density) else 0

    /**
     * True when the tap was for a side, also at the end, where it only shows the hint. [uptimeMillis] is
     * when it was known to be a single tap.
     */
    fun onTap(x: Float, width: Float, density: Float, uptimeMillis: Long): Boolean {
        val side = side(x, width, density)
        if (side == 0) return false
        step(side, uptimeMillis)
        return true
    }

    /** Whether a finger that went down at [side] goes on with the taps before it. */
    fun continues(side: Int, uptimeMillis: Long): Boolean = continuesSideTaps(run, side, uptimeMillis)

    fun step(side: Int, uptimeMillis: Long? = null) {
        val going = uptimeMillis != null && continues(side, uptimeMillis)
        if (!going) run = null
        scope.launch {
            // Read here and not at the tap: the one before may still have to move the pages.
            val target = pagerState.currentPage + if (rightToLeft) -side else side
            if (target in 0 until pagerState.pageCount) {
                endHint = null
                if (uptimeMillis != null) run = ViewerSideTapRun(side, uptimeMillis)
                pagerState.scrollToPage(target)
            } else {
                // At the end too a run stays one, so its last taps do not skip in a video.
                if (going) run = ViewerSideTapRun(side, uptimeMillis)
                endHint = ViewerEndHintPulse(side, (endHint?.generation ?: 0) + 1)
            }
        }
    }
}

@Composable
internal fun rememberViewerSideTaps(pagerState: PagerState, enabled: Boolean): ViewerSideTaps {
    val scope = rememberCoroutineScope()
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val taps = remember(pagerState, scope) { ViewerSideTaps(pagerState, scope) }
    SideEffect {
        taps.enabled = enabled
        taps.rightToLeft = rightToLeft
    }
    return taps
}

/**
 * The taps that go on with a run of side taps. They have a detector of their own because the main one
 * starts again with each item, which would lose a finger that is down at that moment, and because it
 * would wait for a double tap on a video. Everything else is left to it.
 */
internal fun Modifier.viewerSideTapRun(taps: ViewerSideTaps): Modifier = pointerInput(taps) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val side = taps.side(down.position.x, size.width.toFloat(), density)
        if (!taps.continues(side, down.uptimeMillis)) return@awaitEachGesture
        // The main detector sits outside this one and passes over a touch that is taken.
        down.consume()
        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                if (!change.pressed) return@withTimeoutOrNull change
            }
            null
        } ?: return@awaitEachGesture
        up.consume()
        taps.step(side, up.uptimeMillis)
    }
}

/** Screen readers page through a pager by its swipe; without that swipe they still need the two actions. */
internal fun Modifier.viewerPageActions(taps: ViewerSideTaps): Modifier = semantics {
    pageLeft { taps.step(-1); true }
    pageRight { taps.step(1); true }
}

@Composable
internal fun BoxScope.ViewerEndHint(pulse: ViewerEndHintPulse?) {
    if (pulse == null) return
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(pulse) {
        alpha.animateTo(1f, tween(END_HINT_IN_MILLIS))
        alpha.animateTo(0f, tween(END_HINT_OUT_MILLIS))
    }
    val light = listOf(GalleryOverlayTokens.Content.copy(alpha = 0.24f), Color.Transparent)
    Box(
        Modifier.align(if (pulse.side < 0) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
            .fillMaxHeight()
            .fillMaxWidth(1f / VIEWER_SIDE_TAP_FRACTION)
            .graphicsLayer { this.alpha = alpha.value }
            .background(Brush.horizontalGradient(if (pulse.side < 0) light else light.reversed()))
            .testTag(VIEWER_END_HINT_TEST_TAG),
    )
}

private const val END_HINT_IN_MILLIS = 90
private const val END_HINT_OUT_MILLIS = 320
