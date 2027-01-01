package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader
import kotlinx.coroutines.flow.flowOf

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake items into the real
// MediaCollectionGrid, which the archive and the favorites use; thumbnails are flat tinted bitmaps.

/** The archive as it opens: plain square tiles, like Photos. */
@Composable
fun MediaCollectionPreview() = MediaCollectionFrame()

/** The archive with the names shown: short and long names, and every tile of a row equally tall. */
@Composable
fun MediaCollectionDetailsPreview() = CompositionLocalProvider(
    LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = true),
) { MediaCollectionFrame() }

@Composable
private fun MediaCollectionFrame() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            MediaCollectionGrid(
                items = remember { flowOf(PagingData.from(List(16) { collectionMedia(it) })) }.collectAsLazyPagingItems(),
                thumbnailLoader = remember { fakeThumbnailLoader() },
                selectionMode = false,
                isSelected = { false },
                onOpen = {},
                onSelectionModeChange = {},
                onSelectionChange = { _, _ -> },
            )
        }
    }
}

private fun collectionMedia(index: Int) = TimelineMedia(
    key = MediaKey("external_primary", 600L + index),
    kind = if (index % 5 == 2) MediaKind.Video else MediaKind.Image,
    generationModified = 1,
    timelineSortMillis = 1_780_000_000_000L - index * 3_600_000L,
    width = 4000,
    height = 3000,
    durationMillis = if (index % 5 == 2) 75_000L else 0L,
    isFavorite = index == 4,
    displayName = if (index % 3 == 1) "Scan of the signed contract with the electricity company $index.jpg" else "IMG_$index.jpg",
)
