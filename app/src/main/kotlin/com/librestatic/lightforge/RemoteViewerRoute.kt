package com.librestatic.lightforge

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.librestatic.lightforge.core.data.FileDetails
import com.librestatic.lightforge.core.designsystem.GalleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.designsystem.LocalMediaDragOutProvider
import com.librestatic.lightforge.core.designsystem.galleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.mediastore.ScopedMediaOperations
import com.librestatic.lightforge.core.mediastore.frameStillRelativePath
import com.librestatic.lightforge.core.model.CheapMediaDetails
import com.librestatic.lightforge.core.model.ExifLoadResult
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.isServer
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import com.librestatic.lightforge.feature.details.DetailsContent
import com.librestatic.lightforge.feature.motionphotos.MotionPhotoContent
import com.librestatic.lightforge.feature.motionphotos.MotionPhotoInput
import com.librestatic.lightforge.feature.motionphotos.MotionPhotoPublicationKind
import com.librestatic.lightforge.feature.motionphotos.MotionPhotoSession
import com.librestatic.lightforge.feature.motionphotos.R as MotionR
import com.librestatic.lightforge.feature.places.BundledGazetteer
import com.librestatic.lightforge.feature.places.OfflineGazetteer
import com.librestatic.lightforge.feature.places.rememberPlaceNames
import com.librestatic.lightforge.feature.remotealbums.RemoteScreen
import com.librestatic.lightforge.feature.remotealbums.R as RemoteR
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsData
import com.librestatic.lightforge.feature.remotealbums.RemoteDialog
import com.librestatic.lightforge.feature.remotealbums.RemoteMedia
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.remotealbums.RemoteOpeningNotice
import com.librestatic.lightforge.feature.remotealbums.publicMimeType
import com.librestatic.lightforge.feature.viewer.PhotoFailure
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import com.librestatic.lightforge.feature.viewer.PhotoPreviewTransition
import com.librestatic.lightforge.feature.viewer.PhotoViewerPipeline
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowItem
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * The viewer of the app on a remote file: first the small picture, then the full photo when it arrives. The viewer
 * itself is the one of the device, [ViewerHost]; [rememberServerViewerSource] is what changes.
 */
