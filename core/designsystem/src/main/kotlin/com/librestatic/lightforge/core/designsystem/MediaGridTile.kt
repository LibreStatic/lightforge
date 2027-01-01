package com.librestatic.lightforge.core.designsystem

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.preferences.AutoGridColumns
import com.librestatic.lightforge.core.preferences.GridScreen
import com.librestatic.lightforge.core.preferences.GridSpacing
import com.librestatic.lightforge.core.preferences.ThumbnailSettings
import com.librestatic.lightforge.core.preferences.columnsOn
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException

/**
 * Changes the app-wide "Show details" choice and remembers it. Provided once at the app root, next to
 * [LocalThumbnailTileSettings]; null where the choice cannot be changed, which hides [MediaTileDetailsMenuItem].
 */
val LocalMediaTileDetailsChange = staticCompositionLocalOf<((Boolean) -> Unit)?> { null }

/** Changes the app-wide "Show whole photos" choice and remembers it. Provided as above. */
val LocalMediaTileWholeChange = staticCompositionLocalOf<((Boolean) -> Unit)?> { null }

/** Remembers the number of columns chosen with two fingers, for every grid of photos on this screen. Provided as above. */
val LocalMediaGridColumnsChange = staticCompositionLocalOf<((Int) -> Unit)?> { null }

/** The stored thumbnail settings as the tiles read them on [screen]. */
fun ThumbnailSettings.tileSettings(screen: GridScreen? = null) = ThumbnailTileSettings(
    markFavorites = markFavorites,
    showFileType = showFileType,
    animateMedia = animateMedia,
    showDetails = showTileDetails,
    preferredColumns = columnsOn(screen).takeIf { it != AutoGridColumns },
    cropToFill = cropToFill,
    gap = when (spacing) {
        GridSpacing.None -> 0.dp
        GridSpacing.Small -> GalleryGridMetrics.Gap
        GridSpacing.Medium -> 6.dp
        GridSpacing.Large -> 12.dp
    },
    roundedCorners = roundedCorners,
)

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
        // The space between the photos makes them smaller, never fewer.
        val columns = settings.preferredColumns ?: mediaGridLayout(width).columns
        mediaGridLayout(width, gap = settings.gap, minColumns = columns, maxColumns = columns)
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
    /** From [wholePictureRatio], for tiles that show their picture whole; null while there is none. */
    pictureRatio: Float? = null,
    press: MediaTilePress? = null,
    picture: @Composable BoxScope.() -> Unit,
) {
    if (!details) {
        Box(modifier.fillMaxWidth().aspectRatio(1f).wholePicture(pictureRatio, press), content = picture)
        return
    }
    Card(Modifier.clip(CardDefaults.shape).then(modifier).fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).wholePicture(pictureRatio), content = picture)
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
 * A photo or video in a grid: [MediaTileFrame] around [MediaTileVisuals], the selection marks and an optional
 * [status]. Use it for any grid that is not the Photos timeline. Input and semantics stay in [modifier]
 * (see [mediaTileInput] and [mediaTileSemantics]), because each surface opens and selects in its own way.
 *
 * @param title the file name, shown in the detailed view only. The spoken description must include it.
 * @param supportingText one more line for the detailed view, such as the date or the size. Null keeps the
 *   line empty so the row stays even; pass [supportingLines] 0 when no tile of the grid has one.
 * @param status a [MediaTileStatusBadge] with what the person needs to act: days left in the trash, already
 *   imported, damaged file. It is shown in both views.
 * @param onAffordanceToggle makes the empty circle shown on hover start a selection.
 * @param overlay drawn over everything, for a context menu.
 */
