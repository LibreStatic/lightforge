package com.librestatic.lightforge

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoadPriority
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.feature.collections.SavedCollections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun albumFolderViewModel(gallery: GalleryViewModel): AlbumFolderViewModel = viewModel(
    factory = viewModelFactory { initializer {
        AlbumFolderViewModel(gallery.albumFolderRepository, gallery.virtualAlbums, gallery.physicalAlbums, gallery.hiddenAlbumItems)
    } },
)

/** The lists Collections draws: the saved ones until the library is ready, then its own. */
internal class CollectionsHomeLists(
    val saved: SavedCollections?,
    val folders: List<AlbumFolder>,
    val virtualAlbums: LazyPagingItems<AlbumSummary>,
    val physicalAlbums: LazyPagingItems<AlbumSummary>,
)

@Composable
internal fun rememberCollectionsHomeLists(gallery: GalleryViewModel, folders: AlbumFolderViewModel): CollectionsHomeLists {
    val top by folders.loadedTopFolders.collectAsState()
    val virtual = folders.topVirtualAlbums.collectAsLazyPagingItems()
    val physical = folders.topPhysicalAlbums.collectAsLazyPagingItems()
    val settled by folders.homeSettled.collectAsState()
    val saved = gallery.launchView.collections.takeIf { !settled }
    val savedVirtual = rememberFixedList(saved?.virtualAlbums)
    val savedPhysical = rememberFixedList(saved?.physicalAlbums)
    return CollectionsHomeLists(saved, saved?.folders ?: top.orEmpty(), savedVirtual ?: virtual, savedPhysical ?: physical)
}

@Composable
private fun rememberFixedList(items: List<AlbumSummary>?): LazyPagingItems<AlbumSummary>? =
    if (items == null) null else remember(items) { MutableStateFlow(fixedPage(items)) }.collectAsLazyPagingItems()

/** A complete list that is there from the first frame: Paging reads the value a state flow already holds. */
internal fun <T : Any> fixedPage(items: List<T>): PagingData<T> = PagingData.from(
    items,
    LoadStates(LoadState.NotLoading(false), LoadState.NotLoading(true), LoadState.NotLoading(false)),
)

/** Returns once [content] (null while incomplete) stays the same for [quietMillis], or after [maxWaitMillis]. */
@OptIn(FlowPreview::class)
internal suspend fun awaitSettled(content: Flow<Any?>, quietMillis: Long, maxWaitMillis: Long) {
    withTimeoutOrNull(maxWaitMillis) { content.distinctUntilChanged().debounce(quietMillis).first { it != null } }
}

/**
 * Reads Collections as soon as the app starts, whatever the screen, so it is ready when it is opened. It waits for
 * the first check of the phone's photos too: photos taken since the last visit would otherwise move the albums a few
 * seconds after they appeared. Afterwards it keeps the covers at hand and saves the page for the next launch.
 */