@Composable
internal fun RemoteViewer(
    model: RemoteAlbumsViewModel,
    ref: RemoteMediaRef,
    data: RemoteAlbumsData,
    /** What the person chose for the sound since the viewer was opened. */
    muted: MutableState<Boolean?> = remember { mutableStateOf(null) },
) {
    HideMiniPlayer()
    val controller = model.controller
    val opening by controller.opening.collectAsState()
    val folder by controller.folder.collectAsState()
    val libraryView by controller.libraryView.collectAsState()
    val sort by controller.sort.collectAsState()
    val current = opening?.takeIf { it.ref == ref }
    val uri = current?.uri
    val tiles = model.engine.tiles
    val media: RemoteMedia = remember(ref, uri) { tiles.media(ref) }
    // Kept while it has room on both sides, so that the strip of the viewer stays still.
    val last = remember(folder?.content, libraryView.filters, sort) { arrayOfNulls<List<RemoteMediaRef>>(1) }
    val nearby =
        remember(ref, last) {
            val kept = last[0]
            val position = kept?.indexOf(ref) ?: -1
            val stays = kept != null && position >= 0 && (kept.size <= ViewerMargin * 4 || position in ViewerMargin..kept.lastIndex - ViewerMargin)
            (if (stays) kept else controller.viewerMedia(ref).let { if (it == kept) kept else it }).also { last[0] = it }
        }
    val items = remember(nearby) { nearby.map(tiles::media) }.ifEmpty { listOf(media) }
    val photo = rememberServerPhoto(model, ref, uri)
    val gallery = viewModel<GalleryViewModel>()
    // Only a photo that is also in Photos can be a favourite or archived: the app keeps both there.
    val library by produceState<TimelineMedia?>(null, ref) { value = gallery.serverPhoto(ref) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var place by rememberSaveable { mutableStateOf(ServerViewerPlace.Viewer) }
    BackHandler(enabled = place == ServerViewerPlace.Viewer) { if (showDetails) showDetails = false else controller.back() }
    val activity = LocalActivity.current
    val foldInfo = rememberFoldInfo(activity)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val adaptiveInfo = galleryAdaptiveLayoutInfo(maxWidth, foldInfo, maxHeight)
        // Whatever covers the viewer takes its place, so that nothing plays behind it.
        when {
            place == ServerViewerPlace.Slideshow ->
                ServerSlideshow(model, media, data, gallery, adaptiveInfo) { last ->
                    place = ServerViewerPlace.Viewer
                    if (last != null && last != ref) controller.show(last)
                }
            place == ServerViewerPlace.MotionPhoto && uri != null ->
                ServerMotionPhoto(uri, onBack = { place = ServerViewerPlace.Viewer })
            // Dragging out with a mouse names photos of the library, and these are not in it.
            else -> CompositionLocalProvider(LocalMediaDragOutProvider provides null) {
                ViewerHost(
                    media = media,
                    mediaItems = items,
                    source = rememberServerViewerSource(
                        model = model,
                        gallery = gallery,
                        media = media,
                        address = uri,
                        allowChanges = data.settingsFor(ref.connectionId).allowChanges,
                        showDetails = showDetails,
                        library = library,
                        onSlideshow = { place = ServerViewerPlace.Slideshow },
                        onMotionPhoto = { place = ServerViewerPlace.MotionPhoto },
                    ),
                    photoState = photo,
                    adjacentPhotoStates = emptyMap(),
                    thumbnailLoader = tiles.loader,
                    viewModel = gallery,
                    adaptiveInfo = adaptiveInfo,
                    showDetails = showDetails,
                    onShowDetails = { showDetails = true },
                    onHideDetails = { showDetails = false },
                    onBack = controller::back,
                    // The pages can come to rest after Back closed the viewer, while it is still leaving
                    // the screen: showing that photo would open the viewer again.
                    onSelectMedia = {
                        val open = controller.screens.value.lastOrNull() is RemoteScreen.Viewer
                        if (open) (it as? RemoteMedia)?.let { chosen -> controller.show(chosen.ref) }
                    },
                    sessionVideoMuted = muted.value,
                    onSessionVideoMutedChange = { muted.value = it },
                )
            }
        }
    }
}

/**
 * The photo of [ref], in one state from the small picture to the full one, which is read from [address] when it arrives:
 * nothing starts over then. Null for a video.
 */
@Composable
internal fun rememberServerPhoto(model: RemoteAlbumsViewModel, ref: RemoteMediaRef, address: Uri?): PhotoLoadState? {
    val context = LocalContext.current
    val tiles = model.engine.tiles
    val pipeline = remember { PhotoViewerPipeline(NativeImageDecoder(context)) }
    val size = LocalWindowInfo.current.containerSize
    var photo by remember(ref) { mutableStateOf(tiles.cached(ref)?.let(PhotoLoadState::Thumbnail) as PhotoLoadState?) }
    LaunchedEffect(ref) {
        if (photo == null) tiles.load(ref) { if (photo == null || photo is PhotoLoadState.Thumbnail) photo = PhotoLoadState.Thumbnail(it) }
    }
    LaunchedEffect(ref, address) {
        if (address == null || ref.kind != MediaKind.Image) return@LaunchedEffect
        val small = (photo as? PhotoLoadState.Thumbnail)?.bitmap ?: tiles.cached(ref)
        pipeline.load(address, size.width.coerceAtLeast(1), size.height.coerceAtLeast(1), small).collect {
            photo = if (it is PhotoLoadState.Ready) it.copy(thumbnailTransition = PhotoPreviewTransition.Crossfade) else it
        }
    }
    return photo.takeIf { ref.kind == MediaKind.Image }
}

private enum class ServerViewerPlace { Viewer, Slideshow, MotionPhoto }

/**
 * The server's side of the viewer. Everything here reads the file through the engine of the servers, never through the
 * library. Moving to the trash or to the private album and changing the date or the place in the file are not here
 * because a server has none of that: see [ViewerItemActions.allowedFor], which keeps them out in any case. Being a
 * favourite and being archived are kept in the app and the server is not told.
 */
