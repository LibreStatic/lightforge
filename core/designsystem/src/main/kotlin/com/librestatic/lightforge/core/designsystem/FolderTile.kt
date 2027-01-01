package com.librestatic.lightforge.core.designsystem

import android.graphics.Bitmap
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * A folder among photos, on the device or on a server: a square like theirs, from edge to edge, that the folder fills.
 * Its newest pictures stick out of it as a small fan of sheets, and its name is on its front. It is complete from the
 * start, and the pictures come later into their place, so nothing moves.
 *
 * [modifier] carries the test tag, the semantics and the input, as in [MediaTileFrame]: what is written on the tile
 * may not fit, so the semantics must say the name and the [facts].
 */
@Composable
fun <T : Any> FolderTile(
    name: String,
    /** Its newest pictures, or null while nothing is known about what the folder has. */
    previews: List<T>?,
    /** The picture of one of them, once it is here. */
    picture: @Composable (T) -> Bitmap?,
    modifier: Modifier = Modifier,
    /** Which folder this is: another one in the same place must not start with the pictures of the one before. */
    identity: Any = name,
    link: Boolean = false,
    /** It cannot be opened now. */
    dimmed: Boolean = false,
    /** Where it is, when that is not plain to see. */
    below: String? = null,
    /** How many things it has and from when. Only the detailed view has room for it. */
    facts: String? = null,
    /** The same number in every tile of a grid. */
    supportingLines: Int = 1,
    icon: ImageVector = GalleryIcons.Folder,
    selected: Boolean = false,
    selecting: Boolean = false,
    hovered: Boolean = false,
    onAffordanceToggle: (() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val details = LocalThumbnailTileSettings.current.showDetails
    MediaTileFrame(
        title = name,
        modifier = modifier,
        supportingLines = supportingLines,
        supporting = {
            Column {
                val color = MaterialTheme.colorScheme.onSurfaceVariant
                val style = MaterialTheme.typography.bodySmall
                if (below != null) Text(below, maxLines = 1, overflow = TextOverflow.StartEllipsis, style = style, color = color)
                if (facts != null) {
                    Text(
                        facts, maxLines = (supportingLines - if (below != null) 1 else 0).coerceAtLeast(1),
                        overflow = TextOverflow.Ellipsis, style = style, color = color,
                    )
                }
            }
        },
    ) {
        BoxWithConstraints(
            Modifier.matchParentSize().background(MaterialTheme.colorScheme.surfaceContainerHigh).alpha(if (dimmed) 0.5f else 1f)
        ) {
            val roomy = maxWidth >= 110.dp
            val title = if (roomy) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelSmall
            val small = MaterialTheme.typography.labelSmall
            // In a very small one a second line would leave no folder; whoever listens still hears it.
            val where = below?.takeIf { maxWidth >= 88.dp }
            val front =
                if (details) maxHeight * FrontHeight
                else with(LocalDensity.current) {
                    minOf(maxHeight * 0.45f, title.lineHeight.toDp() + (if (where != null) small.lineHeight.toDp() else 0.dp) + if (roomy) 6.dp else 2.dp)
                }
            key(identity) { FolderDrawing(link, previews, front, icon, picture) }
            if (!details) {
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(front).padding(horizontal = if (roomy) 6.dp else 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val color = MaterialTheme.colorScheme.onSecondaryContainer
                    Text(name, color = color, style = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (where != null) Text(where, color = color, style = small, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                }
            }
        }
        if (selected) MediaSelectionOverlay(selected = true, modifier = Modifier.matchParentSize())
        else MediaSelectionAffordance(visible = selecting || hovered, onToggle = onAffordanceToggle.takeIf { !selecting })
        overlay()
    }
}

/** The back of the folder, the photos and, over their lower edge, the [front] of the folder. */
@Composable
private fun <T : Any> BoxWithConstraintsScope.FolderDrawing(
    link: Boolean,
    refs: List<T>?,
    front: Dp,
    /** On an empty folder, or on one that is known by it, such as a memory card. */
    icon: ImageVector,
    picture: @Composable (T) -> Bitmap?,
) {
    val frontColor = MaterialTheme.colorScheme.secondaryContainer
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    // What is left for the photos; their lower edge is behind the front.
    val room = maxHeight - front
    Box(
        Modifier.fillMaxSize().padding(top = maxHeight * BackTop).clip(FolderShape)
            .background(content.copy(alpha = 0.24f).compositeOver(frontColor))
    )
    // Each sheet has its own place, whatever the number of them, so that one that arrives does not move the others.
    // In the smallest tiles a fan is only noise.
    for (index in (if (maxWidth < SingleSheetBelow) 0..0 else FolderSheets.indices).reversed()) {
        val place = FolderSheets[index]
        FolderSheet(
            refs?.getOrNull(index),
            // While it is not known, a couple of blank ones.
            there = refs?.let { index < it.size } ?: (index < 2),
            place.turned,
            picture,
            Modifier.align(Alignment.TopCenter).offset(x = maxWidth * place.x, y = maxHeight * place.y)
                .size(maxWidth * SheetWidth * place.size, (room - maxHeight * place.y + 6.dp) * place.size),
        )
    }
    // Over the sheets, with its shade on them and a light upper edge, so that they are seen to be inside.
    val shade = MaterialTheme.colorScheme.scrim
    Box(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = front).height(6.dp)
            .background(Brush.verticalGradient(listOf(shade.copy(alpha = 0f), shade.copy(alpha = 0.3f))))
    )
    val lip = if (frontColor.luminance() > 0.5f) MaterialTheme.colorScheme.surface else content.copy(alpha = 0.55f)
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(front).background(frontColor)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(lip))
    }
    if (link) {
        val badge = minOf(40.dp, room * 0.6f)
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = (room + maxHeight * (BackTop + TabHeight) - badge) / 2).size(badge)
                .clip(CircleShape).background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(GalleryIcons.Link, contentDescription = null, Modifier.size(badge * 0.65f), tint = MaterialTheme.colorScheme.onSurface)
        }
    } else if (refs?.isEmpty() == true) {
        val glyph = minOf(32.dp, room * 0.45f)
        Icon(
            icon,
            contentDescription = null,
            Modifier.align(Alignment.TopCenter).offset(y = (room + maxHeight * (BackTop + TabHeight) - glyph) / 2).size(glyph),
            tint = content,
        )
    }
}

