package com.librestatic.lightforge

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.TerminalSeparatorType
import androidx.paging.insertFooterItem
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.data.AudioListRequest
import com.librestatic.lightforge.core.data.AudioScope
import com.librestatic.lightforge.core.data.audioRequest
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.designsystem.AudioGridTile
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.preferences.GallerySettings
import com.librestatic.lightforge.feature.album.AlbumAudio
import com.librestatic.lightforge.feature.folders.FolderAudio
import com.librestatic.lightforge.feature.folders.FolderExplorerUiState
import com.librestatic.lightforge.feature.folders.FolderFileFilter
import com.librestatic.lightforge.feature.photos.LocalTimelineAudioTile
import com.librestatic.lightforge.feature.photos.PhotosAudioList
import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.feature.photos.PictureFilters
import com.librestatic.lightforge.feature.photos.rememberGridScrollLabels
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** The chips of Photos, with the one of audio after the videos, as in an album. */
internal val PhotosAndAudioFilters: List<PhotosFilter> =
    PictureFilters.flatMap { if (it == PhotosFilter.Videos) listOf(it, PhotosFilter.Audio) else listOf(it) }

/** What the chips of Photos show and do. */
internal class PhotosAudio(
    val filters: Set<PhotosFilter>,
    val list: PhotosAudioList?,
    val offered: List<PhotosFilter>,
    val onToggle: (PhotosFilter) -> Unit,
)

/**
 * The Audio chip of Photos. It is about what is on the screen now and not a setting: the library, the viewer and
 * everything else that follows the filter of Photos go on with the photos they had.
 */
@Composable
internal fun rememberPhotosAudio(gallery: GalleryViewModel, settings: GallerySettings, choosing: Boolean): PhotosAudio {
    var open by rememberSaveable { mutableStateOf(false) }
    // The person came for photos to make something with: audio is of no use there.
    if (choosing && open) open = false
    val access = rememberAudioAccess(gallery.permissions, gallery::onPermissionRequestResult)
    val mixed = settings.audio.mixIntoLibrary
    var mixedBefore by rememberSaveable { mutableStateOf(mixed) }
    LaunchedEffect(mixed) {
        // Without the permission the switch would change nothing: it is asked for once each time it is turned on.
        if (mixed && !access.granted && (access.neverAsked || !mixedBefore)) access.request()
        mixedBefore = mixed
    }
    val gridState = rememberLazyGridState()
    val request = remember(settings.library.sort, settings.library.ascending, settings.library.shuffleSeed, settings.audio.kinds) {
        settings.library.audioRequest(settings.audio.kinds)
    }
    fun toggle(value: PhotosFilter) {
        val wasOpen = open
        open = value == PhotosFilter.Audio && !wasOpen
        when {
            value == PhotosFilter.Audio -> if (!wasOpen) gallery.clearSelection()
            // From audio, a chip chooses its kind, also when it was one of the chosen ones before.
            wasOpen -> gallery.updateGallerySettings {
                it.copy(library = it.library.withPhotosFilterToggled(PhotosFilter.All).withPhotosFilterToggled(value))
            }
            else -> gallery.updateGallerySettings { it.copy(library = it.library.withPhotosFilterToggled(value)) }
        }
    }
    val list = PhotosAudioList(gridState) { topPadding ->
        AudioListPane(gallery, request, gridState, topPadding = topPadding, onShowEverything = { toggle(PhotosFilter.All) })
    }
    return PhotosAudio(
        filters = if (open) setOf(PhotosFilter.Audio) else settings.library.photosFilters(),
        list = list.takeIf { open },
        offered = if (choosing) PictureFilters else PhotosAndAudioFilters,
        onToggle = ::toggle,
    )
}

/**
 * The Audio chip of an album that is a folder of the device; null for the other ones, which only hold photos and
 * videos. A folder with nothing but audio opens on it.
 */
@Composable
internal fun rememberAlbumAudio(
    gallery: GalleryViewModel,
    album: AlbumSummary,
    sort: AlbumSort,
    photos: LazyPagingItems<TimelineMedia>,
): AlbumAudio? {
    val folder = album.key as? AlbumKey.Physical ?: return null
    if (album.availability == AlbumAvailability.VolumeUnavailable) return null
    val settings by gallery.gallerySettings.collectAsStateWithLifecycle()
    val seed by AlbumShuffle.seed.collectAsStateWithLifecycle()
    val request = remember(folder, sort, settings.audio.kinds, seed) {
        AudioListRequest(AudioScope.Album(folder.volumeName, folder.bucketId), settings.audio.kinds, sort, seed)
    }
    val model = viewModel<AudioListViewModel>()
    // Not the count of the folder before while this one is read.
    val count by key(request) { remember(model) { model.count(request) }.collectAsStateWithLifecycle(0L) }
    // Null until the person chooses.
    var chosen by rememberSaveable(folder.volumeName, folder.bucketId) { mutableStateOf<Boolean?>(null) }
    val open = chosen ?: (photos.loadState.refresh is LoadState.NotLoading && photos.itemCount == 0 && count > 0)
    val gridState = rememberLazyGridState()
    return AlbumAudio(
        open = open,
        onOpenChange = {
            if (it) gallery.clearSelection()
            chosen = it
        },
    ) { header ->
        AudioListPane(gallery, request, gridState, onShowEverything = { chosen = false }, header = header)
    }
}

