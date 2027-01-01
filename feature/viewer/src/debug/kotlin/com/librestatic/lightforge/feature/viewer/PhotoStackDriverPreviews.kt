package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerStack
import com.librestatic.lightforge.core.model.holding
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader

// Debug-only entry points: the real ViewerContent on a stack, with the changes applied to fake state. Click
// tag=photo-stack-menu for the menu and photo-stack-item-3 for another photo.

/** Five photos, the main one on screen. */
@Preview
@Composable
fun ViewerPhotoStackPreview() = PhotoStackPreviewFrame(count = 5, selected = 0)

/** The smallest stack. */
@Preview
@Composable
fun ViewerPhotoStackPairPreview() = PhotoStackPreviewFrame(count = 2, selected = 1)

/** A long burst, opened in the middle: the strip scrolls and keeps the photo in view. */
@Preview
@Composable
fun ViewerPhotoStackLongPreview() = PhotoStackPreviewFrame(count = 120, selected = 60)

/** The capsule of the photo on screen over a white, a black and a grey picture. */
@Preview
@Composable
fun PhotoStackCapsulePreview() = LightforgeTheme {
    val photos = remember { (1..4).map(::previewStackPhoto) }
    val thumbnails = remember { previewThumbnails() }
    val stack = remember { requireNotNull(ViewerStack.of("preview", photos.first().key, photos)) }
    Column {
        listOf(Color.White, Color.Black, Color.Gray).forEachIndexed { row, picture ->
            var current by remember { mutableStateOf(photos[row]) }
            Box(Modifier.fillMaxWidth().background(picture).padding(vertical = 24.dp)) {
                PhotoStackStrip(
                    ui = ViewerStackUi(
                        stack = stack,
                        onSetMain = {},
                        onKeepOnly = {},
                        onRemove = {},
                        onUngroup = {},
                        onSelectSeveral = {},
                        onManage = {},
                    ),
                    current = current.key,
                    thumbnailLoader = thumbnails,
                    onSelect = { picked -> photos.firstOrNull { it.viewerId == picked.viewerId }?.let { current = it } },
                    compact = row == 2,
                )
            }
        }
    }
}

private fun previewStackPhoto(id: Int) = TimelineMedia(
    MediaKey("external_primary", id.toLong()), MediaKind.Image, 1, 1_788_465_360_000 - id * 1_000L, 1200, 900, 0,
    displayName = "PXL_$id.jpg",
)

private fun previewThumbnails() = ThumbnailLoader(
    source = { request, _ -> fakePhoto(request.widthPx, request.heightPx, request.mediaKey.mediaStoreId) },
    maxCacheBytes = 32L * 1024 * 1024,
    threadCount = 1,
)

@Composable
private fun PhotoStackPreviewFrame(count: Int, selected: Int) = LightforgeTheme {
    val stacked = remember { (1..count).map(::previewStackPhoto) }
    val outside = remember { previewStackPhoto(1_000) }
    var stack by remember { mutableStateOf(ViewerStack.of("preview", stacked.first().key, stacked)) }
    var items by remember { mutableStateOf(stacked + outside) }
    var current by remember { mutableStateOf(stacked[selected]) }
    val thumbnails = remember { previewThumbnails() }
    val picture = remember(current.key) { PhotoLoadState.Thumbnail(fakePhoto(1200, 900, current.key.mediaStoreId)) }
    Box(Modifier.fillMaxSize()) {
        ViewerContent(
            media = current,
            mediaItems = items,
            photoState = picture,
            videoController = null,
            thumbnailLoader = thumbnails,
            isFavorite = false,
            onBack = {},
            onToggleFavorite = {},
            onShare = {},
            onShareSanitized = {},
            onDetails = {},
            onEdit = {},
            onRename = {},
            onCopy = {},
            onMove = {},
            onOpenWith = {},
            onSetAs = {},
            onPrint = {},
            onRepairDate = {},
            onTrash = {},
            onSelectMedia = { picked -> items.firstOrNull { it.viewerId == picked.viewerId }?.let { current = it } },
            stack = listOfNotNull(stack).holding(current.key)?.let { shown ->
                ViewerStackUi(
                    stack = shown,
                    onSetMain = { stack = shown.copy(main = it.key) },
                    onKeepOnly = { kept ->
                        val gone = shown.othersThan(kept.key).map { it.key }.toSet()
                        items = items.filterNot { it.key in gone }
                        stack = null
                    },
                    onRemove = { removed ->
                        viewerNeighbourAfterRemoval(items, shown, removed.key)?.let { current = it }
                        stack = shown.without(setOf(removed.key))
                    },
                    onUngroup = { stack = null },
                    onSelectSeveral = {},
                    onManage = {},
                )
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