@Composable
internal fun rememberServerViewerSource(
    model: RemoteAlbumsViewModel,
    gallery: GalleryViewModel,
    media: RemoteMedia,
    /** Null until the file can be read: complete for a photo, from the server for a video. */
    address: Uri?,
    allowChanges: Boolean,
    showDetails: Boolean,
    /** The same photo in Photos; null when its album is not shown there. */
    library: TimelineMedia?,
    onSlideshow: (() -> Unit)?,
    onMotionPhoto: () -> Unit,
    onArchived: () -> Unit = {},
): ViewerItemSource {
    val controller = model.controller
    val context = LocalContext.current
    val settings by gallery.gallerySettings.collectAsState()
    val opening by controller.opening.collectAsState()
    val ref = media.ref
    val photo = ref.kind == MediaKind.Image
    var hasMotion by remember(ref) { mutableStateOf(false) }
    LaunchedEffect(ref, address) {
        hasMotion = photo && address != null && MotionPhotoSession.inspect(context, MotionPhotoInput(address))
    }
    fun openWith(intent: Intent) = context.launchChooser(intent)
    return ViewerItemSource(
        address = address,
        positions = remember(model, media, settings.playback.rememberVideoPosition) {
            val remembers = settings.playback.rememberVideoPosition
            object : ViewerPositions {
                override suspend fun saved() =
                    withContext(Dispatchers.IO) { model.videoPositions.restored(ref.key, media.durationMillis) }

                override fun save(positionMillis: Long, durationMillis: Long) {
                    model.viewModelScope.launch(Dispatchers.IO) { model.videoPositions.save(ref.key, positionMillis, durationMillis, remembers) }
                }
            }
        },
        actions = { video ->
            serverMarks(gallery, library, onArchived).copy(
                onShare = { controller.share(listOf(ref)) },
                onShareSanitized = { controller.share(listOf(ref), withoutLocation = true) },
                onEdit = { controller.edit(ref) },
                onRename = if (allowChanges) ({ controller.ask(RemoteDialog.RenameMedia(ref)) }) else null,
                onCopy = { controller.download(listOf(ref)) },
                downloadLabel = stringResource(RemoteR.string.remote_albums_download),
                onOpenWith = address?.let { { openWith(ScopedMediaOperations.viewIntent(it, ref.publicMimeType)) } },
                onSetAs = address?.takeIf { photo }?.let { { openWith(ScopedMediaOperations.setAsIntent(it, ref.publicMimeType)) } },
                onPrint = address?.takeIf { photo }?.let { { ScopedMediaOperations.printImage(context, it, ref.name) } },
                onDelete = if (allowChanges) ({ controller.ask(RemoteDialog.DeleteMedia(listOf(ref))) }) else null,
                deleteLabel = stringResource(RemoteR.string.remote_albums_delete),
                onMotionPhoto = onMotionPhoto.takeIf { hasMotion },
                motionPhotoLabel = stringResource(MotionR.string.motion_title),
                onSlideshow = onSlideshow,
                onCast = rememberServerCastAction(
                    media, address, model.engine, settings.playback.castToTv, settings.operations.shareWithoutLocationByDefault, video,
                ),
                onSaveFrame = address?.takeIf { !photo }?.let { { position -> gallery.saveServerVideoFrame(media.frameSource(it), position) } },
                onSaveSlowMotionClip = { clip ->
                    controller.whenComplete(ref) {
                        val file = withContext(Dispatchers.IO) { model.engine.originals.cached(ref) }
                        if (file != null) gallery.saveServerSlowMotionClip(Uri.fromFile(file), media.durationMillis, clip.startMillis, clip.endMillis)
                    }
                },
                onAddSubtitleFile = rememberVideoSubtitleRoute(video, null, gallery),
            )
        },
        details = { padding -> ServerViewerDetails(model, gallery, media, address, showDetails, padding) },
        notice = {
            opening?.takeIf { it.ref == ref }?.let {
                RemoteOpeningNotice(
                    it,
                    onRetry = {
                        if (model.engine.sessions.identityInQuestion(ref.connectionId)) {
                            controller.checkIdentity(ref.connectionId)
                        } else {
                            model.engine.sessions.retry(ref.connectionId)
                            controller.openOriginal(ref, anyNetwork = false)
                        }
                    },
                    onOpenAnyway = { controller.openOriginal(ref, anyNetwork = true) },
                )
            }
        },
    )
}