/** The audio of the folder that the explorer shows, or null while it shows only photos and videos. */
@Composable
internal fun rememberFolderAudio(gallery: GalleryViewModel, state: FolderExplorerUiState, model: AudioListViewModel): FolderAudio? {
    val folder = (state as? FolderExplorerUiState.Folder)?.sounds ?: return null
    val settings by gallery.gallerySettings.collectAsStateWithLifecycle()
    val seed by AlbumShuffle.seed.collectAsStateWithLifecycle()
    val request = remember(folder, settings.audio.kinds, seed) {
        AudioListRequest(
            AudioScope.Folder(folder.volumeName, folder.relativePath, folder.includeSubfolders), settings.audio.kinds,
            folder.sort.toAlbumSort(), seed,
        )
    }
    val access = rememberAudioAccess(gallery.permissions, gallery::onPermissionRequestResult)
    val alone = folder.filter == FolderFileFilter.Audio
    LaunchedEffect(access, alone) { if (alone && !access.granted && access.neverAsked) access.request() }
    LaunchedEffect(request) { model.enter(request) }
    val items = remember(model, request) { model.pages(request) }.collectAsLazyPagingItems()
    val selected by model.selected.collectAsStateWithLifecycle()
    val labels = rememberGridScrollLabels()
    return FolderAudio(
        count = items.itemCount,
        key = items.itemKey { it.audioId },
        message = { modifier ->
            when (audioListState(access.granted, items.itemCount, items.loadState.refresh is LoadState.Loading)) {
                AudioListState.NeedsAccess -> AudioAccessLine(stringResource(R.string.audio_list_access_body), access.request, modifier)
                AudioListState.Empty -> Text(
                    stringResource(R.string.audio_list_empty_folder), modifier, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> Unit
            }
        },
        scrollLabel = { index -> index.takeIf { it in 0 until items.itemCount }?.let(items::peek)?.let { labels.of(it, request.order) } },
    ) { index, edgePx ->
        val item = if (index < items.itemCount) items[index] else null
        if (item == null) {
            MediaGridTilePlaceholder()
        } else {
            AudioTile(item, model, edgePx, item.audioId in selected, selected.isNotEmpty(), longPressSelects = true) {
                model.play(item, settings.audio)
            }
        }
    }
}

/** The folders of the device that have only audio, as albums; none when [kinds] is empty. */
internal fun audioAlbums(database: GalleryDatabase, kinds: Set<AudioKind>): Flow<List<AlbumSummary>> =
    if (kinds.isEmpty()) flowOf(emptyList())
    else database.audioDao().onlyAudioFolders(kinds.map { it.key }).distinctUntilChanged().map { rows ->
        rows.mapNotNull { row ->
            AlbumSummary(
                key = AlbumKey.Physical(row.volumeName, row.bucketId ?: return@mapNotNull null),
                name = row.displayName ?: row.relativePath.orEmpty().trimEnd('/').substringAfterLast('/'),
                itemCount = row.directCount,
                latestSortMillis = row.maxSortMillis,
                cover = null,
                availability = AlbumAvailability.Available,
            )
        }
    }

/** These albums after all the others. */
internal fun Flow<PagingData<AlbumSummary>>.withAudioAlbums(audio: Flow<List<AlbumSummary>>): Flow<PagingData<AlbumSummary>> =
    combine(this, audio) { page, more -> more.fold(page) { all, album -> all.insertFooterItem(TerminalSeparatorType.FULLY_COMPLETE, album) } }

/** An audio file among the photos of Photos. There it only plays: it is selected in the Audio list. */
@Composable
internal fun PhotosAudioTile(gallery: GalleryViewModel, media: TimelineMedia, edgePx: Int, enabled: Boolean) {
    val model = viewModel<AudioListViewModel>()
    val settings by gallery.gallerySettings.collectAsStateWithLifecycle()
    val item by produceState<AudioItemEntity?>(null, media.key, media.generationModified) { value = model.item(media.key) }
    val shown = item
    if (shown == null) AudioGridTile(media.displayName.orEmpty(), media.durationMillis)
    else AudioTile(
        shown, model, edgePx, selected = false, selecting = false, modifier = Modifier.alpha(if (enabled) 1f else 0.38f), selectable = false,
    ) { if (enabled) model.play(shown, settings.audio) }
}

@Composable
internal fun providesAudioTile(gallery: GalleryViewModel): ProvidedValue<*> = LocalTimelineAudioTile provides remember(gallery) {
    { media, edgePx, enabled -> PhotosAudioTile(gallery, media, edgePx, enabled) }
}
