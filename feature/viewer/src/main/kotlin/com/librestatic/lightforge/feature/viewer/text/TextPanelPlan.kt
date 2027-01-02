package com.librestatic.lightforge.feature.viewer.text

import androidx.compose.ui.geometry.Rect
import kotlin.math.max
import kotlin.math.min

/**
 * How the text panel sits next to the photo.
 * - [Compact]: a phone held upright; a bottom panel that can open to read the text.
 * - [Landscape]: a short window (a phone on its side); the panel is beside the photo, with tabs.
 * - [Expanded]: the panel beside the photo with the text always in view.
 * - [Stacked]: the panel under the photo with the text always in view; used when the photo is wide.
 */
internal enum class TextPanelLayout { Compact, Landscape, Expanded, Stacked }

/** [panelSize] is the panel's width for [TextPanelLayout.Landscape] and [TextPanelLayout.Expanded], its height for [TextPanelLayout.Stacked], and unused for [TextPanelLayout.Compact]. */
internal data class TextPanelPlan(val layout: TextPanelLayout, val panelSize: Float)

private const val CompactMaxWidthDp = 600f
private const val LandscapeMaxHeightDp = 480f
private const val WideMinWidthDp = 840f
private const val MinSidePanelDp = 320f
private const val MinStackedPanelDp = 360f
private const val MinPhotoDp = 200f
private const val LandscapePanelShare = 0.45f
private const val MaxSidePanelShare = 0.6f

/** The side arrangement wins unless the stacked one gives the photo at least this much more room. */
private const val SideTieShare = 0.9f

/** Area of an image of [aspect] (width over height) fitted and centered in [width] x [height]. */
internal fun fittedArea(width: Float, height: Float, aspect: Float): Float {
    if (width <= 0f || height <= 0f || aspect <= 0f) return 0f
    val fittedWidth = min(width, height * aspect)
    return fittedWidth * (fittedWidth / aspect)
}

/**
 * Width of a side panel: the photo gets the width it needs at full height, the panel gets the rest, but never less
 * than [minPanel] nor more than [MaxSidePanelShare] of the window (unless the minimum is larger).
 */
internal fun sidePanelWidth(width: Float, height: Float, aspect: Float, minPanel: Float): Float =
    (width - height * aspect).coerceIn(minPanel, max(minPanel, width * MaxSidePanelShare))

/** Height of a bottom panel: the photo takes full width at its fitted height, the panel takes everything under it, at least [minPanel]. */
internal fun stackedPanelHeight(width: Float, height: Float, topInset: Float, aspect: Float, minPanel: Float): Float {
    val available = height - topInset
    val photoHeight = min(width / aspect, available - minPanel).coerceAtLeast(0f)
    return available - photoHeight
}

/**
 * Chooses the arrangement from the window and the photo's shape ([aspect] is width over height, null when unknown).
 * Phones upright and sideways keep their layouts. Larger windows compare the photo area each arrangement leaves,
 * using the panels' real minimums, and take the larger; a near tie goes to the side panel. Sizes are in pixels;
 * [density] converts the dp thresholds.
 */
internal fun textPanelPlan(width: Float, height: Float, aspect: Float?, density: Float, topInset: Float = 0f): TextPanelPlan {
    val widthDp = width / density
    val heightDp = height / density
    // A short window that is not wider than it is tall would leave the side panel too narrow for its actions.
    if (heightDp < LandscapeMaxHeightDp && width > height) return TextPanelPlan(TextPanelLayout.Landscape, width * LandscapePanelShare)
    if (widthDp < CompactMaxWidthDp) return TextPanelPlan(TextPanelLayout.Compact, 0f)
    val fallback = if (widthDp >= WideMinWidthDp) TextPanelPlan(TextPanelLayout.Expanded, width / 2f) else TextPanelPlan(TextPanelLayout.Compact, 0f)
    if (aspect == null || aspect <= 0f) return fallback

    val minSide = MinSidePanelDp * density
    val minStacked = MinStackedPanelDp * density
    val minPhoto = MinPhotoDp * density
    val sideOk = width - minSide >= minPhoto
    val stackedOk = height - topInset - minStacked >= minPhoto
    val sideWidth = sidePanelWidth(width, height, aspect, minSide)
    val stackedHeight = stackedPanelHeight(width, height, topInset, aspect, minStacked)
    return when {
        sideOk && stackedOk -> {
            val sideArea = fittedArea(width - sideWidth, height, aspect)
            val stackedArea = fittedArea(width, height - topInset - stackedHeight, aspect)
            if (sideArea >= stackedArea * SideTieShare) TextPanelPlan(TextPanelLayout.Expanded, sideWidth)
            else TextPanelPlan(TextPanelLayout.Stacked, stackedHeight)
        }
        sideOk -> TextPanelPlan(TextPanelLayout.Expanded, sideWidth)
        stackedOk -> TextPanelPlan(TextPanelLayout.Stacked, stackedHeight)
        else -> fallback
    }
}

