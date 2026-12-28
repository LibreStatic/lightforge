package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * The geometry of a grid of photos and videos at [width]. The simple view is the Photos grid: same margins,
 * gap and column count, however few items there are. The detailed view needs room for text, so it follows the
 * width only and stands its cards apart inside [detailsGutter].
 */
fun mediaTileGridLayout(
    width: Dp,
    settings: ThumbnailTileSettings,
    details: Boolean = settings.showDetails,
    itemCount: Int? = null,
    detailsGutter: Dp = maxOf(GallerySpacing.Lg, galleryAdaptiveLayoutInfo(width).gutter),
): MediaGridLayout =
    if (details) {
        mediaGridLayout(width, gap = GallerySpacing.Sm, edgePadding = detailsGutter, itemCount = itemCount)
    } else {
        mediaGridLayout(
            width,
            minColumns = settings.preferredColumns ?: AdaptiveMediaGridDefaults.MinColumns,
            maxColumns = settings.preferredColumns ?: AdaptiveMediaGridDefaults.MaxColumns,
        )
    }

/**
 * The outside of a grid tile, the same for every surface. The simple view is only the square [picture], as in
 * Photos. The detailed view is a card with the picture, two lines for [title] and [supportingLines] lines for
 * [supporting]; the lines always take their full space, so every tile of a row has the same height whatever
 * its texts are and at any font size.
 *
 * [modifier] carries what makes the whole tile work: test tag, semantics, input and drag. The simple view shows
 * no text, so the semantics must say the name and whatever else the detailed view shows.
 *
 * @param supportingLines use the same number for all the tiles of a grid; 0 when none of them has a second text.
 */
@Composable
fun MediaTileFrame(
    title: String,
    modifier: Modifier = Modifier,
    details: Boolean = LocalThumbnailTileSettings.current.showDetails,
    supportingLines: Int = 1,
    supporting: @Composable () -> Unit = {},
    picture: @Composable BoxScope.() -> Unit,
) {
    if (!details) {
        Box(modifier.fillMaxWidth().aspectRatio(1f).clip(GalleryShapes.Thumbnail), content = picture)
        return
    }
    Card(Modifier.clip(CardDefaults.shape).then(modifier).fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(GalleryShapes.Thumbnail), content = picture)
        ReservedLinesText(
            title,
            style = MaterialTheme.typography.bodyMedium,
            lines = 2,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = if (supportingLines > 0) 2.dp else 8.dp),
        )
        if (supportingLines > 0) {
            Box(
                Modifier
                    .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                    .fillMaxWidth()
                    .height(reservedLinesHeight(MaterialTheme.typography.bodySmall, supportingLines)),
            ) {
                Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)) { supporting() }
            }
        }
    }
}

/**
 * Text that always takes the height of [lines] lines and ends in an ellipsis when it needs more. Cards with a
 * name (albums, folders, people) use it for the name and the subtitle, with an empty [text] when there is no
 * subtitle, so all the cards of a row have the same height.
 */
@Composable
fun ReservedLinesText(
    text: String,
    style: TextStyle,
    lines: Int,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
) {
    Box(modifier.fillMaxWidth().height(reservedLinesHeight(style, lines))) {
        Text(
            text,
            // Unbounded: a rounding difference of one pixel must not drop the last line.
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true),
            color = color,
            style = style,
            textAlign = textAlign,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The height of [lines] full lines of [style]. Used instead of `minLines`, whose measurement Compose caches
 * without the font size setting: after changing that setting it reserved the old height until a restart.
 */
@Composable
fun reservedLinesHeight(style: TextStyle, lines: Int): Dp = with(LocalDensity.current) {
    // Text keeps the line height in proportion to the font size, also where large sizes grow less than small ones.
    (ceil(style.fontSize.toPx() * (style.lineHeight.value / style.fontSize.value)) * lines).toDp()
}
