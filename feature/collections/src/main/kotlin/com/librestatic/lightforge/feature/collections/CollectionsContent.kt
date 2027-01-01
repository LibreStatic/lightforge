package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.designsystem.clearOfNavigationPanel
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentSummaryRow
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryGridMetrics
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryShapeIllustration
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import com.librestatic.lightforge.core.designsystem.reservedLinesHeight
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest

/** Square collection tiles follow the Photos grid: as many as fit, never fewer than two. */
internal fun collectionGridColumns(availableWidth: Dp): Int =
    ((availableWidth + CollectionTileGap) / (CollectionTileTarget + CollectionTileGap)).toInt().coerceIn(2, 6)

internal val CollectionTileGap = 8.dp
private val CollectionTileTarget = 160.dp

/** Their tiles come from lists of their own. */
private val SectionsWithoutCard = setOf("virtual-albums", "physical-albums", "memories")

/** Library entries shown as compact shortcuts instead of tiles, as in Google Photos. */
private val ShortcutKeys = setOf("documents", "qr-codes", "people", "favorites", "archive", "trash")

private fun CollectionCardSpec.isShortcut() = wide || key in ShortcutKeys

internal fun collectionRowCount(itemCount: Int, columns: Int): Int {
    require(itemCount >= 0)
    require(columns > 0)
    return (itemCount + columns - 1) / columns
}

internal data class CollectionCardSpec(
    val key: String,
    val title: String,
    val body: String,
    val onClick: () -> Unit,
    val icon: ImageVector? = null,
    val cover: MediaKey? = null,
    val circular: Boolean = false,
    val wide: Boolean = false,
    val tag: String? = null,
    /** Up to four covers drawn as a mosaic (album folders); [cover] is ignored when this is not empty. */
    val mosaic: List<MediaKey> = emptyList(),
    val onLongClick: (() -> Unit)? = null,
    /** Null outside selection mode; true or false draws the selection check. */
    val selected: Boolean? = null,
    /** Replaces "title. body" as the content description. */
    val description: String? = null,
    /** Marks the tile as a folder with a small badge. */
    val folder: Boolean = false,
    /** A small badge for tiles that are not on this device, such as a server; [folder] has its own. */
    val badge: ImageVector? = null,
)

/** The Photos with QR codes shortcut. Tapping it runs [QrPhotosSearchQuery] through `onPetCollectionClick`, the "search this" callback. */
data class QrPhotosEntry(val count: Long)