/** Favourite and archive for a photo of a server that is in Photos; nothing for any other. */
@Composable
internal fun serverMarks(gallery: GalleryViewModel, library: TimelineMedia?, onArchived: () -> Unit): ViewerItemActions {
    if (library?.key?.isServer != true) return ViewerItemActions()
    val favorite by remember(library.key) { gallery.isFavorite(library) }.collectAsState(initial = library.isFavorite)
    val archived by remember(library.key) { gallery.isArchived(library) }.collectAsState(initial = false)
    return ViewerItemActions(
        isFavorite = favorite,
        onToggleFavorite = { gallery.setServerMediaFavorite(library, !favorite) },
        onArchive = {
            gallery.setMediaArchived(library, !archived)
            onArchived()
        },
        archiveLabel = stringResource(if (archived) R.string.archive_unarchive else R.string.archive_move),
    )
}

private fun RemoteMedia.frameSource(address: Uri) =
    VideoFrameSource(
        uri = address,
        displayName = displayName,
        volumeName = MediaStore.VOLUME_EXTERNAL_PRIMARY,
        relativePath = frameStillRelativePath(null),
        dateTakenMillis = ref.modifiedMillis.takeIf { it > 0 } ?: System.currentTimeMillis(),
        width = width,
        height = height,
    )

/** What the server and the file say. The file is only read while the panel is [open], and leaving stops it. */
@Composable
private fun ServerViewerDetails(
    model: RemoteAlbumsViewModel,
    gallery: GalleryViewModel,
    media: RemoteMedia,
    address: Uri?,
    open: Boolean,
    padding: PaddingValues,
) {
    val context = LocalContext.current
    val ref = media.ref
    var attempt by remember(ref) { mutableIntStateOf(0) }
    var loading by remember(ref) { mutableStateOf(true) }
    var read by remember(ref) { mutableStateOf<FileDetails?>(null) }
    LaunchedEffect(ref, address, open, attempt) {
        if (!open || address == null || read?.exif != null) return@LaunchedEffect
        loading = true
        try {
            read = readServerDetails(ref, address, gallery) { ServerVideo(context, model.engine, ref, address).open() }
        } finally {
            loading = false
        }
    }
    val server by produceState<String?>(null, ref.connectionId) {
        value = withContext(Dispatchers.IO) { model.engine.connection(ref.connectionId)?.name }
    }
    val technical = read?.technical
    val stream = technical?.videoStreams?.firstOrNull()
    val exif = read?.exif
    DetailsContent(
        cheap = CheapMediaDetails(
            key = media.mediaKey,
            displayName = ref.name,
            mimeType = ref.publicMimeType,
            sizeBytes = ref.size,
            width = media.width.takeIf { it > 0 } ?: stream?.width ?: 0,
            height = media.height.takeIf { it > 0 } ?: stream?.height ?: 0,
            durationMillis = media.durationMillis.takeIf { it > 0 } ?: technical?.container?.durationMillis ?: 0,
            timelineSortMillis = ref.modifiedMillis,
            relativePath = server.orEmpty() + ref.path.parent?.toString().orEmpty(),
        ),
        // A video never has them, and saying so does not need the file.
        exif = exif ?: ExifLoadResult.NotAnImage.takeIf { ref.kind == MediaKind.Video },
        isExifLoading = ref.kind == MediaKind.Image && address != null && loading,
        onLoadExif = { attempt++ },
        technical = technical,
        modifier = Modifier.fillMaxSize(),
        placeName = rememberPlaceName((exif as? ExifLoadResult.Ready)?.details?.location?.let { it.latitude to it.longitude }),
        showTitle = false,
        contentPadding = padding,
    )
}

private suspend fun readServerDetails(
    ref: RemoteMediaRef,
    address: Uri,
    gallery: GalleryViewModel,
    open: () -> android.media.MediaDataSource,
): FileDetails? {
    if (ref.kind == MediaKind.Image) return gallery.fileDetails(address, ref.publicMimeType, null)
    var video: android.media.MediaDataSource? = null
    return try {
        // Outside the block, so that it is closed when the panel goes away just as the video opens.
        runInterruptible(Dispatchers.IO) { video = open() }
        gallery.fileDetails(address, ref.publicMimeType, video)
    } catch (_: IOException) {
        null
    } finally {
        video?.close()
    }
}

