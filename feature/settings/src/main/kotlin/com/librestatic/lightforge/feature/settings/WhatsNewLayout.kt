package com.librestatic.lightforge.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** From this width the illustration goes beside the text. */
private val WideWindow = 600.dp

/** Below this height the dialog is tightened so that the buttons stay in sight. */
private val ShortWindow = 480.dp

/** Below this height, a small phone, the spaces around the page give up room to it. */
private val SnugWindow = 700.dp

private val MinDemoHeight = 72.dp
private val StackGap = 14.dp
private val ColumnGap = 32.dp

/** Keeps the text clear of the scroll bar. */
internal val PageEndPadding = 8.dp

/** The dialog's measures for a window of [width] by [height]. */
internal class NewsWindow(width: Dp, height: Dp) {
    val short = height < ShortWindow
    val twoColumns = width >= WideWindow || (short && width >= 560.dp)
    val snug = height < SnugWindow
    val margin = if (snug) 8.dp else 16.dp
    val cardWidth = when {
        short && twoColumns -> 840.dp
        twoColumns -> 720.dp
        else -> 380.dp
    }

    /** The illustration's share of two columns. Tall windows split them evenly; short ones favour the text. */
    private val demoShare = if (short) .3f else .5f

    /** The widths of illustration and text in a page [width] pixels wide. Side by side, equal ones meet on the fold. */
    fun Density.columns(width: Int): Pair<Int, Int> {
        if (!twoColumns) return width to width
        val free = width - ColumnGap.roundToPx()
        val demo = (free * demoShare).roundToInt()
        return demo to free - demo
    }
}

/**
 * The page's place in the card: as tall as the tallest feature page is in this window, language and font size, or
 * what is left for it if that is less. Only the texts are measured for it, once, before the first frame; the size of
 * an illustration follows from its width.
 */
@Composable
internal fun NewsPageArea(window: NewsWindow, modifier: Modifier = Modifier, page: @Composable () -> Unit) {
    val density = LocalDensity.current
    val locales = LocalConfiguration.current.locales
    // The last width measured and what came out, kept until the language or the sizes change.
    val cache = remember(density.density, density.fontScale, locales, window.twoColumns, window.short) { IntArray(2) }
    SubcomposeLayout(modifier) { constraints ->
        val width = constraints.maxWidth
        if (cache[0] != width) {
            val (demoWidth, textWidth) = with(window) { columns(width - PageEndPadding.roundToPx()) }
            val text = subcompose("measure") { Highlight.entries.forEach { NewsPageText(it) } }
                .maxOf { it.measure(Constraints(minWidth = textWidth, maxWidth = textWidth)).height }
            val demo = (demoWidth / DemoAspect).roundToInt()
            cache[0] = width
            cache[1] = if (window.twoColumns) maxOf(text, demo) else demo + StackGap.roundToPx() + text
        }
        val height = cache[1].coerceAtMost(constraints.maxHeight)
        val shown = subcompose("page", page).map { it.measure(Constraints.fixed(width, height)) }
        layout(width, height) { shown.forEach { it.place(0, 0) } }
    }
}

/**
 * A feature page in a space [height] tall. In one column it starts at the top and the illustration gives up height so
 * that the text fits; only past [MinDemoHeight] does the page scroll. Side by side, both are centred.
 */
@Composable
internal fun NewsFeaturePage(feature: Highlight, window: NewsWindow, height: Dp) {
    Layout(content = {
        GestureDemo(feature)
        NewsPageText(feature)
    }) { (demo, text), constraints ->
        val width = constraints.maxWidth
        val room = height.roundToPx()
        val (demoWidth, textWidth) = with(window) { columns(width) }
        val words = text.measure(Constraints(minWidth = textWidth, maxWidth = textWidth))
        val natural = (demoWidth / DemoAspect).roundToInt()
        if (window.twoColumns) {
            val picture = demo.measure(Constraints.fixed(demoWidth, natural))
            val total = maxOf(room, natural, words.height)
            layout(width, total) {
                picture.place(0, (total - natural) / 2)
                words.place(width - textWidth, (total - words.height) / 2)
            }
        } else {
            val gap = StackGap.roundToPx()
            val demoHeight = (room - words.height - gap).coerceIn(MinDemoHeight.roundToPx().coerceAtMost(natural), natural)
            val picture = demo.measure(Constraints.fixed((demoHeight * DemoAspect).roundToInt().coerceAtMost(width), demoHeight))
            layout(width, demoHeight + gap + words.height) {
                picture.place((width - picture.width) / 2, 0)
                words.place(0, demoHeight + gap)
            }
        }
    }
}
