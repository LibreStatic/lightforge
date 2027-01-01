package com.librestatic.lightforge.feature.collections

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.database.DocumentRow
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailSource
import kotlinx.coroutines.flow.flowOf

// Renders the real DocumentsGrid with fake rows; thumbnails are flat tinted bitmaps.

/** A page of documents with the compact-window controls as the grid's first item. */
@Composable
fun DocumentsGridPreview() = DocumentsGridFrame(List(14) { document(it) }, withHeader = true)

/** The same documents with their names and kinds shown: every tile of a row is equally tall. */
@Composable
fun DocumentsGridDetailsPreview() = CompositionLocalProvider(
    LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = true),
) { DocumentsGridFrame(List(14) { document(it) }, withHeader = true) }

/** A handful of documents without the header, as in the wide two-pane layout. */
@Composable
fun DocumentsGridSparsePreview() = DocumentsGridFrame(List(2) { document(it) }, withHeader = false)

@Composable
private fun DocumentsGridFrame(rows: List<DocumentRow>, withHeader: Boolean) {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            val items = remember(rows) { flowOf(PagingData.from(rows)) }.collectAsLazyPagingItems()
            val loader = remember { ThumbnailLoader(FakeThumbnails, maxCacheBytes = 16L * 1024 * 1024, threadCount = 1) }
            Column(Modifier.fillMaxSize()) {
                DocumentsGrid(
                    rows = items,
                    thumbnailLoader = loader,
                    selection = listOf("external_primary:500"),
                    busy = false,
                    bottomPadding = 16.dp,
                    onOpen = {},
                    onSelectionChange = {},
                    header = if (withHeader) { { Text("Filters and categories", Modifier.padding(vertical = 24.dp)) } } else null,
                )
            }
        }
    }
}

private fun document(index: Int) = DocumentRow(
    media = MediaItemEntity(
        volumeName = "external_primary",
        mediaStoreId = 500L + index,
        mediaType = 1,
        mimeType = "image/jpeg",
        displayName = if (index % 3 == 0) "Electricity bill March 2026 – long file name.jpg" else "Receipt_$index.jpg",
        sizeBytes = 1_200_000,
        width = 3000,
        height = 4000,
        durationMillis = 0,
        orientationDegrees = 0,
        dateTakenMillis = null,
        dateAddedSeconds = 0,
        dateModifiedSeconds = 0,
        timelineSortMillis = 0,
        generationAdded = 1,
        generationModified = 1,
        bucketId = null,
        bucketDisplayName = null,
        relativePath = null,
        isFavorite = false,
        isTrashed = false,
        isAccessible = true,
        lastSeenScanId = 1,
    ),
    category = listOf("Receipt", "Ticket", "Note", "Other")[index % 4],
    ocrText = null,
    archived = index % 5 == 4,
)

// Fake document content (not UI color): a different tint per item.
private val FakeThumbnails = ThumbnailSource { request, _ ->
    val hues = intArrayOf(0xFF7A8F6B.toInt(), 0xFF8C6E5A.toInt(), 0xFF5D7A99.toInt(), 0xFFA38B5C.toInt(), 0xFF6F5F8C.toInt())
    Bitmap.createBitmap(request.widthPx.coerceAtMost(256), request.heightPx.coerceAtMost(256), Bitmap.Config.ARGB_8888)
        .apply { eraseColor(hues[(request.mediaKey.mediaStoreId % hues.size).toInt()]) }
}
