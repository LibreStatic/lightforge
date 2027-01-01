package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.unit.Dp
import com.librestatic.lightforge.core.model.RawFormats
import android.content.ContentUris
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.provider.MediaStore
import android.widget.ImageView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How every grid draws its tiles, from the thumbnail settings. Provided once at the app root; see
 * ThumbnailSettings.tileSettings.
 */
data class ThumbnailTileSettings(
    val markFavorites: Boolean = true,
    val showFileType: Boolean = true,
    val animateMedia: Boolean = false,
    /** The detailed view: the file name and a second line under each tile. Off is the plain look of Photos. */
    val showDetails: Boolean = false,
    /** The column count chosen for Photos; null follows the width. */
    val preferredColumns: Int? = null,
    val cropToFill: Boolean = true,
    /** Between the photos of a grid. */
    val gap: Dp = GalleryGridMetrics.Gap,
    val roundedCorners: Boolean = false,
)

val LocalThumbnailTileSettings = staticCompositionLocalOf { ThumbnailTileSettings() }

/**
 * Short file type label for a grid tile, or null for the everyday formats (JPEG photos, MP4
 * videos) so only formats worth noticing carry a badge.
 */
fun mediaFileTypeLabel(displayName: String?, isVideo: Boolean): String? {
    val extension = displayName?.substringAfterLast('.', "")?.lowercase().orEmpty()
    if (extension.isEmpty()) return null
    if (isVideo) return when (extension) {
        "mp4", "m4v" -> null
        "mov", "webm", "mkv", "3gp", "avi" -> extension.uppercase()
        else -> null
    }
    return when (extension) {
        "jpg", "jpeg", "jpe" -> null
        "gif", "png", "webp", "avif", "jxl", "bmp" -> extension.uppercase()
        "heic", "heif" -> "HEIC"
        "tif", "tiff" -> "TIFF"
        in RawFormats.extensions -> "RAW"
        else -> null
    }
}

/**
 * Limits how much the font size setting enlarges the words drawn over a tile. The tile itself does not grow, so
 * at the largest sizes a badge would cover the picture, break words and run under the selection mark. The same
 * words are in the spoken description and, for most of them, in the detailed view at full size.
 */
@Composable
fun TileBadgeFontScale(maxScale: Float = 1.3f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides if (density.fontScale > maxScale) Density(density.density, maxScale) else density,
        content = content,
    )
}

/**
 * Draws [full] when it can be read whole in the width there is, in up to [lines] lines, and [compact] when it
 * cannot: with many columns a tile has no room for "13 days left", and "13 d…" would say nothing. Where not even
 * [compact] fits, an [optional] badge is left out instead of drawn as a sliver.
 */
@Composable
fun TileBadgeFit(
    modifier: Modifier = Modifier,
    lines: Int = 1,
    optional: Boolean = false,
    compact: (@Composable () -> Unit)?,
    full: @Composable () -> Unit,
) {
    Layout(contents = listOf(full, compact ?: {}), modifier = modifier) { (fullItems, compactItems), constraints ->
        val whole = fullItems.first()
        val short = compactItems.firstOrNull()
        val fits = short == null || tileBadgeFits(
            longestWord = whole.minIntrinsicWidth(constraints.maxHeight),
            oneLine = whole.maxIntrinsicWidth(constraints.maxHeight),
            available = constraints.maxWidth,
            lines = lines,
        )
        val chosen = if (fits) whole else short
        if (optional && chosen.minIntrinsicWidth(constraints.maxHeight) > constraints.maxWidth) return@Layout layout(0, 0) {}
        val badge = chosen.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(badge.width, badge.height) { badge.placeRelative(0, 0) }
    }
}

/** Whether a text [oneLine] wide fits in [available] without cutting or breaking a word. A first line can waste at most one word. */
internal fun tileBadgeFits(longestWord: Int, oneLine: Int, available: Int, lines: Int): Boolean =
    oneLine <= available || (lines > 1 && longestWord <= available && oneLine <= available * 2 - longestWord)

/** True for names whose content may be animated (GIF, WebP) and worth decoding as such. */
fun isAnimatableMediaName(displayName: String?): Boolean {
    val extension = displayName?.substringAfterLast('.', "")?.lowercase() ?: return false
    return extension == "gif" || extension == "webp"
}

fun mediaStoreImageUri(volumeName: String, mediaStoreId: Long): Uri =
    ContentUris.withAppendedId((if (com.librestatic.lightforge.core.model.MislabelledMedia.indexedAsVideo(volumeName, mediaStoreId, false)) MediaStore.Video.Media.getContentUri(volumeName)
            else MediaStore.Images.Media.getContentUri(volumeName)), mediaStoreId)

/**
 * Favorite heart, file type and "Archived" badges for the top-start corner of a grid tile. The
 * archived badge is not a display preference: surfaces that mix archived items in always show it.
 */
