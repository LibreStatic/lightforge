package com.librestatic.lightforge.feature.viewer

import androidx.compose.ui.geometry.Size
import com.librestatic.lightforge.core.designsystem.ZoomPanState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * How very wide photos (panoramas) behave in the viewer's zoom layer. Scales are relative to fit-to-screen
 * (1 = whole photo visible), the unit [ZoomPanState] uses.
 *
 * A panorama at least [MinAspect]:1 can be filled to the screen height, so it reads as a strip to pan along
 * rather than a thin band in the middle of the screen: double-tap toggles between that fill and fit, and it
 * opens filled at its left edge when the person turned that on in Settings (whole by default). While the photo sits at or below the fill the pager is not locked, and a one-finger drag
 * that cannot move the photo any further (an edge, or vertically when the height is already filled) is
 * left to the pager and the vertical viewer gestures instead.
 */
internal object WidePanoramaPolicy {
    const val MinAspect = 2.5f

    /** A fill that would barely change the picture is not worth moving the photo off-centre for. */
    const val MinFillScale = 1.25f

    private const val EdgeSlopPx = 1f

    fun isWide(contentWidth: Float, contentHeight: Float): Boolean =
        contentWidth > 0f && contentHeight > 0f && contentWidth / contentHeight >= MinAspect

    /**
     * The scale at which [contentWidth] x [contentHeight] fills the container height, capped to [maxScale];
     * 1 for photos that are not wide, an unmeasured container, or a fill below [MinFillScale].
     */
    fun fillScale(
        contentWidth: Float,
        contentHeight: Float,
        containerWidth: Float,
        containerHeight: Float,
        maxScale: Float,
    ): Float {
        if (!isWide(contentWidth, contentHeight) || containerWidth <= 0f || containerHeight <= 0f) return 1f
        val fit = min(containerWidth / contentWidth, containerHeight / contentHeight)
        val fill = (containerHeight / contentHeight) / fit
        if (fill < MinFillScale) return 1f
        return min(fill, max(maxScale, 1f))
    }

    /** Horizontal offset that puts the left edge of the content at the container's left edge at [scale]. */
    fun leadingEdgeOffset(contentWidth: Float, contentHeight: Float, container: Size, scale: Float): Float {
        val fit = min(container.width / contentWidth, container.height / contentHeight)
        return max((contentWidth * fit * scale - container.width) / 2f, 0f)
    }

    /** Scale a double-tap goes to from [currentScale]: back to fit when zoomed or filled, else the fill (or [defaultZoom]). */
    fun doubleTapTarget(currentScale: Float, fillScale: Float, defaultZoom: Float): Float = when {
        currentScale > ZoomPanState.ZOOMED_THRESHOLD -> 1f
        fillScale > 1f -> fillScale
        else -> defaultZoom
    }

    /** True while the photo is zoomed beyond what it opens at, so the pager must not scroll. */
    fun locksPager(scale: Float, fillScale: Float): Boolean =
        scale > max(ZoomPanState.ZOOMED_THRESHOLD, fillScale * 1.01f)

    /**
     * Whether a one-finger drag of [panX] / [panY] should be left to the parents (pager swipe, vertical
     * viewer gestures) instead of panning the photo. Only below the pager lock; [offsetX] and the pan limits
     * are those of the current scale.
     */
    fun yieldsToParent(
        panX: Float,
        panY: Float,
        offsetX: Float,
        maxOffsetX: Float,
        maxOffsetY: Float,
        scale: Float,
        fillScale: Float,
    ): Boolean {
        if (locksPager(scale, fillScale)) return false
        if (abs(panY) > abs(panX)) return maxOffsetY <= EdgeSlopPx
        return when {
            maxOffsetX <= EdgeSlopPx -> true
            // Content moving right shows the left edge: blocked once the left edge is already in view.
            panX > 0f -> offsetX >= maxOffsetX - EdgeSlopPx
            panX < 0f -> offsetX <= -maxOffsetX + EdgeSlopPx
            else -> false
        }
    }
}
