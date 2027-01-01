package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp

// Photo grids that share a page or a scroll with other content.

/**
 * Side padding for a full-width item (filters, a notice) inside a grid of photos, so its text keeps the page
 * margin while the photos run from edge to edge.
 */
val MediaGridLayout.headerInset: Dp get() = (GallerySpacing.Lg - startPadding).coerceAtLeast(0.dp)

/**
 * The columns and gap of Photos for a section of photos [width] wide, inside margins the page already has.
 * [pageWidth] is the width of the page or pane with those margins: it decides the column count, so the same phone
 * shows as many photos per row here as in Photos.
 */
fun mediaTileSectionLayout(
    width: Dp,
    pageWidth: Dp,
    settings: ThumbnailTileSettings,
    details: Boolean = false,
): MediaGridLayout =
    if (details) {
        mediaTileGridLayout(width, settings, details = true, detailsGutter = 0.dp)
    } else {
        val columns = mediaTileGridLayout(pageWidth, settings, details = false).columns
        mediaGridLayout(width, gap = settings.gap, edgePadding = 0.dp, minColumns = columns, maxColumns = columns)
    }

/**
 * Brings a row of photos closer to the row above it in a list whose items stand [listSpacing] apart, so that
 * only [gap] is left between them. Use it on every row of a section except the first.
 */
fun Modifier.mediaGridRowSpacing(listSpacing: Dp, gap: Dp): Modifier = layout { measurable, constraints ->
    val row = measurable.measure(constraints)
    val pull = (listSpacing - gap).roundToPx().coerceIn(0, row.height)
    layout(row.width, row.height - pull) { row.placeRelative(0, -pull) }
}