/** The search that lists photos with QR codes; the field shows the editable filter. */
const val QrPhotosSearchQuery = "has:qr"

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun CollectionsContent(
    physicalAlbums: LazyPagingItems<AlbumSummary>,
    virtualAlbums: LazyPagingItems<AlbumSummary>,
    trashCount: Long,
    archiveCount: Long,
    momentSummaries: List<MomentSummaryRow>,
    onMomentClick: (MomentEntity) -> Unit,
    onAlbumClick: (AlbumSummary) -> Unit,
    onCreateAlbum: () -> Unit,
    onTrashClick: () -> Unit,
    onArchiveClick: () -> Unit,
    onLocalAnalysisClick: () -> Unit,
    peopleEnabled: Boolean,
    peopleCount: Long,
    peopleCover: MediaKey? = null,
    onPeopleClick: () -> Unit,
    petCollectionsEnabled: Boolean,
    dogCount: Long,
    catCount: Long,
    dogCover: MediaKey? = null,
    catCover: MediaKey? = null,
    onPetCollectionClick: (String) -> Unit,
    thumbnailLoader: ThumbnailLoader? = null,
    privateAlbumLabel: String? = null,
    onPrivateAlbumClick: (() -> Unit)? = null,
    documentCount: Long = 0,
    onDocumentsClick: (() -> Unit)? = null,
    /** Photos with a stored QR code; the app passes null while the QR switch is off or nothing was found. */
    qrPhotos: QrPhotosEntry? = null,
    onStacksClick: (() -> Unit)? = null,
    onSmartAlbumsClick: (() -> Unit)? = null,
    onMemoryControlsClick: (() -> Unit)? = null,
    onAllMemoriesClick: (() -> Unit)? = null,
    pdfStudioLabel: String? = null,
    pdfStudioBody: String? = null,
    onPdfStudioClick: (() -> Unit)? = null,
    collageLabel: String? = null,
    onCollageClick: (() -> Unit)? = null,
    /** Shows the Favorites shortcut, which searches the localized "Favorites" word through [onPetCollectionClick] (the parser maps it to the favorites filter). */
    showFavorites: Boolean = false,
    onCleanupClick: (() -> Unit)? = null,
    /** Import photos from a camera or a folder on a USB drive or SD card; the row is hidden while null. */
    onImportClick: (() -> Unit)? = null,
    onPlacesClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onSeeAllAlbums: (() -> Unit)? = null,
    onSeeAllFolders: (() -> Unit)? = null,
    momentPlaceLabels: ((String) -> kotlinx.coroutines.flow.Flow<String?>)? = null,
    layoutOrder: List<String> = emptyList(),
    hiddenCollections: Set<String> = emptySet(),
    layoutFailed: Boolean = false,
    onSaveLayout: ((List<String>, Set<String>) -> Unit)? = null,
    /** Album folders: folder tiles, hidden grouped albums, selection and the open folder page. Null = no folders. */
    albumFolders: AlbumFolderSection? = null,
    remoteAlbums: RemoteAlbumSection? = null,
) {
    // An open folder replaces the whole home (in the list pane on wide windows).
    albumFolders?.page?.let { page -> page(); return }
    val virtualAlbums = albumFolders?.virtualAlbums ?: virtualAlbums
    val physicalAlbums = albumFolders?.physicalAlbums ?: physicalAlbums
    val folders = albumFolders?.folders.orEmpty()
    val saved = albumFolders?.saved
    val momentSummaries = saved?.moments ?: momentSummaries
    val trashCount = saved?.trashCount ?: trashCount
    val archiveCount = saved?.archiveCount ?: archiveCount
    val documentCount = saved?.documentCount ?: documentCount
    val peopleCount = saved?.peopleCount ?: peopleCount
    val peopleCover = if (saved != null) saved.peopleCover else peopleCover
    val dogCount = saved?.dogCount ?: dogCount
    val catCount = saved?.catCount ?: catCount
    val dogCover = if (saved != null) saved.dogCover else dogCover
    val catCover = if (saved != null) saved.catCover else catCover
    val qrPhotos = if (saved != null) saved.qrPhotos.takeIf { it > 0 }?.let(::QrPhotosEntry) else qrPhotos
    val favoritesTitle = stringResource(R.string.collections_favorites)
    val petsTitle = stringResource(R.string.collections_pets)
    val dogsTitle = stringResource(R.string.collections_dogs)
    val catsTitle = stringResource(R.string.collections_cats)
    val petCards =
        if (petCollectionsEnabled)
            listOf(
                CollectionCardSpec(
                    key = "dogs",
                    title = dogsTitle,
                    body = pluralStringResource(R.plurals.collections_item_count, dogCount.toInt(), dogCount),
                    icon = GalleryIcons.Pet,
                    cover = dogCover,
                    circular = true,
                    onClick = { onPetCollectionClick(dogsTitle) },
                ),
                CollectionCardSpec(
                    key = "cats",
                    title = catsTitle,
                    body = pluralStringResource(R.plurals.collections_item_count, catCount.toInt(), catCount),
                    icon = GalleryIcons.Pet,
                    cover = catCover,
                    circular = true,
                    onClick = { onPetCollectionClick(catsTitle) },
                ),
            )
        else emptyList()
    val momentCards =
        momentSummaries.map { summary ->
            CollectionCardSpec(
                key = "moment:${summary.moment.momentId}",
                title = momentDisplayTitle(summary.moment, momentPlaceLabels),
                body = pluralStringResource(R.plurals.collections_item_count, summary.memberCount.toInt(), summary.memberCount),
                icon = GalleryIcons.Image,
                cover = summary.coverVolumeName?.let { volume ->
                    summary.coverMediaStoreId?.let { MediaKey(volume, it) }
                },
                onClick = { onMomentClick(summary.moment) },
            )
        }
    val libraryCards = buildList {
        onDocumentsClick?.let { action ->
            add(
                CollectionCardSpec(
                    key = "documents",
                    title = stringResource(R.string.documents_title),
                    body = pluralStringResource(R.plurals.documents_collection_count, documentCount.toInt(), documentCount),
                    icon = collectionLayoutIcon("documents"),
                    onClick = action,
                )
            )
        }
        qrPhotos?.let { qr ->
            add(
                CollectionCardSpec(
                    key = "qr-codes",
                    title = stringResource(R.string.qr_collection_title),
                    body = pluralStringResource(R.plurals.qr_collection_count, qr.count.toInt(), qr.count),
                    icon = collectionLayoutIcon("qr-codes"),
                    onClick = { onPetCollectionClick(QrPhotosSearchQuery) },
                )
            )
        }

        if (peopleEnabled)
            add(
                CollectionCardSpec(
                    key = "people",
                    title = stringResource(R.string.collections_people),
                    body = pluralStringResource(R.plurals.collections_item_count, peopleCount.toInt(), peopleCount),
                    icon = collectionLayoutIcon("people"),
                    cover = peopleCover,
                    circular = true,
                    onClick = onPeopleClick,
                )
            )
        if (showFavorites) {
            add(
                CollectionCardSpec(
                    key = "favorites",
                    title = favoritesTitle,
                    body = stringResource(R.string.collections_favorites_body),
                    icon = collectionLayoutIcon("favorites"),
                    onClick = { onPetCollectionClick(favoritesTitle) },
                )
            )
        }
        add(
            CollectionCardSpec(
                key = "archive",
                title = stringResource(R.string.collections_archive),
                body = pluralStringResource(R.plurals.collections_item_count, archiveCount.toInt(), archiveCount),
                icon = collectionLayoutIcon("archive"),
                onClick = onArchiveClick,
            )
        )
        add(
            CollectionCardSpec(
                key = "trash",
                title = stringResource(R.string.collections_trash),
                body = pluralStringResource(R.plurals.collections_item_count, trashCount.toInt(), trashCount),
                icon = collectionLayoutIcon("trash"),
                onClick = onTrashClick,
            )
        )
    }
    val libraryEmpty = saved == null && collectionsLibraryEmpty(
        virtualAlbums = virtualAlbums.itemCount + folders.size, physicalAlbums = physicalAlbums.itemCount,
        albumsSettled = virtualAlbums.loadState.refresh is androidx.paging.LoadState.NotLoading &&
            physicalAlbums.loadState.refresh is androidx.paging.LoadState.NotLoading,
        moments = momentCards.size, documents = documentCount, people = if (peopleEnabled) peopleCount else 0,
        archive = archiveCount, trash = trashCount,
        pets = if (petCollectionsEnabled) dogCount + catCount else 0,
    )
    val cards = (libraryCards + petCards).associateBy { it.key }.toMutableMap()
    fun action(id: String, title: String, body: String, callback: (() -> Unit)?, tag: String? = null) {
        if (callback != null) cards[id] = CollectionCardSpec(id, title, body, callback, icon = collectionLayoutIcon(id), wide = true, tag = tag)
    }
    action("all-memories", stringResource(R.string.memories_browser_open), stringResource(R.string.memories_browser_body), onAllMemoriesClick, "collections-all-memories")
    action("create-album", stringResource(R.string.collections_create_album), stringResource(R.string.collections_virtual_album_body), onCreateAlbum)
    action("private-album", privateAlbumLabel ?: stringResource(R.string.collection_layout_private), stringResource(R.string.collections_private_album_body), onPrivateAlbumClick.takeIf { privateAlbumLabel != null })
    action("memory-controls", stringResource(R.string.memory_controls_title), stringResource(R.string.memory_controls_scope), onMemoryControlsClick, "collections-memory-controls")
    action("smart-albums", stringResource(R.string.smart_title), stringResource(R.string.smart_local), onSmartAlbumsClick, "collections-smart-albums")
    action("photo-stacks", stringResource(R.string.stacks_title), stringResource(R.string.stacks_collection_hint), onStacksClick)
    action("pdf-studio", pdfStudioLabel ?: stringResource(R.string.collection_layout_pdf), pdfStudioBody.orEmpty(), onPdfStudioClick.takeIf { pdfStudioLabel != null })
    action("collage", collageLabel ?: stringResource(R.string.collection_layout_collage), stringResource(R.string.collections_collage_body), onCollageClick.takeIf { collageLabel != null })
    action("places", stringResource(R.string.collections_places), stringResource(R.string.collections_places_body), onPlacesClick, "collections-places")
    action("import-device", stringResource(R.string.collections_import_device), stringResource(R.string.collections_import_device_body), onImportClick, "collections-import-device")
    action("cleanup", stringResource(R.string.cleanup_title), stringResource(R.string.cleanup_collection_body), onCleanupClick, "collections-cleanup")
    action("local-analysis", stringResource(R.string.collections_local_analysis), stringResource(R.string.collections_local_analysis_body), onLocalAnalysisClick)
    var serversOpen by rememberSaveable { mutableStateOf(false) }
    if (remoteAlbums != null) {
        // Without albums there is nothing to list, so it goes straight to adding the first one.
        action(ServerAlbumsShortcut, stringResource(R.string.collections_remote_albums), stringResource(R.string.collections_remote_albums_body),
            if (remoteAlbums.loaded && remoteAlbums.albums.isEmpty()) remoteAlbums.onAdd else ({ serversOpen = true }), "collections-remote-albums")
    }
    val sectionsWithoutCard = if (remoteAlbums != null) SectionsWithoutCard + "remote-albums" else SectionsWithoutCard
    val labels = mapOf(
        "remote-albums" to stringResource(R.string.collections_remote_albums),
        ServerAlbumsShortcut to stringResource(R.string.collections_remote_albums),
        "documents" to stringResource(R.string.documents_title), "qr-codes" to stringResource(R.string.qr_collection_title),
        "people" to stringResource(R.string.collections_people), "places" to stringResource(R.string.collections_places),
        "favorites" to stringResource(R.string.collections_favorites), "cleanup" to stringResource(R.string.cleanup_title),
        "archive" to stringResource(R.string.collections_archive), "trash" to stringResource(R.string.collections_trash),
        "virtual-albums" to stringResource(R.string.collection_layout_virtual), "physical-albums" to stringResource(R.string.collection_layout_physical),
        PetsSection to petsTitle, "memories" to stringResource(R.string.collections_moments),
        "all-memories" to stringResource(R.string.memories_browser_open), "create-album" to stringResource(R.string.collections_create_album),
        "private-album" to (privateAlbumLabel ?: stringResource(R.string.collection_layout_private)),
        "memory-controls" to stringResource(R.string.memory_controls_title), "smart-albums" to stringResource(R.string.smart_title),
        "photo-stacks" to stringResource(R.string.stacks_title), "pdf-studio" to (pdfStudioLabel ?: stringResource(R.string.collection_layout_pdf)),
        "collage" to (collageLabel ?: stringResource(R.string.collection_layout_collage)),
        "import-device" to stringResource(R.string.collections_import_device), "local-analysis" to stringResource(R.string.collections_local_analysis),
    )
    val ordered = normalizedCollectionLayoutOrder(layoutOrder, hiddenCollections)
    val allShortcuts = ordered.mapNotNull { id -> cards[id]?.takeIf { it.isShortcut() } }
    val home: @Composable () -> Unit = {
        val pages = LocalCollectionsPages.current
        val listState = rememberLazyListState()
        val serverRow = rememberLazyListState()
        val arrival = remember(listState, serverRow) { CollectionArrival(listState, serverRow) }
        if (remoteAlbums != null) CollectionArrivalEffect(arrival, remoteAlbums, hidden = "remote-albums" in hiddenCollections)
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.fillMaxSize().widthIn(max = 1_200.dp).padding(horizontal = GallerySpacing.Lg),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val selecting = albumFolders?.actions?.selection?.active == true
                if (selecting && albumFolders != null) {
                    // The selection bar takes the place of the title and Manage; the shell already applied the top inset.
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.librestatic.lightforge.core.designsystem.LocalGalleryTopBarWindowInsets provides
                            androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                    ) {
                        AlbumFolderSelectionBar(albumFolders.actions.selection.count, albumFolders.onClearSelection, albumFolders.onMoveSelection)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.collections_title), style = MaterialTheme.typography.headlineLarge,
                            modifier = Modifier.weight(1f).padding(top = GallerySpacing.Xl, bottom = GallerySpacing.Sm).semantics { heading() })
                        Row(Modifier.padding(top = GallerySpacing.Xl, bottom = GallerySpacing.Sm)) {
                            AddCollectionMenu(onCreateAlbum, remoteAlbums?.onAdd, albumFolders?.onNewFolder)
                            if (onSaveLayout != null) ManageCollectionsButton("collections-manage", pages.openManage)
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val columns = collectionGridColumns(maxWidth)
                    val visibleIds = ordered.filter { it !in hiddenCollections && (it in cards || it in sectionsWithoutCard) }
                    val shortcuts: @Composable () -> Unit = {
                        CollectionShortcutsSection(allShortcuts, hiddenCollections, pages.openShortcuts)
                    }
                    val denseColumns = GalleryGridMetrics.adaptiveColumns(maxWidth)
                    // Collections scroll under the floating navigation; the last row still clears it.
                    if (libraryEmpty && remoteAlbums?.albums.isNullOrEmpty()) Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                            .padding(bottom = galleryBottomContentPadding(GallerySpacing.Lg)),
                    ) {
                        if (allShortcuts.isNotEmpty()) shortcuts()
                        if ("remote-albums" in visibleIds && remoteAlbums?.visible == true) {
                            CollectionSectionHeader("remote-albums", labels.getValue("remote-albums"), onSeeAll = null)
                            RemoteAlbumsEmpty(remoteAlbums.onAdd)
                        }
                        // In the middle of what is left; on a short screen everything scrolls together.
                        Spacer(Modifier.weight(1f))
                        GalleryEmptyState(
                            title = stringResource(R.string.collections_home_empty_title),
                            body = stringResource(R.string.collections_home_empty_body),
                            icon = GalleryIcons.PhotoLibrary,
                            hero = true,
                            actionLabel = stringResource(R.string.collections_home_empty_action),
                            onAction = onCreateAlbum,
                            modifier = Modifier.fillMaxWidth().testTag("collections-empty"),
                        )
                        Spacer(Modifier.weight(1f))
                    } else LazyColumn(
                        state = arrival.list,
                        contentPadding = PaddingValues(bottom = galleryBottomContentPadding(GallerySpacing.Lg)),
                    ) { with(CountingListScope(this)) {
                        arrival.sectionIndex = -1
                        if (allShortcuts.isNotEmpty()) item(key = "shortcuts") { shortcuts() }
                        val previewWidth = collectionPreviewTileWidth(maxWidth, columns)
                        val memoryCount = momentCards.size
                        // Creating and hiding memories happen in the list, so it is offered even when everything fits here.
                        val memoriesSeeAll = memoryCount > 0
                        var petsRendered = false
                        val pendingTiles = mutableListOf<CollectionCardSpec>()
                        fun flushTiles() {
                            if (pendingTiles.isNotEmpty()) {
                                collectionTileRows(pendingTiles.toList(), columns, thumbnailLoader, CollectionTileGap, dense = false)
                                pendingTiles.clear()
                            }
                        }
                        for (id in visibleIds) {
                            when (id) {
                                "virtual-albums", "physical-albums" -> {
                                    flushTiles()
                                    val virtualSection = id == "virtual-albums"
                                    val albums = if (virtualSection) virtualAlbums else physicalAlbums
                                    val seeAll = if (virtualSection) onSeeAllAlbums else onSeeAllFolders
                                    // Folders sit first in the Albums section; device folders are never folders' own tiles.
                                    val folderCount = if (virtualSection) folders.size else 0
                                    val total = folderCount + albums.itemCount
                                    // An empty section has no action of its own ("Create album" is a
                                    // shortcut), so it is omitted instead of showing a placeholder.
                                    if (total > 0) {
                                        val title = labels.getValue(id)
                                        item(key = "$id-header") {
                                            Box(collectionSectionMotion()) { CollectionSectionHeader(
                                                id, title, seeAll.takeIf { sectionSeeAllVisible(total, CollectionPreviewLimit, it != null) },
                                                onNewFolder = albumFolders?.onNewFolder.takeIf { virtualSection },
                                            ) }
                                        }
                                        item(key = "$id-preview") {
                                            // Only the first few Paging items are ever read; "See all" opens the rest.
                                            Box(collectionSectionMotion()) {
                                                val slots = previewSlots(folderCount, albums.itemCount, CollectionPreviewLimit)
                                                CollectionPreviewRow(slots.total, previewWidth, { index ->
                                                    if (index < slots.folders) "$id-folder:${folders[index].id}"
                                                    else "$id:${albums.peekOrNull(index - slots.folders)?.key ?: (index - slots.folders)}"
                                                }) { index, tile ->
                                                    if (index < slots.folders && albumFolders != null) {
                                                        CollectionTile(folders[index].asCollectionCard(albumFolders.actions), thumbnailLoader, tile)
                                                    } else {
                                                        val card = albums.getOrNull(index - slots.folders)?.asCollectionCard(onAlbumClick, albumFolders?.actions)
                                                        if (card == null) Spacer(tile) else CollectionTile(card, thumbnailLoader, tile)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                "memories" -> {
                                    flushTiles()
                                    // Like the album sections, no moments means no section: never an orphan title.
                                    if (memoryCount > 0) {
                                        val title = labels.getValue(id)
                                        item(key = "auto-header") {
                                            Box(collectionSectionMotion()) { CollectionSectionHeader(id, title, onAllMemoriesClick.takeIf { memoriesSeeAll }) }
                                        }
                                        item(key = "auto-preview") {
                                            Box(collectionSectionMotion()) {
                                                val shown = momentCards.take(CollectionPreviewLimit)
                                                CollectionPreviewRow(shown.size, previewWidth, { shown[it].key }) { index, tile ->
                                                    CollectionTile(shown[index], thumbnailLoader, tile)
                                                }
                                            }
                                        }
                                    }
                                }
                                "remote-albums" -> if (remoteAlbums != null && remoteAlbums.visible) {
                                    flushTiles()
                                    arrival.sectionIndex = count
                                    val empty = remoteAlbums.albums.isEmpty()
                                    item(key = "remote-header") {
                                        Box(collectionSectionMotion()) {
                                            CollectionSectionHeader(id, labels.getValue(id), onSeeAll = null, onAdd = remoteAlbums.onAdd.takeUnless { empty })
                                        }
                                    }
                                    if (empty) item(key = "remote-empty") { Box(collectionSectionMotion()) { RemoteAlbumsEmpty(remoteAlbums.onAdd) } }
                                    else item(key = "remote-preview") {
                                        Box(collectionSectionMotion()) {
                                            CollectionPreviewRow(
                                                remoteAlbums.albums.size, previewWidth, { "remote:${remoteAlbums.albums[it].id}" }, arrival.row,
                                            ) { index, tile ->
                                                val album = remoteAlbums.albums[index]
                                                CollectionTile(
                                                    album.asCollectionCard(remoteAlbums.onOpen), remoteAlbums.covers, tile.arrivalLight(arrival, album.id),
                                                )
                                            }
                                        }
                                    }
                                }
                                "dogs", "cats" -> {
                                    if (!petsRendered && petCards.isNotEmpty()) {
                                        petsRendered = true
                                        flushTiles()
                                        item(key = "pets-header") { Box(collectionSectionMotion()) { CollectionSectionHeader("pets", petsTitle, null) } }
                                        item(key = "pets-preview") {
                                            Box(collectionSectionMotion()) {
                                                CollectionPreviewRow(petCards.size, previewWidth, { petCards[it].key }) { index, tile ->
                                                    CollectionTile(petCards[index], thumbnailLoader, tile)
                                                }
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    val card = cards.getValue(id)
                                    // The Memories header already offers "See all", so the wide card would duplicate it.
                                    val duplicate = id == "all-memories" && memoriesSeeAll
                                    if (!card.isShortcut() && !duplicate) pendingTiles += card
                                }
                            }
                        }
                        flushTiles()
                    } }
                }
            }
        }
    }
    CollectionsPages(
        home = home,
        allShortcuts = { back, manage -> AllShortcutsContent(allShortcuts, back, manage.takeIf { onSaveLayout != null }) },
        servers = { back -> if (remoteAlbums != null) ServerAlbumsContent(remoteAlbums, back) },
        serversOpen = serversOpen && remoteAlbums != null,
        onServersOpen = { serversOpen = it },
        manage = { back ->
            CollectionLayoutScreen(
                order = layoutOrder, hidden = hiddenCollections, labels = labels,
                available = cards.keys + sectionsWithoutCard +
                    (if (petCards.isEmpty()) emptySet() else setOf(PetsSection)),
                failed = layoutFailed, onSave = onSaveLayout ?: { _, _ -> }, onBack = back,
            )
        },
        modifier = modifier,
        arrived = remoteAlbums?.added?.isNotEmpty() == true,
        arrivesAtServers = "remote-albums" in hiddenCollections,
    )
    albumFolders?.dialogs?.invoke()
}

/**
 * The list can shrink between one frame and the next, for example when the last album moves into a
 * folder, while a row still measures the tiles it had. Those tiles are empty for that frame.
 */
internal fun <T : Any> LazyPagingItems<T>.peekOrNull(index: Int): T? = if (index in 0 until itemCount) peek(index) else null

internal fun <T : Any> LazyPagingItems<T>.getOrNull(index: Int): T? = if (index in 0 until itemCount) get(index) else null

/** True when nothing in the library feeds the home screen, so it shows a single empty state. */
internal fun collectionsLibraryEmpty(
    virtualAlbums: Int,
    physicalAlbums: Int,
    albumsSettled: Boolean,
    moments: Int,
    documents: Long,
    people: Long,
    archive: Long,
    trash: Long,
    pets: Long,
): Boolean =
    albumsSettled && virtualAlbums == 0 && physicalAlbums == 0 && moments == 0 &&
        documents == 0L && people == 0L && archive == 0L && trash == 0L && pets == 0L

@Composable
internal fun AlbumSummary.asCollectionCard(onClick: (AlbumSummary) -> Unit, folders: AlbumFolderActions? = null) =
    CollectionCardSpec(
        key = "album:$key",
        title = name ?: stringResource(R.string.collections_untitled),
        // Two folders share this name: the smaller line says which parent folder this one is in.
        body = listOfNotNull(
            parentPath,
            if (availability == AlbumAvailability.VolumeUnavailable) {
                stringResource(R.string.collections_volume_unavailable)
            } else {
                pluralStringResource(R.plurals.collections_item_count, itemCount.toInt(), itemCount)
            },
        ).joinToString(" · "),
        cover = cover,
        // While albums are being picked a tap toggles; a long press starts or extends the selection.
        onClick = { if (folders?.selection?.active == true) folders.onToggleAlbum(this) else onClick(this) },
        onLongClick = folders?.let { { it.onToggleAlbum(this) } },
        selected = folders?.selection?.takeIf { it.active }?.let { key in it.albums },
    )

private fun LazyListScope.collectionTileRows(
    cards: List<CollectionCardSpec>,
    columns: Int,
    thumbnailLoader: ThumbnailLoader?,
    gap: Dp,
    dense: Boolean,
) {
    cards.chunked(columns).forEach { rowCards ->
        item(key = rowCards.joinToString("|") { it.key }) {
            Row(collectionSectionMotion().fillMaxWidth().padding(bottom = gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
                rowCards.forEach { card -> CollectionTile(card, thumbnailLoader, Modifier.weight(1f), dense) }
                // A short last row keeps square tiles instead of stretching them.
                repeat(columns - rowCards.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Tiles shown in a section's one-row preview before "See all". */
internal const val CollectionPreviewLimit = 6

internal fun sectionPreviewCount(total: Int, limit: Int): Int {
    require(limit > 0)
    return total.coerceIn(0, limit)
}

/** "See all" only when it has an action and the preview hides items; otherwise the row already shows everything. */
internal fun sectionSeeAllVisible(total: Int, limit: Int, hasAction: Boolean): Boolean = hasAction && total > limit

/** Full tiles for [columns] plus a peek of the next one, so the row reads as scrollable. */
internal fun collectionPreviewTileWidth(available: Dp, columns: Int): Dp =
    ((available - CollectionTileGap * columns) / (columns + 0.4f)).coerceIn(96.dp, 240.dp)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun CollectionSectionHeader(
    id: String,
    title: String,
    onSeeAll: (() -> Unit)?,
    onNewFolder: (() -> Unit)? = null,
    onAdd: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = GallerySpacing.Sm).clearOfNavigationPanel().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium.copy(hyphens = Hyphens.None),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (onSeeAll != null) {
            val description = stringResource(R.string.collections_see_all_for, title)
            TextButton(
                onClick = onSeeAll,
                modifier = Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription = description; testTagsAsResourceId = true }
                    .testTag("collections-see-all-$id"),
            ) { Text(stringResource(R.string.collections_see_all), maxLines = 1) }
        }
        if (onNewFolder != null) AlbumSectionOverflow(onNewFolder)
        if (onAdd != null) {
            androidx.compose.material3.IconButton(onClick = onAdd, modifier = Modifier.testTag("collections-add-$id")) {
                Icon(GalleryIcons.Plus, stringResource(R.string.collections_remote_albums_add))
            }
        }
    }
}

/** One horizontally scrolling row of square tiles. */
@Composable
private fun CollectionPreviewRow(
    count: Int,
    tileWidth: Dp,
    key: (Int) -> Any,
    state: LazyListState = rememberLazyListState(),
    tile: @Composable (Int, Modifier) -> Unit,
) {
    // A row at its start stays there when something new comes first, instead of keeping the old first tile in place.
    val first = if (count > 0) key(0) else null
    remember(first) {
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0)
        }
        first
    }
    val still = rememberGalleryReducedMotion()
    LazyRow(
        Modifier.fillMaxWidth().padding(bottom = CollectionTileGap),
        state = state,
        horizontalArrangement = Arrangement.spacedBy(CollectionTileGap),
    ) {
        // Later changes slide and fade into place.
        items(count, key = key) { index -> tile(index, (if (still) Modifier else Modifier.animateItem()).width(tileWidth)) }
    }
}

/** Loads one thumbnail for a tile, showing a cached bitmap at once and the loaded one when it arrives. */
@Composable
internal fun rememberTilePicture(cover: MediaKey?, thumbnailLoader: ThumbnailLoader?, sizePx: Int = SavedCollections.CoverPx): MediaTilePicture {
    val thumbnailRequest = cover?.let { ThumbnailRequest(it, 0, sizePx, sizePx) }
    val cachedBitmap =
        remember(thumbnailRequest, thumbnailLoader) {
            thumbnailRequest?.let { request ->
                thumbnailLoader?.cached(request)
                    ?: thumbnailLoader?.bestCached(request.mediaKey, request.generationModified)
                    ?: thumbnailLoader?.saved(request.mediaKey)
            }
        }
    val picture by
        produceState(
            initialValue = MediaTilePicture(cachedBitmap),
            thumbnailRequest,
            thumbnailLoader,
        ) {
            if (thumbnailRequest == null || thumbnailLoader == null) {
                value = MediaTilePicture(null)
            } else {
                if (value.bitmap == null) value = MediaTilePicture(thumbnailLoader.awaitSaved(thumbnailRequest.mediaKey))
                value = try { MediaTilePicture(thumbnailLoader.load(thumbnailRequest)) }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { value.copy(failed = true) }
            }
        }
    return picture
}

/** Square tile: full-bleed cover (or a 2x2 mosaic for folders) with a bottom scrim, or an expressive shape when there is no cover. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CollectionTile(
    card: CollectionCardSpec,
    thumbnailLoader: ThumbnailLoader?,
    modifier: Modifier = Modifier,
    dense: Boolean = false,
) {
    val picture = if (card.mosaic.isEmpty()) rememberTilePicture(card.cover, thumbnailLoader) else null
    val image = picture?.bitmap
    val icon = if (picture?.failed == true) GalleryIcons.BrokenImage else card.icon
    val shape = if (dense) MaterialTheme.shapes.medium else MaterialTheme.shapes.large
    val selectedLabel = stringResource(R.string.album_folder_selected)
    BoxWithConstraints(
        modifier.aspectRatio(1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(onClick = card.onClick, onLongClick = card.onLongClick)
            .then(if (card.selected == true) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .semantics {
                contentDescription = card.description ?: "${card.title}. ${card.body}"
                if (card.selected != null) {
                    this.selected = card.selected
                    if (card.selected) stateDescription = selectedLabel
                }
            }
            .then(card.tag?.let { Modifier.semantics { testTagsAsResourceId = true }.testTag(it) } ?: Modifier),
    ) {
        val textPadding = if (dense) 8.dp else 12.dp
        val titleStyle = if (dense) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium
        val bodyStyle = if (dense) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
        // What the name and the count leave free. The tile does not grow with the font size.
        val aboveOneLine = maxHeight - reservedLinesHeight(titleStyle, 1) - reservedLinesHeight(bodyStyle, 1) - textPadding * 2
        val aboveTwoLines = aboveOneLine - reservedLinesHeight(titleStyle, 1)
        val overMedia = image != null || card.mosaic.isNotEmpty()
        val iconFitsTwoLines = aboveTwoLines - IllustrationTopPadding >= maxWidth * 0.3f
        // A cover that was not ready with the tile fades in; one that was is there from the first frame.
        val reveal = androidx.compose.animation.core.animateFloatAsState(
            if (overMedia) 1f else 0f, if (rememberGalleryReducedMotion()) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(220), label = "cover",
        )
        val coverAlpha = Modifier.graphicsLayer { alpha = reveal.value }
        if (card.mosaic.isNotEmpty()) {
            FolderMosaic(card.mosaic, thumbnailLoader, Modifier.fillMaxSize())
        }
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(coverAlpha),
            )
        }
        if (overMedia) {
            Box(
                Modifier.fillMaxSize().then(coverAlpha).background(
                    Brush.verticalGradient(
                        0.3f to Color.Transparent,
                        1f to GalleryOverlayTokens.ScrimBottom,
                    ),
                ),
            )
        } else if (icon != null) {
            // Smaller with large text, so it never runs under the name, and gone when hardly any room is left.
            val size = minOf(maxWidth * 0.46f, (if (iconFitsTwoLines) aboveTwoLines else aboveOneLine) - IllustrationTopPadding)
            if (size >= MinIllustrationSize && picture?.failed == true) {
                // Twice the plate, which takes half of the space it is given.
                Box(Modifier.align(Alignment.TopCenter).padding(top = IllustrationTopPadding).size(size), Alignment.Center) {
                    BrokenMediaPlate(isVideo = false, Modifier.fillMaxSize())
                }
            } else if (size >= MinIllustrationSize) GalleryShapeIllustration(
                icon,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = IllustrationTopPadding),
                size = size,
                backdrop = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
        }
        // With large text a second line of the name would cut the count, or leave no room for the illustration.
        val fitsTwoLines = if (overMedia || icon == null) aboveTwoLines >= 0.dp else iconFitsTwoLines
        Column(Modifier.align(Alignment.BottomStart).padding(textPadding)) {
            Text(
                card.title,
                style = titleStyle,
                color = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.onSurface, GalleryOverlayTokens.Content, reveal.value),
                maxLines = if (fitsTwoLines) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                card.body,
                style = bodyStyle,
                color = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.onSurfaceVariant, GalleryOverlayTokens.Content, reveal.value),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val badge = if (card.folder) GalleryIcons.Folder else card.badge
        if (badge != null) {
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(28.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(badge, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
            }
        }
        if (card.selected == true) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(GalleryIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

private val IllustrationTopPadding = 12.dp
private val MinIllustrationSize = 24.dp

/** Up to four covers: one fills the tile, two to four share a 2x2 grid with empty cells left as a plain surface. */
@Composable
private fun FolderMosaic(covers: List<MediaKey>, thumbnailLoader: ThumbnailLoader?, modifier: Modifier = Modifier) {
    if (covers.size == 1) {
        MosaicCell(covers[0], thumbnailLoader, modifier)
        return
    }
    val gap = 2.dp
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in 0..1) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (column in 0..1) MosaicCell(covers.getOrNull(row * 2 + column), thumbnailLoader, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun MosaicCell(cover: MediaKey?, thumbnailLoader: ThumbnailLoader?, modifier: Modifier) {
    val (bitmap, failed) = rememberTilePicture(cover, thumbnailLoader, sizePx = SavedCollections.MosaicPx)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (failed) {
            BrokenMediaPlate(isVideo = false, Modifier.align(Alignment.Center))
        }
    }
}