@Composable
fun MediaTileBadges(
    isFavorite: Boolean,
    displayName: String?,
    isVideo: Boolean,
    modifier: Modifier = Modifier,
    isArchived: Boolean = false,
    /** Among the photos of the device; like the archived one, it always shows. */
    onServer: Boolean = false,
) {
    val settings = LocalThumbnailTileSettings.current
    val showFavorite = settings.markFavorites && isFavorite
    val typeLabel = if (settings.showFileType) mediaFileTypeLabel(displayName, isVideo) else null
    if (!showFavorite && typeLabel == null && !isArchived && !onServer) return
    TileBadgeFontScale { BadgeRow(modifier) {
        if (isArchived) {
            val label = stringResource(R.string.media_tile_archived)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.clearAndSetSemantics { contentDescription = label },
            ) {
                Text(label, Modifier.padding(horizontal = 5.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
        if (onServer) {
            val description = stringResource(R.string.media_tile_on_server)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.clearAndSetSemantics { contentDescription = description },
            ) {
                Icon(GalleryIcons.Server, contentDescription = null, modifier = Modifier.padding(3.dp).size(14.dp))
            }
        }
        if (showFavorite) {
            val description = stringResource(R.string.media_tile_favorite_description)
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.clearAndSetSemantics { contentDescription = description },
            ) {
                Icon(GalleryIconHeart, contentDescription = null, modifier = Modifier.padding(3.dp).size(14.dp))
            }
        }
        if (typeLabel != null) {
            val description = stringResource(R.string.media_tile_file_type_description, typeLabel)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.layoutId(FileTypeBadge).clearAndSetSemantics { contentDescription = description },
            ) {
                Text(typeLabel, Modifier.padding(horizontal = 5.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
    } }
}

private const val FileTypeBadge = "file-type"

/** The badges in a line. On a narrow picture the last ones give way: a cut badge would say nothing. */
@Composable
private fun BadgeRow(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { badges, constraints ->
        val gap = 4.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        var end = 0
        val shown = badges.takeWhile { badge ->
            val start = if (end == 0) 0 else end + gap
            // The first one shows even on a sliver, but not the word of the file type, which would break in two.
            val fits = start == 0 && badge.layoutId != FileTypeBadge ||
                start + badge.maxIntrinsicWidth(constraints.maxHeight) <= constraints.maxWidth
            if (fits) end = start + badge.maxIntrinsicWidth(constraints.maxHeight)
            fits
        }.map { it.measure(loose) }
        val height = shown.maxOfOrNull { it.height } ?: 0
        layout((shown.sumOf { it.width } + gap * (shown.size - 1).coerceAtLeast(0)).coerceAtMost(constraints.maxWidth), height) {
            var x = 0
            shown.forEach {
                it.placeRelative(x, (height - it.height) / 2)
                x += it.width + gap
            }
        }
    }
}

/**
 * Appends the visible badges to a tile's own accessibility label ("Photo" -> "Photo, PNG,
 * Favorite") so a tile that clears its descendants' semantics still announces them as one node.
 * [supportingText] is the second line of the detailed view, added only while that view shows it.
 */
@Composable
fun mediaTileDescription(
    base: String,
    isFavorite: Boolean,
    displayName: String?,
    isVideo: Boolean,
    isArchived: Boolean = false,
    supportingText: String? = null,
    failed: Boolean = false,
    onServer: Boolean = false,
): String {
    val settings = LocalThumbnailTileSettings.current
    val parts = buildList {
        add(base)
        if (settings.showFileType) mediaFileTypeLabel(displayName, isVideo)?.let(::add)
        if (settings.markFavorites && isFavorite) add(stringResource(R.string.media_tile_favorite_description))
        if (isArchived) add(stringResource(R.string.media_tile_archived))
        if (onServer) add(stringResource(R.string.media_tile_on_server))
        // A video without a picture may still play.
        if (failed && !isVideo) add(stringResource(R.string.media_tile_broken))
        if (settings.showDetails && !supportingText.isNullOrBlank()) add(supportingText)
    }
    return parts.joinToString(", ")
}

/** At most this many grid tiles decode and play an animation at once. */
private const val MaxAnimatedTiles = 4
private val animatedTilePermits = Semaphore(MaxAnimatedTiles)

/**
 * Plays a GIF/WebP over its static thumbnail when "Animate GIF and WebP" is on. Only tiles that
 * are laid out on screen take one of [MaxAnimatedTiles] permits, and frames decode at tile size.
 */
@Composable
fun AnimatedMediaTile(
    uri: Uri,
    displayName: String?,
    sizePx: Int,
    modifier: Modifier = Modifier,
) {
    if (!LocalThumbnailTileSettings.current.animateMedia || !isAnimatableMediaName(displayName)) return
    val resolver = LocalContext.current.contentResolver
    var visible by remember(uri) { mutableStateOf(false) }
    var drawable by remember(uri) { mutableStateOf<AnimatedImageDrawable?>(null) }
    LaunchedEffect(uri, sizePx, visible) {
        if (!visible) return@LaunchedEffect
        animatedTilePermits.withPermit {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    ImageDecoder.decodeDrawable(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                        val shortSide = min(info.size.width, info.size.height).coerceAtLeast(1)
                        val scale = sizePx.toFloat() / shortSide
                        if (scale < 1f) {
                            decoder.setTargetSize(
                                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                                (info.size.height * scale).roundToInt().coerceAtLeast(1),
                            )
                        }
                    }
                }.getOrNull()
            } as? AnimatedImageDrawable ?: return@withPermit
            drawable = decoded
            try {
                awaitCancellation()
            } finally {
                decoded.stop()
                drawable = null
            }
        }
    }
    Box(
        modifier.fillMaxSize().onGloballyPositioned { coordinates ->
            visible = coordinates.isAttached && !coordinates.boundsInWindow().isEmpty
        },
    ) {
        drawable?.let { animated ->
            AndroidView(
                factory = { context -> ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                update = { view ->
                    if (view.drawable !== animated) view.setImageDrawable(animated)
                    animated.start()
                },
                onRelease = { view -> view.setImageDrawable(null) },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
