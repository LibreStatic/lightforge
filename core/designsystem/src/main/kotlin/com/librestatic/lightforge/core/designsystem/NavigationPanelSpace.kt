package com.librestatic.lightforge.core.designsystem

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt

/**
 * The room the floating navigation panel takes from what is on the screen. Content keeps the full
 * width; only the end of lists ([bottom]) and floating messages and bars ([start], [end]) move away
 * from it. It stays the same while the panel is put away by scrolling, so nothing jumps.
 */
data class NavigationPanelSpace(
    val bottom: Dp = 0.dp,
    val start: Dp = 0.dp,
    val end: Dp = 0.dp,
    /**
     * The panel stands as a column, tall enough to reach rows and side panes that cannot scroll away
     * from it. As a row along the bottom, [bottom] alone is enough for them.
     */
    val column: Boolean = true,
    /** Where the folded panel rests, in pixels of the window; null while there is no panel. */
    val panel: Rect? = null,
)

val LocalNavigationPanelSpace = compositionLocalOf { NavigationPanelSpace() }

/** Keeps a floating bar or message clear of the navigation panel at its side. */
fun Modifier.navigationPanelSideSpace(): Modifier = composed {
    val space = LocalNavigationPanelSpace.current
    padding(start = space.start, end = space.end)
}

/**
 * Keeps the controls at the end of a row out of the panel's column, so they never end up under it.
 * With the panel on the left nothing moves: rows have their controls at the end.
 */
fun Modifier.navigationPanelEndSpace(): Modifier = composed {
    val space = LocalNavigationPanelSpace.current
    padding(end = if (space.column) space.end else 0.dp)
}

/** How far a row has to draw in from its left and right ends, in pixels. */
data class NavigationPanelClearance(val left: Float = 0f, val right: Float = 0f)

/**
 * What a row occupying [row] has to give up so that nothing in it is under [panel]. Both are in
 * pixels of the window; [gap] is the air left between them.
 */
fun navigationPanelClearance(row: Rect, panel: Rect?, gap: Float): NavigationPanelClearance {
    if (panel == null || row.isEmpty) return NavigationPanelClearance()
    if (row.bottom <= panel.top - gap || row.top >= panel.bottom + gap) return NavigationPanelClearance()
    if (row.right <= panel.left - gap || row.left >= panel.right + gap) return NavigationPanelClearance()
    return if (panel.center.x >= row.center.x) {
        NavigationPanelClearance(right = (row.right - panel.left + gap).coerceIn(0f, row.width))
    } else {
        NavigationPanelClearance(left = (panel.right + gap - row.left).coerceIn(0f, row.width))
    }
}

private val PanelAir = 8.dp

/**
 * For a full width row with actions (a list header, the order of a list): where the panel would
 * lie over it, in any window, the row draws in and its actions stay free to press.
 */
fun Modifier.clearOfNavigationPanel(): Modifier = composed {
    val panel = LocalNavigationPanelSpace.current.panel
    val gap = with(LocalDensity.current) { PanelAir.toPx() }
    // Of the whole row, drawn in or not, so that making room does not change the answer.
    var row by remember { mutableStateOf(Rect.Zero) }
    val clearance = navigationPanelClearance(row, panel, gap)
    val left by animateIntAsState(clearance.left.roundToInt(), label = "panelClearanceLeft")
    val right by animateIntAsState(clearance.right.roundToInt(), label = "panelClearanceRight")
    onGloballyPositioned { row = Rect(it.positionInRoot(), it.size.toSize()) }
        .layout { measurable, constraints ->
            val taken = left + right
            val placeable = measurable.measure(constraints.offset(horizontal = -taken))
            layout(constraints.constrainWidth(placeable.width + taken), placeable.height) {
                placeable.place(left, 0)
            }
        }
}

/** Screens inside a section that need the whole window: selections, viewers, pickers and setup steps. */
object NavigationPanelCover {
    private var count by mutableIntStateOf(0)
    val covered: Boolean get() = count > 0

    fun cover() { count++ }

    fun uncover() { count-- }

    /** Counts the moves between screens that happen inside one route. */
    var screens by mutableIntStateOf(0)
        private set

    fun moved() { screens++ }
}

/** Brings the panel back in full each time [key], the screen inside a route, changes. */
@Composable
fun ShowNavigationPanelFor(key: Any?) {
    LaunchedEffect(key) { NavigationPanelCover.moved() }
}

/** While this is shown with [hide] there is no navigation panel. */
@Composable
fun HideNavigationPanel(hide: Boolean = true) {
    if (!hide) return
    DisposableEffect(Unit) {
        NavigationPanelCover.cover()
        onDispose { NavigationPanelCover.uncover() }
    }
}
