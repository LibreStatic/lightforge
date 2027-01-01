package com.librestatic.lightforge.core.designsystem

import android.graphics.Bitmap
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt

/**
 * The room that the marks over a picture always have. A panorama or a tall screenshot can be thinner than its video
 * length or the selection circle; those then go past its edges instead of being cut.
 */
val WholePictureMinSide: Dp = 44.dp

/** Width over height of the picture of a tile that shows it whole; null for a tile that its picture fills. */
@Composable
fun wholePictureRatio(bitmap: Bitmap?): Float? =
    if (LocalThumbnailTileSettings.current.cropToFill) null else bitmap?.ratio()

internal fun Bitmap.ratio(): Float? = if (width > 0 && height > 0) width.toFloat() / height else null

/** The corners of a photo or folder in a grid, as chosen in the settings. */
@Composable
fun mediaTileShape(): Shape = if (LocalThumbnailTileSettings.current.roundedCorners) RoundedTile else GalleryShapes.Thumbnail

private val RoundedTile = RoundedCornerShape(10.dp)

/** The size of a picture with this [ratio] inside [cell], at least [minSide] on each side where the cell allows it. */
fun wholePictureSize(cell: IntSize, ratio: Float, minSide: Int): IntSize {
    val byWidth = cell.width / ratio
    val width = if (byWidth <= cell.height) cell.width else (cell.height * ratio).roundToInt()
    val height = if (byWidth <= cell.height) byWidth.roundToInt() else cell.height
    return IntSize(
        width.coerceIn(minSide.coerceAtMost(cell.width), cell.width),
        height.coerceIn(minSide.coerceAtMost(cell.height), cell.height),
    )
}

/**
 * Goes last in the modifiers of a cell. With a [ratio], what is inside takes the size of the picture in the middle of
 * the cell, and the corners, the selection and the [press] go with it, while the modifiers before it still have the
 * whole cell. It is one more step of the same measure, not another layout.
 */
@Composable
fun Modifier.wholePicture(ratio: Float?, press: MediaTilePress? = null): Modifier {
    val placed =
        if (ratio == null) this
        else layout { measurable, constraints ->
            val cell = IntSize(constraints.maxWidth, constraints.maxHeight)
            val size = wholePictureSize(cell, ratio, WholePictureMinSide.roundToPx())
            val picture = measurable.measure(Constraints.fixed(size.width, size.height))
            layout(cell.width, cell.height) { picture.place((cell.width - size.width) / 2, (cell.height - size.height) / 2) }
        }
    val clipped = placed.clip(mediaTileShape())
    // The cell shows the press by itself when its picture fills it to the corners.
    return if (press == null || press.indication != null) clipped else clipped.indication(press.source, LocalIndication.current)
}

/** Where the picture goes inside [wholePicture]: all of it, or less for a very thin one, which keeps its own corners. */
@Composable
fun BoxScope.wholePicturePlace(ratio: Float?): Modifier =
    if (ratio == null) Modifier.fillMaxSize()
    else Modifier.align(Alignment.Center).aspectRatio(ratio).clip(mediaTileShape())

/** On a low picture that is [marked] with a selection circle, the video length goes beside the circle. */
fun Modifier.videoLengthPadding(whole: Boolean, marked: Boolean, edge: Dp = 6.dp): Modifier =
    if (!whole || !marked) padding(edge)
    else layout { measurable, constraints ->
        val side = edge.roundToPx()
        val low = constraints.maxHeight < 64.dp.roundToPx() && constraints.maxWidth > constraints.maxHeight
        val end = if (low) 40.dp.roundToPx() else side
        val length = measurable.measure(constraints.offset(-side - end, -2 * side).copy(minWidth = 0, minHeight = 0))
        layout(length.width + side + end, length.height + 2 * side) { length.placeRelative(side, side) }
    }

/**
 * The press, focus and hover of a tile. Give [source] and [indication] to the `clickable` of the cell, and this to
 * [MediaTileFrame] or [MediaGridTile]: where pictures are shown whole they mark the picture and not the empty cell.
 */
@Immutable
class MediaTilePress internal constructor(val source: MutableInteractionSource, val indication: Indication?)

@Composable
fun rememberMediaTilePress(
    details: Boolean = LocalThumbnailTileSettings.current.showDetails,
    source: MutableInteractionSource = remember { MutableInteractionSource() },
): MediaTilePress {
    val settings = LocalThumbnailTileSettings.current
    // The card of the detailed view is what is pressed there.
    val indication = if (details || settings.cropToFill && !settings.roundedCorners) LocalIndication.current else null
    return remember(source, indication) { MediaTilePress(source, indication) }
}
