package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentSummaryRow
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import kotlinx.coroutines.flow.flowOf

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state into the
// real CollectionsContent; there are no thumbnails, so covers fall back to their icons.

private val doneLoadStates = LoadStates(LoadState.NotLoading(true), LoadState.NotLoading(true), LoadState.NotLoading(true))

private const val DAY = 24L * 60 * 60 * 1000
private const val NOW = 1_762_000_000_000L

private fun physical(bucket: Long, name: String, count: Long, available: Boolean = true) = AlbumSummary(
    key = AlbumKey.Physical("external_primary", bucket),
    name = name,
    itemCount = count,
    latestSortMillis = NOW - bucket * DAY,
    cover = null,
    availability = if (available) AlbumAvailability.Available else AlbumAvailability.VolumeUnavailable,
)

private fun virtual(id: Long, name: String, count: Long) = AlbumSummary(
    key = AlbumKey.Virtual(id),
    name = name,
    itemCount = count,
    latestSortMillis = NOW - id * DAY,
    cover = null,
    availability = AlbumAvailability.Available,
)

private fun moment(id: String, title: String, count: Long, daysAgo: Long) = MomentSummaryRow(
    moment = MomentEntity(
        momentId = id,
        origin = "automatic",
        state = "active",
        algorithmVersion = "1",
        startMillis = NOW - daysAgo * DAY,
        endMillis = NOW - daysAgo * DAY + DAY,
        title = title,
        titleMode = "user",
        isUserEdited = true,
        createdAtMillis = NOW,
        updatedAtMillis = NOW,
    ),
    memberCount = count,
    coverVolumeName = null,
    coverMediaStoreId = null,
)

private val physicalAlbums = listOf(
    physical(1, "Camera", 2480),
    physical(2, "Screenshots", 312),
    physical(3, "WhatsApp Images", 1204),
    physical(4, "Downloads", 58),
    physical(5, "SD card trip", 96, available = false),
)

private val virtualAlbums = listOf(
    virtual(1, "Summer 2026", 143),
    virtual(2, "Family", 87),
    virtual(3, "Recipes", 12),
)

/** Collections home with every card type: albums, moments, people, pets, documents and tools. */
@Preview
@Composable
fun CollectionsHomePreview() {
    val physical = remember { flowOf(PagingData.from(physicalAlbums, sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    val virtual = remember { flowOf(PagingData.from(virtualAlbums, sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            CollectionsContent(
                physicalAlbums = physical,
                virtualAlbums = virtual,
                trashCount = 14,
                archiveCount = 230,
                momentSummaries = listOf(
                    moment("m1", "Weekend in the mountains", 64, 12),
                    moment("m2", "Birthday dinner", 28, 40),
                    moment("m3", "Beach day", 91, 95),
                ),
                onMomentClick = {},
                onAlbumClick = {},
                onCreateAlbum = {},
                onTrashClick = {},
                onArchiveClick = {},
                onLocalAnalysisClick = {},
                peopleEnabled = true,
                peopleCount = 9,
                onPeopleClick = {},
                petCollectionsEnabled = true,
                dogCount = 120,
                catCount = 45,
                onPetCollectionClick = {},
                thumbnailLoader = null,
                privateAlbumLabel = stringResource(R.string.collection_layout_private),
                onPrivateAlbumClick = {},
                documentCount = 37,
                onDocumentsClick = {},
                qrPhotos = QrPhotosEntry(12),
                onStacksClick = {},
                onSmartAlbumsClick = {},
                onMemoryControlsClick = {},
                onAllMemoriesClick = {},
                pdfStudioLabel = stringResource(R.string.collection_layout_pdf),
                pdfStudioBody = stringResource(R.string.preview_pdf_description),
                onPdfStudioClick = {},
                collageLabel = stringResource(R.string.collection_layout_collage),
                onCollageClick = {},
                showFavorites = true,
                onCleanupClick = {},
            )
        }
    }
}

/** Collections home on a fresh install: no albums, nothing analysed, optional tools absent. */
@Preview
@Composable
fun CollectionsHomeSparsePreview() {
    val empty = remember { flowOf(PagingData.empty<AlbumSummary>(sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    val emptyVirtual = remember { flowOf(PagingData.empty<AlbumSummary>(sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            CollectionsContent(
                physicalAlbums = empty,
                virtualAlbums = emptyVirtual,
                trashCount = 0,
                archiveCount = 0,
                momentSummaries = emptyList(),
                onMomentClick = {},
                onAlbumClick = {},
                onCreateAlbum = {},
                onTrashClick = {},
                onArchiveClick = {},
                onLocalAnalysisClick = {},
                peopleEnabled = false,
                peopleCount = 0,
                onPeopleClick = {},
                petCollectionsEnabled = false,
                dogCount = 0,
                catCount = 0,
                onPetCollectionClick = {},
                thumbnailLoader = null,
            )
        }
    }
}

/** Collections home with an empty library: shortcuts plus a centered hero with a create-album action. */
@Composable
@Preview
fun CollectionsHomeEmptyPreview() {
    val empty = remember { flowOf(PagingData.empty<AlbumSummary>(sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    val emptyVirtual = remember { flowOf(PagingData.empty<AlbumSummary>(sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            CollectionsContent(
                physicalAlbums = empty,
                virtualAlbums = emptyVirtual,
                trashCount = 0,
                archiveCount = 0,
                momentSummaries = emptyList(),
                onMomentClick = {},
                onAlbumClick = {},
                onCreateAlbum = {},
                onTrashClick = {},
                onArchiveClick = {},
                onLocalAnalysisClick = {},
                peopleEnabled = false,
                peopleCount = 0,
                onPeopleClick = {},
                petCollectionsEnabled = false,
                dogCount = 0,
                catCount = 0,
                onPetCollectionClick = {},
                thumbnailLoader = null,
            )
        }
    }
}
