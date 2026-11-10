package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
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
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest

/** Square collection tiles follow the Photos grid: as many as fit, never fewer than two. */
internal fun collectionGridColumns(availableWidth: Dp): Int =
    ((availableWidth + CollectionTileGap) / (CollectionTileTarget + CollectionTileGap)).toInt().coerceIn(2, 6)

private val CollectionTileGap = 8.dp
private val CollectionTileTarget = 160.dp
private val WideCollectionsWidth = 520.dp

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
    modifier: Modifier = Modifier,
    onSeeAllAlbums: (() -> Unit)? = null,
    onSeeAllFolders: (() -> Unit)? = null,
    momentPlaceLabels: ((String) -> kotlinx.coroutines.flow.Flow<String?>)? = null,
    layoutOrder: List<String> = emptyList(),
    hiddenCollections: Set<String> = emptySet(),
    layoutWorking: Boolean = false,
    layoutFailed: Boolean = false,
    layoutRevision: Int = 0,
    onSaveLayout: ((List<String>, Set<String>) -> Unit)? = null,
    /** Album folders: folder tiles, hidden grouped albums, selection and the open folder page. Null = no folders. */
    albumFolders: AlbumFolderSection? = null,
) {
    // An open folder replaces the whole home (in the list pane on wide windows).
    albumFolders?.page?.let { page -> page(); return }
    val virtualAlbums = albumFolders?.virtualAlbums ?: virtualAlbums
    val physicalAlbums = albumFolders?.physicalAlbums ?: physicalAlbums
    val folders = albumFolders?.folders.orEmpty()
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
                    icon = GalleryIcons.Collections,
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
                    icon = GalleryIcons.Collections,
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
                    icon = GalleryIcons.User,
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
                    icon = GalleryIcons.Heart,
                    onClick = { onPetCollectionClick(favoritesTitle) },
                )
            )
        }
        add(
            CollectionCardSpec(
                key = "archive",
                title = stringResource(R.string.collections_archive),
                body = pluralStringResource(R.plurals.collections_item_count, archiveCount.toInt(), archiveCount),
                icon = GalleryIcons.Archive,
                onClick = onArchiveClick,
            )
        )
        add(
            CollectionCardSpec(
                key = "trash",
                title = stringResource(R.string.collections_trash),
                body = pluralStringResource(R.plurals.collections_item_count, trashCount.toInt(), trashCount),
                icon = GalleryIcons.Trash,
                onClick = onTrashClick,
            )
        )
    }
    val libraryEmpty = collectionsLibraryEmpty(
        virtualAlbums = virtualAlbums.itemCount + folders.size, physicalAlbums = physicalAlbums.itemCount,
        albumsSettled = virtualAlbums.loadState.refresh is androidx.paging.LoadState.NotLoading &&
            physicalAlbums.loadState.refresh is androidx.paging.LoadState.NotLoading,
        moments = momentCards.size, documents = documentCount, people = if (peopleEnabled) peopleCount else 0,
        archive = archiveCount, trash = trashCount,
        pets = if (petCollectionsEnabled) dogCount + catCount else 0,
    )
    val cards = (libraryCards + petCards).associateBy { it.key }.toMutableMap()
    fun action(id: String, title: String, body: String, icon: ImageVector, callback: (() -> Unit)?, tag: String? = null) {
        if (callback != null) cards[id] = CollectionCardSpec(id, title, body, callback, icon = icon, wide = true, tag = tag)
    }
    action("all-memories", stringResource(R.string.memories_browser_open), stringResource(R.string.memories_browser_body),
        GalleryIcons.Image, onAllMemoriesClick, "collections-all-memories")
    action("create-album", stringResource(R.string.collections_create_album), stringResource(R.string.collections_virtual_album_body), GalleryIcons.Plus, onCreateAlbum)
    action("private-album", privateAlbumLabel ?: stringResource(R.string.collection_layout_private), stringResource(R.string.collections_private_album_body),
        GalleryIcons.Lock, onPrivateAlbumClick.takeIf { privateAlbumLabel != null })
    action("memory-controls", stringResource(R.string.memory_controls_title), stringResource(R.string.memory_controls_scope),
        GalleryIcons.Collections, onMemoryControlsClick, "collections-memory-controls")
    action("smart-albums", stringResource(R.string.smart_title), stringResource(R.string.smart_local),
        GalleryIcons.Collections, onSmartAlbumsClick, "collections-smart-albums")
    action("photo-stacks", stringResource(R.string.stacks_title), stringResource(R.string.stacks_collection_hint), GalleryIcons.Collections, onStacksClick)
    action("pdf-studio", pdfStudioLabel ?: stringResource(R.string.collection_layout_pdf), pdfStudioBody.orEmpty(),
        GalleryIcons.Collections, onPdfStudioClick.takeIf { pdfStudioLabel != null })
    action("collage", collageLabel ?: stringResource(R.string.collection_layout_collage), stringResource(R.string.collections_collage_body),
        GalleryIcons.Collections, onCollageClick.takeIf { collageLabel != null })
    action("import-device", stringResource(R.string.collections_import_device), stringResource(R.string.collections_import_device_body),
        GalleryIcons.Download, onImportClick, "collections-import-device")
    action("cleanup", stringResource(R.string.cleanup_title), stringResource(R.string.cleanup_collection_body),
        GalleryIcons.Cleanup, onCleanupClick, "collections-cleanup")
    action("local-analysis", stringResource(R.string.collections_local_analysis), stringResource(R.string.collections_local_analysis_body), GalleryIcons.Analyze, onLocalAnalysisClick)
    val labels = mapOf(
        "documents" to stringResource(R.string.documents_title), "qr-codes" to stringResource(R.string.qr_collection_title),
        "people" to stringResource(R.string.collections_people),
        "favorites" to stringResource(R.string.collections_favorites), "cleanup" to stringResource(R.string.cleanup_title),
        "archive" to stringResource(R.string.collections_archive), "trash" to stringResource(R.string.collections_trash),
        "virtual-albums" to stringResource(R.string.collection_layout_virtual), "physical-albums" to stringResource(R.string.collection_layout_physical),
        "dogs" to dogsTitle, "cats" to catsTitle, "memories" to stringResource(R.string.collections_moments),
        "all-memories" to stringResource(R.string.memories_browser_open), "create-album" to stringResource(R.string.collections_create_album),
        "private-album" to (privateAlbumLabel ?: stringResource(R.string.collection_layout_private)),
        "memory-controls" to stringResource(R.string.memory_controls_title), "smart-albums" to stringResource(R.string.smart_title),
        "photo-stacks" to stringResource(R.string.stacks_title), "pdf-studio" to (pdfStudioLabel ?: stringResource(R.string.collection_layout_pdf)),
        "collage" to (collageLabel ?: stringResource(R.string.collection_layout_collage)),
        "import-device" to stringResource(R.string.collections_import_device), "local-analysis" to stringResource(R.string.collections_local_analysis),
    )
    val available = cards.keys + setOf("virtual-albums", "physical-albums", "memories")
    val ordered = normalizedCollectionLayoutOrder(layoutOrder)
    var manageLayout by remember(layoutRevision) { mutableStateOf(false) }
    if (manageLayout && onSaveLayout != null) CollectionLayoutDialog(
        order = layoutOrder, hidden = hiddenCollections, labels = labels, available = available,
        working = layoutWorking, failed = layoutFailed,
        onSave = onSaveLayout, onDismiss = { if (!layoutWorking) manageLayout = false },
    )
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wideHeader = maxWidth >= WideCollectionsWidth
        val manageButton: @Composable () -> Unit = {
            val label: @Composable () -> Unit = { Text(stringResource(R.string.collection_layout_manage)) }
            val tagged = Modifier.semantics { testTagsAsResourceId = true }.testTag("collections-manage")
            if (wideHeader) FilledTonalButton(onClick = { manageLayout = true }, enabled = !layoutWorking, modifier = tagged) { label() }
            else TextButton(onClick = { manageLayout = true }, enabled = !layoutWorking, modifier = tagged) { label() }
        }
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
                        modifier = Modifier.padding(top = GallerySpacing.Xl, bottom = GallerySpacing.Sm).semantics { heading() })
                    if (onSaveLayout != null && wideHeader) manageButton()
                }
                if (onSaveLayout != null && !wideHeader) manageButton()
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val columns = collectionGridColumns(maxWidth)
                val visibleIds = ordered.filter { it !in hiddenCollections && it in available }
                val shortcuts = visibleIds.mapNotNull { id -> cards[id]?.takeIf { it.isShortcut() } }
                val denseColumns = GalleryGridMetrics.adaptiveColumns(maxWidth)
                val wideShortcuts = maxWidth >= WideCollectionsWidth
                // Collections scroll under the floating navigation; the last row still clears it.
                if (libraryEmpty) Column(Modifier.fillMaxSize()) {
                    if (shortcuts.isNotEmpty()) Box(Modifier.padding(bottom = CollectionTileGap)) { CollectionShortcuts(shortcuts, wrap = wideShortcuts) }
                    GalleryEmptyState(
                        title = stringResource(R.string.collections_home_empty_title),
                        body = stringResource(R.string.collections_home_empty_body),
                        icon = GalleryIcons.PhotoLibrary,
                        hero = true,
                        actionLabel = stringResource(R.string.collections_home_empty_action),
                        onAction = onCreateAlbum,
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = galleryBottomContentPadding(GallerySpacing.Lg))
                            .testTag("collections-empty"),
                    )
                } else LazyColumn(contentPadding = PaddingValues(bottom = galleryBottomContentPadding(GallerySpacing.Lg))) {
                    if (shortcuts.isNotEmpty()) item(key = "shortcuts") {
                        Box(Modifier.padding(bottom = CollectionTileGap)) { CollectionShortcuts(shortcuts, wrap = wideShortcuts) }
                    }
                    val previewWidth = collectionPreviewTileWidth(maxWidth, columns)
                    val memoriesSeeAll = sectionSeeAllVisible(momentCards.size, CollectionPreviewLimit, onAllMemoriesClick != null)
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
                                        CollectionSectionHeader(
                                            id, title, seeAll.takeIf { sectionSeeAllVisible(total, CollectionPreviewLimit, it != null) },
                                            onNewFolder = albumFolders?.onNewFolder.takeIf { virtualSection },
                                        )
                                    }
                                    item(key = "$id-preview") {
                                        // Only the first few Paging items are ever read; "See all" opens the rest.
                                        val slots = previewSlots(folderCount, albums.itemCount, CollectionPreviewLimit)
                                        CollectionPreviewRow(slots.total, previewWidth, { index ->
                                            if (index < slots.folders) "$id-folder:${folders[index].id}" else "$id:${index - slots.folders}"
                                        }) { index, tile ->
                                            if (index < slots.folders && albumFolders != null) {
                                                CollectionTile(folders[index].asCollectionCard(albumFolders.actions), thumbnailLoader, tile)
                                            } else {
                                                val card = albums[index - slots.folders]?.asCollectionCard(onAlbumClick, albumFolders?.actions)
                                                if (card == null) Spacer(tile) else CollectionTile(card, thumbnailLoader, tile)
                                            }
                                        }
                                    }
                                }
                            }
                            "memories" -> {
                                flushTiles()
                                // Like the album sections, no moments means no section: never an orphan title.
                                if (momentCards.isNotEmpty()) {
                                    val title = labels.getValue(id)
                                    item(key = "auto-header") {
                                        CollectionSectionHeader(id, title, onAllMemoriesClick.takeIf { sectionSeeAllVisible(momentCards.size, CollectionPreviewLimit, it != null) })
                                    }
                                    item(key = "auto-preview") {
                                        val shown = momentCards.take(CollectionPreviewLimit)
                                        CollectionPreviewRow(shown.size, previewWidth, { shown[it].key }) { index, tile ->
                                            CollectionTile(shown[index], thumbnailLoader, tile)
                                        }
                                    }
                                }
                            }
                            "dogs", "cats" -> {
                                if (!petsRendered && petCards.isNotEmpty()) {
                                    petsRendered = true
                                    flushTiles()
                                    item(key = "pets-header") { CollectionSectionHeader("pets", petsTitle, null) }
                                    item(key = "pets-preview") {
                                        CollectionPreviewRow(petCards.size, previewWidth, { petCards[it].key }) { index, tile ->
                                            CollectionTile(petCards[index], thumbnailLoader, tile)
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
                }
            }
        }
    }
    albumFolders?.dialogs?.invoke()
}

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
        body =
            if (availability == AlbumAvailability.VolumeUnavailable) {
                stringResource(R.string.collections_volume_unavailable)
            } else {
                pluralStringResource(R.plurals.collections_item_count, itemCount.toInt(), itemCount)
            },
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
            Row(Modifier.fillMaxWidth().padding(bottom = gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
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
private fun CollectionSectionHeader(id: String, title: String, onSeeAll: (() -> Unit)?, onNewFolder: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = GallerySpacing.Sm).heightIn(min = 48.dp),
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
    }
}