/** Where the photo sits for a [plan]; null for [TextPanelLayout.Compact], whose frame depends on the panel's measured height. */
internal fun photoFrameFor(
    plan: TextPanelPlan,
    width: Float,
    height: Float,
    topInset: Float,
    rightToLeft: Boolean = false,
): Rect? = when (plan.layout) {
    TextPanelLayout.Compact -> null
    // The side panel sits at the end edge, which is the left one in right-to-left layouts.
    TextPanelLayout.Landscape, TextPanelLayout.Expanded ->
        if (rightToLeft) Rect(plan.panelSize.coerceAtMost(width), 0f, width, height)
        else Rect(0f, 0f, (width - plan.panelSize).coerceAtLeast(0f), height)
    TextPanelLayout.Stacked -> Rect(0f, topInset, width, (height - plan.panelSize).coerceAtLeast(topInset))
}

/**
 * [frame] moved down under the back button when a photo of [aspect], fitted and centered in it, would reach under the
 * button: a document fills the width and starts with text there. A photo that stays clear of it keeps the whole frame.
 * The button takes [buttonWidth] from the start edge of a window [windowWidth] wide and reaches [buttonBottom].
 */
internal fun photoFrameClearOfBack(
    frame: Rect,
    aspect: Float?,
    windowWidth: Float,
    buttonWidth: Float,
    buttonBottom: Float,
    rightToLeft: Boolean = false,
): Rect {
    if (aspect == null || aspect <= 0f || frame.width <= 0f || frame.height <= 0f) return frame
    val width = min(frame.width, frame.height * aspect)
    val left = frame.left + (frame.width - width) / 2f
    val top = frame.top + (frame.height - width / aspect) / 2f
    val beside = if (rightToLeft) left + width <= windowWidth - buttonWidth else left >= buttonWidth
    if (beside || top >= buttonBottom) return frame
    return Rect(frame.left, min(buttonBottom, frame.bottom), frame.right, frame.bottom)
}

/** How much of the window the open compact panel takes when the text is shown. */
internal const val ReadingPanelShare = 0.7f

/** The compact panel's height: its closed height at fraction 0, [ReadingPanelShare] of the window (or its closed height, if taller) at 1. */
internal fun compactPanelHeight(windowHeight: Float, collapsedHeight: Float, reading: Float): Float {
    val open = max(collapsedHeight, windowHeight * ReadingPanelShare)
    return collapsedHeight + (open - collapsedHeight) * reading.coerceIn(0f, 1f)
}

/** The photo's frame above the compact panel: the whole window minus the panel, which is anchored to the bottom. */
internal fun compactPhotoFrame(windowWidth: Float, windowHeight: Float, panelHeight: Float): Rect =
    Rect(0f, 0f, windowWidth, (windowHeight - panelHeight).coerceAtLeast(0f))

/** Heights inside the compact panel for one frame. [collapsed] is the closed panel's natural height. */
internal data class CompactPanelMetrics(val collapsed: Float, val panel: Float, val strip: Float, val list: Float)

/**
 * Every height in the compact panel as a function of the two animated fractions ([reading] opens the text, [stripShown]
 * folds the values or selection strip away) and the natural heights of its parts. The panel's height never depends on
 * what the list would like to be, so there is no frame where the list can take the whole window.
 */
internal fun compactPanelMetrics(
    windowHeight: Float,
    header: Float,
    stripNatural: Float,
    notice: Float,
    actions: Float,
    verticalPadding: Float,
    reading: Float,
    stripShown: Float,
): CompactPanelMetrics {
    val collapsed = verticalPadding + header + stripNatural + notice + actions
    val panel = compactPanelHeight(windowHeight, collapsed, reading)
    val strip = stripNatural * stripShown.coerceIn(0f, 1f)
    val list = max(0f, panel - verticalPadding - header - strip - notice - actions)
    return CompactPanelMetrics(collapsed, panel, strip, list)
}
