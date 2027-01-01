package com.librestatic.lightforge.core.preferences

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One of the screens the app has been shown on: the outside or the inside of a foldable, an external
 * monitor. It describes the whole screen, whichever way it is held and however little of it the app's
 * window takes, so rotating or splitting the screen does not make it another one.
 */
data class GridScreen(val shortPx: Int, val longPx: Int, val shortDp: Int) {
    /**
     * The same screen even after changing its display size (same pixels) or its resolution (same shape
     * and dp). Both sides of a foldable can have the same shape, so the shape alone is not enough.
     */
    fun matches(other: GridScreen): Boolean =
        shortPx == other.shortPx && longPx == other.longPx ||
            abs(aspect - other.aspect) <= max(aspect, other.aspect) * AspectTolerance &&
            abs(shortDp - other.shortDp) <= max(shortDp, other.shortDp) * SizeTolerance

    private val aspect: Float get() = longPx.toFloat() / shortPx.coerceAtLeast(1)

    companion object {
        private const val AspectTolerance = 0.03f
        private const val SizeTolerance = 0.1f

        fun of(widthPx: Int, heightPx: Int, density: Float) = GridScreen(
            shortPx = min(widthPx, heightPx),
            longPx = max(widthPx, heightPx),
            shortDp = (min(widthPx, heightPx) / density).toInt(),
        )
    }
}

/** The columns chosen on [screen], or [AutoGridColumns]. */
data class GridScreenColumns(val screen: GridScreen, val columns: Int = AutoGridColumns)

/** The columns to show on [screen]; a screen without a choice of its own follows its width. */
fun ThumbnailSettings.columnsOn(screen: GridScreen?): Int = when {
    // Before any screen is known the stored count is all there is, and it belongs to the first one.
    !gridColumnsPerScreen || screen == null || gridScreens.isEmpty() -> gridColumns
    else -> gridScreens.firstOrNull { it.screen.matches(screen) }?.columns ?: AutoGridColumns
}

fun ThumbnailSettings.knowsScreen(screen: GridScreen): Boolean = gridScreens.any { it.screen.matches(screen) }

/** Stores a choice made on [screen]; the other screens keep theirs while each one has its own. */
fun ThumbnailSettings.withColumnsOn(screen: GridScreen?, columns: Int): ThumbnailSettings = copy(
    gridColumns = columns,
    gridScreens = if (gridColumnsPerScreen && screen != null) gridScreens.with(screen, columns) else gridScreens,
)

/** Remembers that the app was shown on [screen]. The first one takes the count chosen so far. */
fun ThumbnailSettings.withScreen(screen: GridScreen): ThumbnailSettings =
    if (knowsScreen(screen)) this
    else copy(gridScreens = gridScreens.with(screen, if (gridScreens.isEmpty()) gridColumns else AutoGridColumns))

/** Turns the per-screen counts on or off without changing what [screen] shows now. */
fun ThumbnailSettings.withColumnsPerScreen(enabled: Boolean, screen: GridScreen?): ThumbnailSettings {
    val shown = columnsOn(screen)
    return copy(gridColumnsPerScreen = enabled).withColumnsOn(screen, shown)
}

/**
 * Screens are not part of an export. Settings read from one keep this device's screens, unless they bring
 * another count: that one then belongs to the screen in use, like a count chosen before screens were told apart.
 */
internal fun ThumbnailSettings.withScreensOf(current: ThumbnailSettings): ThumbnailSettings =
    copy(gridScreens = if (gridColumns == current.gridColumns) current.gridScreens else emptyList())

private fun List<GridScreenColumns>.with(screen: GridScreen, columns: Int): List<GridScreenColumns> =
    (filterNot { it.screen.matches(screen) } + GridScreenColumns(screen, columns)).takeLast(MaxGridScreens)

private const val MaxGridScreens = 8

/** Stored as "shortPx,longPx,shortDp,columns" separated by ";". */
internal object GridScreensCodec {
    fun encode(screens: List<GridScreenColumns>): String =
        screens.joinToString(";") { "${it.screen.shortPx},${it.screen.longPx},${it.screen.shortDp},${it.columns}" }

    fun decode(value: String?): List<GridScreenColumns> = value.orEmpty().split(';').mapNotNull { entry ->
        val parts = entry.split(',').mapNotNull(String::toIntOrNull)
        if (parts.size != 4 || parts.take(3).any { it <= 0 }) return@mapNotNull null
        val columns = parts[3].takeIf { it == AutoGridColumns || it in MinGridColumns..MaxGridColumns } ?: AutoGridColumns
        GridScreenColumns(GridScreen(parts[0], parts[1], parts[2]), columns)
    }.takeLast(MaxGridScreens)
}