/** A photo as a sheet of paper, blank until the photo is here. */
@Composable
private fun <T : Any> FolderSheet(
    ref: T?,
    there: Boolean,
    turned: Float,
    picture: @Composable (T) -> Bitmap?,
    modifier: Modifier,
) {
    val spec: FiniteAnimationSpec<Float> = if (rememberGalleryReducedMotion()) snap() else tween()
    val seen by animateFloatAsState(if (there) 1f else 0f, spec, label = "folder-sheet")
    if (seen == 0f) return
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier
            .graphicsLayer {
                alpha = seen
                rotationZ = turned
                shadowElevation = 2.dp.toPx()
                this.shape = shape
                clip = true
            }
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        if (ref != null) {
            key(ref) {
                val bitmap = picture(ref)
                val shown by animateFloatAsState(if (bitmap != null) 1f else 0f, spec, label = "folder-photo")
                if (bitmap != null) {
                    Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize().alpha(shown), contentScale = ContentScale.Crop)
                }
            }
        }
        Box(Modifier.fillMaxSize().border(1.5.dp, MaterialTheme.colorScheme.surfaceContainerLowest, shape))
    }
}

/** Where a sheet stands, as parts of the width and height, and how much it is turned. */
private class FolderSheetPlace(val x: Float, val y: Float, val turned: Float, val size: Float = 0.95f)

/** The newest photo in front and straight; the ones before it fanned out behind. */
private val FolderSheets = listOf(FolderSheetPlace(0f, 0.06f, 0f, 1f), FolderSheetPlace(-0.13f, 0.07f, -7f), FolderSheetPlace(0.13f, 0.05f, 7f))

/** Parts of the height: above the back of the folder, where the photos stick out, and of its front when it has no name. */
private const val BackTop = 0.04f
private const val FrontHeight = 0.12f

/** The front sheet: most of the folder. */
private const val SheetWidth = 0.72f

private val SingleSheetBelow = 64.dp

/** Part of the height that the tab takes. */
private const val TabHeight = 0.08f

/** Square below, where it meets the edges of the tile. */
private object FolderShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val corner = CornerRadius(with(density) { 6.dp.toPx() })
        val tab = size.height * TabHeight
        val tabWidth = size.width * 0.42f
        val left = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - tabWidth
        return Outline.Generic(
            Path().apply {
                addRect(Rect(0f, tab, size.width, size.height))
                addRoundRect(RoundRect(Rect(left, 0f, left + tabWidth, tab + corner.y * 2), corner))
            }
        )
    }
}