/** One horizontally scrolling row of square tiles. */
@Composable
private fun CollectionPreviewRow(
    count: Int,
    tileWidth: Dp,
    key: (Int) -> Any,
    tile: @Composable (Int, Modifier) -> Unit,
) {
    LazyRow(
        Modifier.fillMaxWidth().padding(bottom = CollectionTileGap),
        horizontalArrangement = Arrangement.spacedBy(CollectionTileGap),
    ) {
        items(count, key = key) { index -> tile(index, Modifier.width(tileWidth)) }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
private fun CollectionShortcuts(shortcuts: List<CollectionCardSpec>, wrap: Boolean) {
    val rowModifier = Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("collections-shortcuts")
    val gap = Arrangement.spacedBy(CollectionTileGap)
    // Compact keeps one scrollable row; wide layouts wrap so every shortcut stays visible.
    if (wrap) FlowRow(rowModifier, horizontalArrangement = gap, verticalArrangement = gap) {
        shortcuts.forEach { key(it.key) { ShortcutChip(it) } }
    } else {
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        // Keyed rows keep the first visible chip anchored; after a layout change start from the first one.
        val order = shortcuts.map { it.key }
        androidx.compose.runtime.LaunchedEffect(order) { listState.scrollToItem(0) }
        LazyRow(rowModifier, state = listState, horizontalArrangement = gap) {
            items(shortcuts, key = { it.key }) { ShortcutChip(it) }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ShortcutChip(card: CollectionCardSpec) {
    Surface(
        onClick = card.onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.heightIn(min = 48.dp)
            .semantics { contentDescription = "${card.title}. ${card.body}" }
            .then(card.tag?.let { Modifier.semantics { testTagsAsResourceId = true }.testTag(it) } ?: Modifier),
    ) {
        Row(
            Modifier.padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(32.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                card.icon?.let {
                    Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
                }
            }
            Text(card.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}


/** Loads one thumbnail for a tile, showing a cached bitmap at once and the loaded one when it arrives. */
@Composable
internal fun rememberTileBitmap(cover: MediaKey?, thumbnailLoader: ThumbnailLoader?, sizePx: Int = 512): android.graphics.Bitmap? {
    val thumbnailRequest = cover?.let { ThumbnailRequest(it, 0, sizePx, sizePx) }
    val cachedBitmap =
        remember(thumbnailRequest, thumbnailLoader) {
            thumbnailRequest?.let { request ->
                thumbnailLoader?.cached(request)
                    ?: thumbnailLoader?.bestCached(request.mediaKey, request.generationModified)
            }
        }
    val bitmap by
        produceState<android.graphics.Bitmap?>(
            initialValue = cachedBitmap,
            thumbnailRequest,
            thumbnailLoader,
        ) {
            if (thumbnailRequest == null || thumbnailLoader == null) {
                value = null
            } else {
                runCatching { thumbnailLoader.load(thumbnailRequest) }
                    .getOrNull()
                    ?.let { value = it }
            }
        }
    return bitmap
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
    val image = if (card.mosaic.isEmpty()) rememberTileBitmap(card.cover, thumbnailLoader) else null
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
        val overMedia = image != null || card.mosaic.isNotEmpty()
        if (card.mosaic.isNotEmpty()) {
            FolderMosaic(card.mosaic, thumbnailLoader, Modifier.fillMaxSize())
        }
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (overMedia) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.3f to Color.Transparent,
                        1f to GalleryOverlayTokens.ScrimBottom,
                    ),
                ),
            )
        } else if (card.icon != null) {
            GalleryShapeIllustration(
                card.icon,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                size = maxWidth * 0.46f,
                backdrop = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
        }
        Column(Modifier.align(Alignment.BottomStart).padding(if (dense) 8.dp else 12.dp)) {
            Text(
                card.title,
                style = if (dense) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                color = if (overMedia) GalleryOverlayTokens.Content else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                card.body,
                style = if (dense) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                color = if (overMedia) GalleryOverlayTokens.Content else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (card.folder) {
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(28.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(GalleryIcons.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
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
    val bitmap = rememberTileBitmap(cover, thumbnailLoader, sizePx = 256)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
