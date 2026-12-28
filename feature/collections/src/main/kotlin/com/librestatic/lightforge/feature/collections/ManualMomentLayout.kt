package com.librestatic.lightforge.feature.collections

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryFoldInfo

/** How the memory review splits its window. */
internal enum class ManualMomentLayoutMode {
    /** Cover, options and photos in one scrolling column, with the save button fixed below. */
    Single,

    /** Cover, options and save beside the photos. */
    TwoPane,

    /** Half-folded on a table: the cover above the hinge, options and photos below it. */
    Tabletop,
}

/**
 * @property leading Width of the first pane in [ManualMomentLayoutMode.TwoPane], or height of the
 *   upper half in [ManualMomentLayoutMode.Tabletop]; zero otherwise.
 * @property hinge Size of the hinge kept free after [leading].
 */
internal data class ManualMomentLayout(
    val mode: ManualMomentLayoutMode,
    val leading: Dp = 0.dp,
    val hinge: Dp = 0.dp,
)

private val TwoPaneMinWidth = 600.dp
private val PaneMinWidth = 260.dp
private val PaneMaxWidth = 460.dp
private val TabletopHalfMinHeight = 220.dp

/**
 * Layout for a [width] × [height] content area. [fold] is in the same coordinates as the area, so
 * a hinge that leaves either side too small is ignored instead of squeezing the content.
 */
internal fun manualMomentLayout(width: Dp, height: Dp, fold: GalleryFoldInfo?): ManualMomentLayout {
    if (fold != null && fold.isTabletop && width >= TwoPaneMinWidth &&
        fold.top >= TabletopHalfMinHeight && height - fold.bottom >= TabletopHalfMinHeight
    ) return ManualMomentLayout(ManualMomentLayoutMode.Tabletop, fold.top, fold.hingeHeight)
    if (fold != null && fold.enablesSideBySide &&
        fold.left >= PaneMinWidth && width - fold.right >= PaneMinWidth
    ) return ManualMomentLayout(ManualMomentLayoutMode.TwoPane, fold.left, fold.hingeWidth)
    if (width >= TwoPaneMinWidth) return ManualMomentLayout(
        ManualMomentLayoutMode.TwoPane, (width * 0.4f).coerceAtLeast(PaneMinWidth).coerceAtMost(PaneMaxWidth))
    return ManualMomentLayout(ManualMomentLayoutMode.Single)
}

/**
 * [order] with the photo at [from] of the visible list [shown] moved to the place of the one at
 * [to]. Photos left out of [shown] keep their place in the full order.
 */
internal fun manualMomentMoved(order: List<String>, shown: List<String>, from: Int, to: Int): List<String> {
    if (from !in shown.indices || to !in shown.indices || from == to) return order
    val target = order.indexOf(shown[to])
    return order.toMutableList().apply { remove(shown[from]); add(target, shown[from]) }
}

/** The photos a memory keeps: [order] without the screenshots and documents, unless they are included. */
internal fun manualMomentShownOrder(order: List<String>, special: Set<String>, includeSpecial: Boolean): List<String> =
    if (includeSpecial) order else order.filterNot { it in special }

/** The cover among the [shown] photos: the [chosen] one while it is there, otherwise the first. */
internal fun manualMomentCover(shown: List<String>, chosen: String?): String? =
    chosen?.takeIf { it in shown } ?: shown.firstOrNull()