@Composable
fun MediaGridTile(
    mediaKey: MediaKey?,
    kind: MediaKind,
    title: String,
    displayName: String?,
    isFavorite: Boolean,
    durationMillis: Long,
    bitmap: Bitmap?,
    sizePx: Int,
    modifier: Modifier = Modifier,
    details: Boolean = LocalThumbnailTileSettings.current.showDetails,
    supportingText: String? = null,
    supportingLines: Int = 1,
    isArchived: Boolean = false,
    detailsPending: Boolean = false,
    selected: Boolean = false,
    selectionOrder: Int? = null,
    selecting: Boolean = false,
    hovered: Boolean = false,
    onAffordanceToggle: (() -> Unit)? = null,
    placeholderIcon: ImageVector? = null,
    /** The picture could not be read, see [rememberMediaTilePicture]. */
    failed: Boolean = false,
    status: (@Composable () -> Unit)? = null,
    press: MediaTilePress? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    MediaTileFrame(
        title = title,
        modifier = modifier,
        details = details,
        supportingLines = supportingLines,
        supporting = {
            Text(
                supportingText.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = supportingLines.coerceAtLeast(1),
                overflow = TextOverflow.Ellipsis,
            )
        },
        pictureRatio = wholePictureRatio(bitmap),
        press = press,
    ) {
        MediaTileVisuals(
            mediaKey = mediaKey,
            kind = kind,
            displayName = displayName,
            isFavorite = isFavorite,
            durationMillis = durationMillis,
            bitmap = bitmap,
            sizePx = sizePx,
            cropToFill = LocalThumbnailTileSettings.current.cropToFill,
            isArchived = isArchived,
            detailsPending = detailsPending,
            placeholderIcon = placeholderIcon,
            failed = failed,
            status = status,
            marked = selected || selecting || hovered,
        )
        MediaSelectionOverlay(selected, order = selectionOrder, shape = mediaTileShape())
        MediaSelectionAffordance(
            visible = !selected && (selecting || hovered),
            onToggle = if (selecting) null else onAffordanceToggle,
        )
        overlay()
    }
}

/** The place of a tile whose item has not been read yet, with the height the tile will have. */
@Composable
fun MediaGridTilePlaceholder(
    modifier: Modifier = Modifier,
    details: Boolean = LocalThumbnailTileSettings.current.showDetails,
    supportingLines: Int = 1,
) {
    MediaTileFrame(title = "", modifier = modifier, details = details, supportingLines = supportingLines) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)))
    }
}

/** What a [MediaTileStatusBadge] is about, which picks its colors. */
enum class MediaTileStatusTone {
    /** A fact, such as the days left in the trash. */
    Neutral,

    /** Something already done or new, such as an imported photo. */
    Info,

    /** The file cannot be used: damaged, missing or of an unknown type. */
    Problem,
}

/**
 * A small label over the bottom start corner of a tile. It has no semantics of its own: add its [text] to the
 * description of the tile. Pass it as the `status` of [MediaGridTile] or [MediaTileVisuals], which keep it
 * clear of the video length.
 *
 * On a tile too narrow for [text] the badge shows [compactText], or [compactIcon] alone. Give one of them to every
 * status, because the person can choose many columns.
 */
@Composable
fun MediaTileStatusBadge(
    text: String?,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: MediaTileStatusTone = MediaTileStatusTone.Neutral,
    compactText: String? = null,
    compactIcon: ImageVector? = icon,
) {
    val compact: (@Composable () -> Unit)? = if (compactText == null && compactIcon == null) null else {
        {
            TileBadgeFontScale(maxScale = 1f) {
                StatusLabel(compactText, compactIcon.takeIf { compactText == null }, tone, maxLines = 1, sidePadding = 3.dp)
            }
        }
    }
    // Two lines, because "3 days …" loses the unit of the number at large font sizes.
    TileBadgeFit(modifier.clearAndSetSemantics { }, lines = 2, compact = compact) {
        TileBadgeFontScale { StatusLabel(text, icon, tone, maxLines = 2, sidePadding = 5.dp) }
    }
}