/** The city at a place, from the list that comes with the app; it is only read for a photo that has a place. */
@Composable
private fun rememberPlaceName(location: Pair<Double, Double>?): String? {
    val names = rememberPlaceNames()
    val city by produceState<OfflineGazetteer.CityEntry?>(null, location) {
        value = location?.let { (latitude, longitude) ->
            withContext(Dispatchers.Default) { OfflineGazetteer(BundledGazetteer.load()).reverseGeocode(latitude, longitude)?.city }
        }
    }
    return city?.let(names::city)
}

/**
 * The photos and videos of the folder, one after another. Each photo is brought from the server when its turn comes, and
 * what the settings do not allow to open on this network is left out.
 */
@Composable
private fun ServerSlideshow(
    model: RemoteAlbumsViewModel,
    current: RemoteMedia,
    data: RemoteAlbumsData,
    gallery: GalleryViewModel,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    onExit: (RemoteMediaRef?) -> Unit,
) {
    val context = LocalContext.current
    val engine = model.engine
    val refs = remember { HashMap<Uri, RemoteMediaRef>() }
    fun mayOpen(ref: RemoteMediaRef) = data.settingsFor(ref.connectionId).mayOpen(ref.kind, engine.network())
    DisposableEffect(engine) { onDispose { engine.cache.hold(SlideshowUse, emptySet()) } }
    SlideshowStage(
        load = {
            val all = model.controller.slideshowMedia(current.ref)
            withContext(Dispatchers.IO) {
                val videos = mayOpen(current.ref.copy(kind = MediaKind.Video))
                all.filter { it.kind == MediaKind.Image || videos || engine.originals.has(it) }.map { ref ->
                    engine.show(ref)
                    SlideshowItem(engine.tiles.media(ref), RemoteMediaProvider.uri(context, ref)).also { refs[it.uri] = ref }
                }
            }
        },
        startId = current.viewerId,
        loadPhoto = { uri ->
            flow {
                val ref = refs[uri]
                val ready = ref != null && try {
                    engine.cache.hold(SlideshowUse, setOf(ref.key))
                    if (withContext(Dispatchers.IO) { engine.originals.has(ref) || mayOpen(ref) }) {
                        engine.fetchWhole(ref)
                        true
                    } else false
                } catch (_: IOException) {
                    false
                }
                if (ready) emitAll(gallery.slideshowPhoto(uri)) else emit(PhotoLoadState.Error(PhotoFailure.CorruptOrUnsupported))
            }
        },
        viewModel = gallery,
        adaptiveInfo = adaptiveInfo,
        thumbnailLoader = engine.tiles.loader,
        onExit = { last -> onExit(refs.values.firstOrNull { engine.tiles.media(it).viewerId == last }) },
    )
}

private const val SlideshowUse = "slideshow"

/** The moving part of a photo of a server. Choosing another cover is not offered: only the library can keep it. */
@Composable
internal fun ServerMotionPhoto(address: Uri, onBack: () -> Unit) {
    val context = LocalContext.current
    fun mime(kind: MotionPhotoPublicationKind) = if (kind == MotionPhotoPublicationKind.Clip) "video/mp4" else "image/jpeg"
    fun launch(intent: Intent, uri: Uri) {
        intent.clipData = android.content.ClipData.newUri(context.contentResolver, "Motion Photo", uri)
        context.startActivity(Intent.createChooser(intent, null))
    }
    MotionPhotoContent(
        input = remember(address) { MotionPhotoInput(address) },
        keyFrameTimeUs = null,
        onSetKeyFrame = null,
        onBack = onBack,
        onOpen = { _, uri, kind -> launch(ScopedMediaOperations.viewIntent(uri, mime(kind)), uri) },
        onShare = { _, uri, kind ->
            launch(
                Intent(Intent.ACTION_SEND).setType(mime(kind)).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                uri,
            )
        },
    )
}

private const val ViewerMargin = 60
