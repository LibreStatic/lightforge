package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

private val folderNames = listOf(
    "Camera", "Screenshots", "WhatsApp Images", "Downloads", "SD card trip", "Instagram", "Telegram", "Pictures", "DCIM backup",
)
private val albumNames = listOf(
    "Summer 2026", "Family", "Recipes", "Pets at the farm", "Road trip through the Alps", "Wedding", "Work", "Garden", "Concerts",
)
private val momentTitles = listOf(
    "Weekend in the mountains", "Birthday dinner", "Beach day", "Autumn walk", "City break", "Graduation", "Hiking", "Market",
)

private fun physicalAlbums(count: Int) =
    List(count) {
        when (it) {
            0 -> physical(1, "Lightforge", 26).copy(parentPath = "Pictures")
            1 -> physical(2, "Lightforge", 21).copy(parentPath = "Movies")
            else -> physical(it + 1L, folderNames[it % folderNames.size], 2480L / (it + 1), available = it != 4)
        }
    }

private fun virtualAlbums(count: Int) =
    List(count) { virtual(it + 1L, albumNames[it % albumNames.size], 143L / (it + 1) + 3) }

private fun moments(count: Int) =
    List(count) { moment("m$it", momentTitles[it % momentTitles.size], 64L - it * 3, 12L + it * 20) }

/** Collections home with every card type: albums, moments, people, pets, documents and tools. */
@Composable
fun CollectionsHomePreview() = CollectionsHomeFixture(albums = 9, folders = 9, memories = 8)

/** Albums that are on the user's own servers, below the folders of the device. */
@Composable
fun CollectionsHomeServersPreview() = CollectionsHomeFixture(albums = 3, folders = 2, memories = 0, pets = false, servers = 3)

/** Without albums on servers yet. "Add server" adds one, as if its folder had been chosen, and the home shows it. */
@Composable
fun CollectionsHomeNoServersPreview() = CollectionsHomeFixture(albums = 9, folders = 9, memories = 8)

/** So many albums on servers that a new one is out of sight in its row. */
@Composable
fun CollectionsHomeManyServersPreview() = CollectionsHomeFixture(albums = 9, folders = 9, memories = 8, servers = 9)

/** The section of the servers is hidden, so it does not offer anything. */
@Composable
fun CollectionsHomeHiddenServersPreview() = CollectionsHomeFixture(albums = 3, folders = 2, memories = 0, pets = false, hidden = setOf("remote-albums"))

/** A new phone, where photos on a server may be the only ones. */
@Composable
fun CollectionsHomeEmptyServersPreview() = CollectionsHomeSparse(previewServers(0))

private val serverAlbumNames = listOf("Holidays", "Family archive 1998 to 2010", "Camera")

@Composable
private fun previewServers(count: Int): RemoteAlbumSection {
    var albums by remember {
        mutableStateOf(
            List(count) { index ->
                RemoteAlbumCard("$index", serverAlbumNames[index % 3], if (index == 1) "Office NAS" else "Home NAS", cover = null)
            }
        )
    }
    var added by remember { mutableStateOf(emptySet<String>()) }
    return RemoteAlbumSection(
        albums = albums,
        covers = null,
        onOpen = {},
        onAdd = {
            val next = RemoteAlbumCard("new${albums.size}", "Pictures", "Home NAS", cover = null)
            albums = albums + next
            added = setOf(next.id)
        },
        added = added,
        onAddedShown = { added = emptySet() },
    )
}

/** Few albums, folders and no memories: no section reaches the preview limit, so none shows "See all". */
@Composable
fun CollectionsHomeFewItemsPreview() = CollectionsHomeFixture(albums = 3, folders = 2, memories = 0, pets = false)

/** Every album as a grid, as opened from the Albums "See all". */
@Composable
fun AllAlbumsPreview() {
    val albums = remember { flowOf(PagingData.from(virtualAlbums(14), sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) { AllAlbumsContent(albums, thumbnailLoader = null, onAlbumClick = {}, onBack = {}) }
    }
}

@Composable
internal fun CollectionsHomeFixture(albums: Int, folders: Int, memories: Int, pets: Boolean = true, servers: Int = 0, hidden: Set<String> = emptySet()) {
    val physical = remember { flowOf(PagingData.from(physicalAlbums(folders), sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    val virtual = remember { flowOf(PagingData.from(virtualAlbums(albums), sourceLoadStates = doneLoadStates)) }.collectAsLazyPagingItems()
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            CollectionsContent(
                physicalAlbums = physical,
                virtualAlbums = virtual,
                trashCount = 14,
                archiveCount = 230,
                momentSummaries = moments(memories),
                onMomentClick = {},
                onAlbumClick = {},
                onCreateAlbum = {},
                onTrashClick = {},
                onArchiveClick = {},
                onLocalAnalysisClick = {},
                peopleEnabled = true,
                peopleCount = 9,
                onPeopleClick = {},
                petCollectionsEnabled = pets,
                dogCount = 120,
                catCount = 45,
                onPetCollectionClick = {},
                thumbnailLoader = null,
                privateAlbumLabel = "Private album",
                onPrivateAlbumClick = {},
                documentCount = 37,
                onDocumentsClick = {},
                qrPhotos = QrPhotosEntry(12),
                onStacksClick = {},
                onSmartAlbumsClick = {},
                onMemoryControlsClick = {},
                onAllMemoriesClick = {},
                pdfStudioLabel = "PDF Studio",
                pdfStudioBody = "Photos, receipts and documents as a PDF",
                onPdfStudioClick = {},
                collageLabel = "Collage",
                onCollageClick = {},
                showFavorites = true,
                onCleanupClick = {},
                onImportClick = {},
                onSeeAllAlbums = {},
                onSeeAllFolders = {},
                onSaveLayout = { _, _ -> },
                remoteAlbums = previewServers(servers),
                hiddenCollections = hidden,
            )
        }
    }
}

/** Collections home on a fresh install: no albums, nothing analysed, optional tools absent. */
@Composable
fun CollectionsHomeSparsePreview() = CollectionsHomeSparse(null)

@Composable
private fun CollectionsHomeSparse(servers: RemoteAlbumSection?) {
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
                remoteAlbums = servers,
            )
        }
    }
}

/** Collections home with an empty library: shortcuts plus a centered hero with a create-album action. */
@Composable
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
