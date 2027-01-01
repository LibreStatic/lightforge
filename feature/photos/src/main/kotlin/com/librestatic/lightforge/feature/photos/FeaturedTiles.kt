package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.librestatic.lightforge.core.designsystem.GalleryGridMetrics
import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia

/** What the Photos timeline needs beyond its rows; the app provides it once, above every screen. */
@Immutable
data class PhotosTimelineLook(
    /** Photos shown larger than the rest; empty while the setting is off. */
    val featured: Map<MediaKey, FeaturedSize> = emptyMap(),
    /** The library had photos last time, so a launch draws empty tiles instead of announcing it is getting ready. */
    val hadPhotos: Boolean = false,
    /** The app opened with the rows it showed last, so they are simply there instead of arriving one by one. */
    val opensReady: Boolean = false,
    val onFirstRows: FirstRowsListener? = null,
    /** The pictures come from afar, a small one first: a better one fades in over it. */
    val improving: Boolean = false,
    /** Pictures are not being fetched now, so a tile without one is only empty and not broken. */
    val waiting: Boolean = false,
)

val LocalPhotosTimelineLook = compositionLocalOf { PhotosTimelineLook() }

/** Grids with more columns are for scanning a whole month: their tiles stay equal. */
internal const val MaxFeaturedColumns = 8

/**
 * One row of a photo that takes several. The grid only knows rows of equal height, so a photo of [rows] rows is
 * [rows] items, each drawing its own strip of the same picture.
 */
data class FeaturedStrip(val row: Int, val columns: Int, val rows: Int)

/** A block with one featured photo and the regular tiles beside it, or above or below when it takes the full width. */
internal data class FeaturedShape(val width: Int, val height: Int) {
    /** Items the block uses, the featured one included, so it never leaves a hole. */
    fun items(columns: Int): Int = 1 + if (width == columns) columns else (columns - width) * height
}

/** Shapes to try for [media], best first. The last one always fits a row of [columns]. */
internal fun featuredShapes(media: TimelineMedia, size: FeaturedSize, columns: Int): List<FeaturedShape> {
    val square = FeaturedShape(2, 2)
    if (columns < 3 || size == FeaturedSize.Medium || media.width <= 0 || media.height <= 0) return listOf(square)
    val aspect = media.width.toFloat() / media.height
    val large = when {
        aspect >= 1.2f -> FeaturedShape(3, 2)
        aspect <= 1 / 1.2f -> FeaturedShape(2, 3)
        else -> FeaturedShape(3, 3)
    }
    return listOf(large, square)
}

/** Shows only [strip]'s row of [content], which is laid out at the size of the whole block; null leaves a regular tile as it is. */
@Composable
internal fun FeaturedStripWindow(strip: FeaturedStrip?, gap: Dp = GalleryGridMetrics.Gap, content: @Composable () -> Unit) {
    if (strip == null) { content(); return }
    // Screen readers and the keyboard meet the photo once, on its first row.
    val single = if (strip.row == 0) Modifier else Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {}
    Box(
        single
            .drawWithContent {
                // The strip also covers the gap below it, except on the last row.
                val below = if (strip.row == strip.rows - 1) 0f else gap.toPx()
                clipRect(bottom = size.height + below) { this@drawWithContent.drawContent() }
            }
            .layout { measurable, constraints ->
                val space = gap.roundToPx()
                val width = constraints.maxWidth
                val cell = (width - space * (strip.columns - 1)) / strip.columns
                val placeable = measurable.measure(Constraints.fixed(width, cell * strip.rows + space * (strip.rows - 1)))
                layout(width, cell) { placeable.place(0, -strip.row * (cell + space)) }
            },
        propagateMinConstraints = true,
    ) { content() }
}
