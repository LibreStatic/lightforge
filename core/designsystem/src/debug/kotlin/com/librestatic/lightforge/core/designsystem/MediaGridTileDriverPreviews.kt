package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.librestatic.lightforge.core.model.MediaKind

// Debug-only, zero-argument entry points for tools/compose-driver: the shared grid tile in both views,
// with short, long and missing names and every kind of status.

/** The simple view: squares only, with badges. */
@Composable
fun MediaGridTilesPreview() = TileFrame(details = false)

/** The detailed view: every card of a row ends at the same height. */
@Composable
fun MediaGridTilesDetailsPreview() = TileFrame(details = true)

@Composable
private fun TileFrame(details: Boolean) = LightforgeTheme {
    CompositionLocalProvider(LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = details)) {
        Surface(Modifier.fillMaxSize()) {
            AdaptiveMediaGrid(details = details) { layout ->
                items(List(18) { it }, key = { it }) { index ->
                    val name = names[index % names.size]
                    val video = index % 3 == 1
                    MediaGridTile(
                        mediaKey = null,
                        kind = if (video) MediaKind.Video else MediaKind.Image,
                        title = name,
                        displayName = name,
                        isFavorite = index % 5 == 0,
                        durationMillis = if (video) 72_000L else 0L,
                        bitmap = null,
                        sizePx = layout.cellSizePx(1f),
                        modifier = Modifier.testTag("tile_$index").mediaTileSemantics(name, index == 4, false, {}, {}),
                        supportingText = if (index % 4 == 0) null else "Dec 24, 2026",
                        selected = index == 4,
                        placeholderIcon = if (index % 2 == 0) GalleryIcons.Image else null,
                        status = when (index % 6) {
                            0 -> ({ MediaTileStatusBadge("3 days left") })
                            1 -> ({ MediaTileStatusBadge("Already imported", tone = MediaTileStatusTone.Info) })
                            2 -> ({ MediaTileStatusBadge("Damaged", icon = GalleryIcons.Warning, tone = MediaTileStatusTone.Problem) })
                            else -> null
                        },
                    )
                }
            }
        }
    }
}

private val names = listOf(
    "a.jpg",
    "Holiday in Bariloche with the whole family and both dogs, second day at the lake.mp4",
    "IMG_2002.png",
    "",
)
