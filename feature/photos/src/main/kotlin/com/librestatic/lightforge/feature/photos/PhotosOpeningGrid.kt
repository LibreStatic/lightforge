package com.librestatic.lightforge.feature.photos

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion

/** The shape of the timeline (a date and rows of tiles) while its first photos load, with a soft light crossing it. */
@Composable
internal fun PhotosOpeningGrid(columns: Int, edge: Dp, modifier: Modifier = Modifier) {
    val sweep = if (rememberGalleryReducedMotion()) null else rememberInfiniteTransition(label = "photos opening")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1_400, easing = LinearEasing)), label = "sweep")
    val between = LocalThumbnailTileSettings.current.gap
    val tile = MaterialTheme.colorScheme.surfaceContainerHigh
    val light = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val description = stringResource(R.string.photos_opening)
    Spacer(
        modifier.fillMaxSize().clipToBounds().testTag("photos-opening").semantics { contentDescription = description }.drawBehind {
            val gap = between.toPx()
            val start = edge.toPx()
            val cell = (size.width - 2 * start - gap * (columns - 1)) / columns
            val header = 48.dp.toPx()
            val line = 16.dp.toPx()
            drawRoundRect(
                tile, Offset(start + GallerySpacing.Sm.toPx(), header - line - GallerySpacing.Sm.toPx()),
                Size(132.dp.toPx(), line), CornerRadius(line / 2),
            )
            var top = header
            while (top < size.height) {
                for (column in 0 until columns) drawRect(tile, Offset(start + column * (cell + gap), top), Size(cell, cell))
                top += cell + gap
            }
            if (sweep != null) {
                val band = size.width * 0.5f
                val left = sweep.value * (size.width + band) - band
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, light, Color.Transparent), left, left + band))
            }
        },
    )
}