@Composable
private fun StatusLabel(text: String?, icon: ImageVector?, tone: MediaTileStatusTone, maxLines: Int, sidePadding: Dp) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = when (tone) {
            MediaTileStatusTone.Neutral -> colors.surfaceContainerHighest
            MediaTileStatusTone.Info -> colors.secondaryContainer
            MediaTileStatusTone.Problem -> colors.errorContainer
        },
        contentColor = when (tone) {
            MediaTileStatusTone.Neutral -> colors.onSurface
            MediaTileStatusTone.Info -> colors.onSecondaryContainer
            MediaTileStatusTone.Problem -> colors.onErrorContainer
        },
        shape = GalleryShapes.Badge,
    ) {
        Row(
            Modifier.padding(horizontal = sidePadding, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            if (text != null) {
                Text(text, style = MaterialTheme.typography.labelSmall, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * The menu row that turns the detailed view on or off for the whole app. Put it in the overflow or view menu
 * of a screen whose grid follows the choice, inside a [GalleryDropdownMenu]; [onDone] closes that menu. The row for
 * whole photos comes before it, unless the grid has no [pictures].
 */
@Composable
fun MediaTileDetailsMenuItem(pictures: Boolean = true, onDone: () -> Unit) {
    if (pictures) MediaTileWholeMenuItem(onDone)
    val change = LocalMediaTileDetailsChange.current ?: return
    val shown = LocalThumbnailTileSettings.current.showDetails
    GalleryMenuItem(
        text = stringResource(R.string.media_tile_show_details),
        onClick = { onDone(); change(!shown) },
        icon = GalleryIcons.Info,
        checked = shown,
        testTag = MediaTileDetailsMenuItemTag,
    )
}

const val MediaTileDetailsMenuItemTag = "tile-details-toggle"

/** The menu row for showing photos whole or cut to a square, for the menus without [MediaTileDetailsMenuItem]. */
@Composable
fun MediaTileWholeMenuItem(onDone: () -> Unit) {
    val change = LocalMediaTileWholeChange.current ?: return
    val whole = !LocalThumbnailTileSettings.current.cropToFill
    GalleryMenuItem(
        text = stringResource(R.string.media_tile_whole),
        onClick = { onDone(); change(!whole) },
        icon = GalleryIcons.Image,
        checked = whole,
        testTag = MediaTileWholeMenuItemTag,
    )
}

const val MediaTileWholeMenuItemTag = "tile-whole-toggle"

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

/** The picture of a tile, or [failed] when the file has none that can be read. */
data class MediaTilePicture(val bitmap: Bitmap?, val failed: Boolean = false)

/** The picture of a tile: what is in memory at once, then the loaded one. */
@Composable
fun rememberMediaTilePicture(loader: ThumbnailLoader?, request: ThumbnailRequest): MediaTilePicture {
    val picture by produceState(
        MediaTilePicture(loader?.cached(request) ?: loader?.saved(request.mediaKey)),
        request,
        loader,
    ) {
        if (loader == null) return@produceState
        val ready = loader.cached(request)
        if (ready != null) {
            value = MediaTilePicture(ready)
            return@produceState
        }
        value = try { MediaTilePicture(loader.load(request)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { value.copy(failed = true) }
    }
    return picture
}

/**
 * The picture of an album or folder [cover], whose version is not known: any size in memory at once, then the loaded
 * one. Without a cover there is no picture, which is not a failure.
 */
@Composable
fun rememberCoverPicture(loader: ThumbnailLoader?, cover: MediaKey?, sizePx: Int = 256): MediaTilePicture {
    val request = cover?.let { ThumbnailRequest(it, 0, sizePx, sizePx) }
    fun inMemory() = request?.let { loader?.cached(it) ?: loader?.bestCached(it.mediaKey, it.generationModified) }
    val picture by produceState(MediaTilePicture(inMemory()), request, loader) {
        if (request == null || loader == null) {
            value = MediaTilePicture(null)
            return@produceState
        }
        value = try { MediaTilePicture(loader.load(request)) }
        catch (cancelled: CancellationException) { throw cancelled }
        // Not the picture on screen, which may be the one of the previous cover.
        catch (_: Exception) { MediaTilePicture(inMemory(), failed = true) }
    }
    return picture
}