@OptIn(FlowPreview::class)
@Composable
internal fun CollectionsWarmUp(gallery: GalleryViewModel) {
    val folders = albumFolderViewModel(gallery)
    val virtualAlbums = folders.topVirtualAlbums.collectAsLazyPagingItems()
    val physicalAlbums = folders.topPhysicalAlbums.collectAsLazyPagingItems()
    val loader by gallery.thumbnailLoader.collectAsState()
    val limit = SavedCollections.SectionItems
    LaunchedEffect(gallery, folders, virtualAlbums, physicalAlbums) {
        if (folders.homeSettled.value) return@LaunchedEffect
        val libraryChecked = gallery.engineState.value.browsable()
        val content = combine(
            albumsOf(virtualAlbums, physicalAlbums), folders.loadedTopFolders, gallery.loadedMoments, gallery.loadedPets, gallery.engineState,
        ) { lists, top, moments, pets, engine ->
            if (lists == null || top == null || moments == null || pets == null || !engine.browsable()) null
            else listOf(lists, top, moments.take(limit), pets)
        }
        awaitSettled(
            content,
            quietMillis = if (libraryChecked) 0 else QuietMillis,
            maxWaitMillis = folders.createdAtMillis + MaxWaitMillis - SystemClock.elapsedRealtime(),
        )
        folders.homeSettled.value = true
    }
    val active = loader?.takeIf { it !== gallery.launchView.loader } ?: return
    val owner = remember(active) { Any() }
    DisposableEffect(active) { onDispose { active.releaseWindow(owner) } }
    LaunchedEffect(gallery, folders, virtualAlbums, physicalAlbums, active) {
        // With nothing saved yet, a short visit has to leave something for the next launch.
        if (gallery.launchView.hasCollections) folders.homeSettled.first { it }
        val lists = combine(
            albumsOf(virtualAlbums, physicalAlbums).filterNotNull(), folders.loadedTopFolders.filterNotNull(),
            gallery.loadedMoments.filterNotNull(), gallery.loadedPets.filterNotNull(), gallery.peopleSummaries,
        ) { (virtual, physical), top, moments, pets, people ->
            SavedCollections(
                folders = top, virtualAlbums = virtual, physicalAlbums = physical, moments = moments.take(limit),
                dogCount = pets.dogCount, dogCover = pets.dogCover, catCount = pets.catCount, catCover = pets.catCover,
                peopleCount = people.size.toLong(), peopleCover = people.firstNotNullOfOrNull { it.coverKey },
            )
        }
        combine(lists, gallery.documentCount, gallery.archiveCount, gallery.trashCount, gallery.qrPhotoCount) { page, documents, archive, trash, qr ->
            page.copy(documentCount = documents, archiveCount = archive, trashCount = trash, qrPhotos = qr)
        }.debounce { if (gallery.launchView.hasCollections) SaveDelayMillis else FirstSaveDelayMillis }.distinctUntilChanged().collectLatest { page ->
            val wanted = page.pictures()
            active.retainWindow(owner, loadAll(active, wanted))
            gallery.launchView.save(page, wanted, active)
        }
    }
}

/** Null while a list reloads: it can be empty for a moment, and that is not its content. */
private fun albumsOf(virtualAlbums: LazyPagingItems<AlbumSummary>, physicalAlbums: LazyPagingItems<AlbumSummary>) = snapshotFlow {
    val limit = SavedCollections.SectionItems
    if (virtualAlbums.loadState.refresh !is LoadState.NotLoading || physicalAlbums.loadState.refresh !is LoadState.NotLoading) null
    else virtualAlbums.itemSnapshotList.items.take(limit) to physicalAlbums.itemSnapshotList.items.take(limit)
}

/** The covers of the page, asked for exactly as its tiles do. */
internal fun SavedCollections.pictures(): List<ThumbnailRequest> {
    fun request(key: MediaKey, size: Int) = ThumbnailRequest(key, 0, size, size)
    val covers = (virtualAlbums + physicalAlbums).mapNotNull { it.cover } +
        moments.mapNotNull { row -> row.coverVolumeName?.let { volume -> row.coverMediaStoreId?.let { MediaKey(volume, it) } } } +
        listOfNotNull(dogCover, catCover)
    val mosaics = folders.take(SavedCollections.SectionItems).flatMap { it.covers.take(4) }
    return covers.distinct().map { request(it, SavedCollections.CoverPx) } +
        (mosaics.distinct() - covers.toSet()).map { request(it, SavedCollections.MosaicPx) }
}

private suspend fun loadAll(loader: ThumbnailLoader, wanted: List<ThumbnailRequest>): Map<ThumbnailRequest, Bitmap> {
    val loaded = HashMap<ThumbnailRequest, Bitmap>()
    for (request in wanted) {
        try { loaded[request] = loader.load(request, ThumbnailLoadPriority.Prefetch) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* The tile shows its own placeholder. */ }
    }
    return loaded
}

/** The first check is over, or there is none to wait for. */
private fun LibraryEngineState.browsable() = this != LibraryEngineState.Starting && this != LibraryEngineState.Indexing

private const val QuietMillis = 350L
private const val MaxWaitMillis = 6_000L
private const val SaveDelayMillis = 1_500L
private const val FirstSaveDelayMillis = 300L
