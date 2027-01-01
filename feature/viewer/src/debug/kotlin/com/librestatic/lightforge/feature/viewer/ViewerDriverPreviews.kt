package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.CancellationSignal
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import com.librestatic.lightforge.core.designsystem.GalleryFoldInfo
import com.librestatic.lightforge.core.designsystem.GalleryFoldOrientation
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.frameinterpolation.FrameInterpolationBackend
import com.librestatic.lightforge.core.designsystem.galleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.preferences.VideoScrubbingMode
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.details.DetailsContent
import com.librestatic.lightforge.feature.details.DetailsPreviewData
import com.librestatic.lightforge.feature.viewer.shared.FaceToFaceViewer
import com.librestatic.lightforge.feature.viewer.shared.OuterDisplayContent
import com.librestatic.lightforge.feature.viewer.shared.SharedZoom

// Debug-only, zero-argument entry points for tools/compose-driver and Android Studio previews.
// They feed fake media into the real ViewerContent inside the real ViewerDetailsScaffold, so the
// swipe-up gesture, the Details sheet/side panel and the chrome all run as in the app.

/** A photo with its chrome and thumbnail strip; Details closed. */
@Preview
@Composable
fun ViewerPhotoPreview() = ViewerPreviewFrame(selected = 13, detailsOpen = false)

/** The same photo with Details open: a half sheet on phones, a side panel on wide windows. */
@Preview
@Composable
fun ViewerPhotoDetailsPreview() = ViewerPreviewFrame(selected = 13, detailsOpen = true)

/** A paused video with the immersive controls. */
@Preview
@Composable
fun ViewerVideoPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false)

/** A motion photo: its play button shares the top bar with the date. */
@Preview
@Composable
fun ViewerMotionPhotoPreview() = ViewerPreviewFrame(selected = 13, detailsOpen = false, motion = true)

/** Face to face on a foldable with a vertical hinge: left and right halves around the gap (w673dp-h841dp). */
@Preview
@Composable
fun ViewerFaceToFaceVerticalHingePreview() = FaceToFacePreviewFrame(selected = 13, hinge = PreviewHinge.Vertical)

/** Face to face without a fold on a portrait window: top and bottom halves, the top one upside down. */
@Preview
@Composable
fun ViewerFaceToFaceHorizontalPreview() = FaceToFacePreviewFrame(selected = 13, hinge = PreviewHinge.None)

/** Face to face on a video: surfaces per half are mirror outputs, here shown with their posters. */
@Preview
@Composable
fun ViewerFaceToFaceVideoPreview() = FaceToFacePreviewFrame(selected = 12, hinge = PreviewHinge.Vertical)

/** What the outer screen shows: the photo fitted full screen at the presenter's zoom (w411dp-h960dp). */
@Preview
@Composable
fun ViewerOuterDisplayPanePreview() = LightforgeTheme {
    val photo = remember { PhotoLoadState.Thumbnail(fakePhoto(1200, 900, 13)) }
    OuterDisplayContent(
        media = previewItems[13],
        photoState = photo,
        videoController = null,
        thumbnailLoader = null,
        zoom = SharedZoom(scale = 1.6f, panX = 0.1f, panY = 0f),
    )
}

/** The viewer while the media is mirrored on the outer screen: the chip sits in the top bar. */
@Preview
@Composable
fun ViewerSharingIndicatorPreview() = ViewerPreviewFrame(selected = 13, detailsOpen = false, sharing = true)

/** An item that cannot be opened (expired grant, moved or deleted file). */
@Preview
@Composable
fun ViewerMediaUnavailablePreview() = LightforgeTheme { ViewerMediaUnavailable(onClose = {}) }

/** A photo opened from the trash: the pill offers Restore and Delete permanently only. */
@Preview
@Composable
fun ViewerTrashPreview() = ViewerPreviewFrame(selected = 13, detailsOpen = false, trashed = true)

/**
 * The video with the save offer left by a finished hold. The overlay is stacked over the real
 * viewer because the session state is not fakeable; production draws it in the same place.
 */
@Preview
@Composable
fun ViewerSlowMotionSavePreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false) {
    SlowMotionOverlay(
        state = HoldSlowMotionState.ReadyToSave(SlowMotionClip(Uri.EMPTY, 4_000, 6_000)),
        saveProgress = null,
        onSave = {},
        onDismiss = {},
        onCancelSave = {},
    )
}

/** The save offer while the clip is being written: a spinner and Cancel. */
@Preview
@Composable
fun ViewerSlowMotionSavingPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false) {
    SlowMotionOverlay(
        state = HoldSlowMotionState.ReadyToSave(SlowMotionClip(Uri.EMPTY, 4_000, 6_000)),
        saveProgress = 0.4f,
        onSave = {},
        onDismiss = {},
        onCancelSave = {},
    )
}

/** The 0.25× preview frame with its speed badge under the top bar. */
@Preview
@Composable
fun ViewerSlowMotionPlayingPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false) {
    val frame = remember { fakePhoto(320, 180, 12) }
    SlowMotionOverlay(
        state = HoldSlowMotionState.Playing(frame, 5_000, FrameInterpolationBackend.Vulkan),
        saveProgress = null,
        onSave = {},
        onDismiss = {},
        onCancelSave = {},
    )
}

/** The paused video chrome: thumbnail strip, speed chip, save frame and mute. */
@Preview
@Composable
fun ViewerVideoPipButtonPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false)

/** The frame strip under a paused video, closed: click the middle thumbnail to open it into frames. */
@Preview
@Composable
fun ViewerVideoFilmstripPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false, filmstrip = true, withTracks = true)

/** The same strip on the first item, with nothing to its left. */
@Preview
@Composable
fun ViewerVideoFilmstripFirstPreview() = ViewerPreviewFrame(selected = 0, detailsOpen = false, filmstrip = true, firstIsVideo = true)

/** The strip's controls at 1.5x with an A-B loop on. */
@Preview
@Composable
fun ViewerVideoFilmstripLoopPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false, filmstrip = true, loop = true, speed = 1.5f)

/** The playing video chrome: the thumbnail strip and the save-frame camera are hidden. */
@Preview
@Composable
fun ViewerVideoPlayingBarPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false, playing = true)

/** The viewer while the activity is in picture-in-picture: bare video, no chrome. */
@Preview
@Composable
fun ViewerVideoInPipPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false, inPip = true)

/** The playback speed sheet open over the video viewer with 1.5x selected (the chip shows in the scrubber row). */
@Preview
@Composable
fun PlaybackSpeedSheetPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false) {
    com.librestatic.lightforge.feature.viewer.shared.PlaybackSpeedSheet(current = 1.5f, onSelect = {}, onDismiss = {}, onEnterPip = {})
}

/** The audio and subtitle sheet over a video with three audio tracks and three subtitle tracks; Spanish subtitles are on. */
@Preview
@Composable
fun TrackPickerSheetPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false, withTracks = true) {
    var tracks by remember {
        mutableStateOf(
            VideoTracks(
                audio = listOf(
                    TrackOption("a0", TrackKind.Audio, 0, 0, "en", null, channelCount = 6, selected = true),
                    TrackOption("a1", TrackKind.Audio, 1, 0, "es", null, channelCount = 2),
                    TrackOption("a2", TrackKind.Audio, 2, 0, "ja", "Commentary", channelCount = 2),
                ),
                text = listOf(
                    TrackOption("t0", TrackKind.Text, 3, 0, "en", null),
                    TrackOption("t1", TrackKind.Text, 4, 0, "es", null, selected = true),
                    TrackOption("t2", TrackKind.Text, 5, 0, null, null, forced = true),
                ),
            ),
        )
    }
    com.librestatic.lightforge.feature.viewer.shared.TrackPickerSheet(
        tracks = tracks,
        onSelectAudio = { picked -> tracks = tracks.copy(audio = tracks.audio.map { it.copy(selected = it.id == picked.id) }) },
        onSelectSubtitle = { picked -> tracks = tracks.copy(text = tracks.text.map { it.copy(selected = it.id == picked?.id) }) },
        onAddSubtitleFile = {},
        onDismiss = {},
    )
}

/** The player bar with the tracks button and an English subtitle line drawn on the picture. */
@Preview
@Composable
fun VideoSubtitlesPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false, withTracks = true)

/** The 2x badge of a fast-forward hold. */
@Preview
@Composable
fun ViewerFastForwardPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false) {
    FastHoldPill(FastHoldIndicator(forward = true, speed = 2f))
}

/** The -3x badge of a rewind hold after one live speed step. */
@Preview
@Composable
fun ViewerFastRewindPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false) {
    FastHoldPill(FastHoldIndicator(forward = false, speed = 3f))
}

/** Slow-motion shuttle dragged left of its anchor: the preview plays in reverse at -0.25x. */
@Preview
@Composable
fun ViewerSlowMotionShuttleReversePreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false) {
    val frame = remember { fakePhoto(320, 180, 12) }
    SlowMotionOverlay(
        state = HoldSlowMotionState.Playing(frame, 5_000, FrameInterpolationBackend.Vulkan, rate = -0.25f),
        saveProgress = null,
        onSave = {},
        onDismiss = {},
        onCancelSave = {},
    )
}

/** Three consecutive double-tap seeks to the right: the running total at the right edge. */
@Preview
@Composable
fun ViewerSeekAccumulationPreview() = ViewerPreviewFrame(selected = 12, detailsOpen = false) {
    SeekAccumulationIndicator(SeekAccumulation(direction = 1, totalSeconds = 30, lastTapMillis = 0L))
}

private data class PreviewMedia(
    val id: Long,
    override val kind: MediaKind,
) : ViewerMedia {
    override val viewerId: String get() = "preview:$id"
    override val mediaKey: MediaKey get() = MediaKey("external_primary", id)
    override val generationModified: Long get() = 1L
    override val timelineSortMillis: Long get() = 1_788_465_360_000 - id * 3_600_000
    override val width: Int get() = if (kind == MediaKind.Video) 1920 else 4032
    override val height: Int get() = if (kind == MediaKind.Video) 1080 else 3024
    override val durationMillis: Long get() = if (kind == MediaKind.Video) 13_400 else 0
    override val isFavorite: Boolean get() = id % 5 == 0L
    override val displayName: String get() = if (kind == MediaKind.Video) "VID_$id.mp4" else "PXL_$id.jpg"
}

private val previewItems: List<ViewerMedia> = (1L..80L).map { id ->
    PreviewMedia(id, if (id % 7 == 6L) MediaKind.Video else MediaKind.Image)
}

/** Stand-in pixels for media: a diagonal two-tone gradient, varied per item. */
internal fun fakePhoto(width: Int, height: Int, seed: Long): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val hue = (seed * 47 % 360).toFloat()
    val start = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
    val end = android.graphics.Color.HSVToColor(floatArrayOf((hue + 60f) % 360f, 0.7f, 0.35f))
    val paint = Paint().apply {
        shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), start, end, Shader.TileMode.CLAMP)
    }
    Canvas(bitmap).drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    return bitmap
}

/** Made-up frames, each with its own colour. */
private val PreviewFrameReader = FilmstripFrameReader { _, _, _, count, onFrame ->
    repeat(count) { onFrame(it, fakePhoto(320, 180, 20L + it)) }
    count
}

/** Paused at 4 s of a 13 s clip; play/pause only flips the reported state. */
@androidx.annotation.OptIn(UnstableApi::class)
private class PreviewVideoEngine(private val withTracks: Boolean = false) : VideoEngine {
    override var listener: VideoEngine.Listener? = null
    private var playing = false
    private var position = 4_000L
    private var audioIndex = 0
    private var textIndex: Int? = if (withTracks) 0 else null
    private val audioLanguages = listOf("en", "es", "ja")
    private val textLanguages = listOf("en", "es", "pt-BR")

    private fun publishTracks() {
        val audio = audioLanguages.mapIndexed { i, language ->
            TrackOption("a$i", TrackKind.Audio, i, 0, language, if (i == 2) "Commentary" else null, channelCount = if (i == 0) 6 else 2, selected = i == audioIndex)
        }
        val text = textLanguages.mapIndexed { i, language ->
            TrackOption("t$i", TrackKind.Text, 10 + i, 0, language, null, selected = i == textIndex)
        }
        listener?.onTracksChanged(VideoTracks(audio, text))
        val line = textIndex?.let { listOf("This is the subtitle line.", "Esta es la línea de subtítulos.", "Esta é a linha de legenda.")[it] }
        listener?.onCues(line?.let { listOf(androidx.media3.common.text.Cue.Builder().setText(it).build()) }.orEmpty())
    }
    override fun selectAudioTrack(option: TrackOption) { audioIndex = option.groupIndex; publishTracks() }
    override fun selectTextTrack(option: TrackOption?) { textIndex = option?.let { it.groupIndex - 10 }; publishTracks() }
    override fun setMedia(uri: Uri) = Unit
    override fun prepare() {
        listener?.onReady(13_400, false)
        listener?.onVideoAspectRatioChanged(16f / 9f)
        if (withTracks) publishTracks()
    }
    override fun play() { playing = true; listener?.onPlayingChanged(true, 13_400) }
    override fun pause() { playing = false; listener?.onPlayingChanged(false, 13_400) }
    override fun setScrubbingModeEnabled(enabled: Boolean) = Unit
    override fun seekTo(positionMillis: Long) { position = positionMillis }
    override fun stopAndClear() = Unit
    override fun release() = Unit
    override fun attachSurface(surfaceView: SurfaceView?) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun setRepeatEnabled(enabled: Boolean) = Unit
    override fun setVideoEffects(effects: List<Effect>) = Unit
    override fun currentPositionMillis(): Long = position
}

@Composable
internal fun ViewerPreviewFrame(
    selected: Int,
    detailsOpen: Boolean,
    motion: Boolean = false,
    trashed: Boolean = false,
    sharing: Boolean = false,
    inPip: Boolean = false,
    /** Shows a decoded photo instead of the thumbnail and feeds its QR codes to the chip row. */
    qr: QrPreviewScene? = null,
    withTracks: Boolean = false,
    /** Starts the fake video playing, so the chrome shows its playing layout. */
    playing: Boolean = false,
    /** A decoded photo to show instead of the generated one. */
    photoBitmap: Bitmap? = null,
    /** Moves through the video with the frame strip instead of the seek bar. */
    filmstrip: Boolean = false,
    loop: Boolean = false,
    speed: Float = 1f,
    firstIsVideo: Boolean = false,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) = LightforgeTheme {
    val items = remember { if (firstIsVideo) previewItems.drop(12) else previewItems }
    var current by remember { mutableStateOf(items[selected]) }
    var favorite by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(detailsOpen) }
    val adaptive = galleryAdaptiveLayoutInfo(LocalConfiguration.current.screenWidthDp.dp)
    val thumbnails = remember {
        ThumbnailLoader(
            source = { request, _ -> fakePhoto(request.widthPx, request.heightPx, request.mediaKey.mediaStoreId) },
            maxCacheBytes = 32L * 1024 * 1024,
            threadCount = 1,
        )
    }
    val video = remember(current.viewerId) {
        if (current.kind != MediaKind.Video) null
        else VideoViewerController(PreviewVideoEngine(withTracks)).also { it.select(Uri.parse("content://preview/${current.viewerId}")) }
    }
    DisposableEffect(video) { onDispose { video?.close() } }
    LaunchedEffect(video, playing) { if (playing) video?.play() }
    LaunchedEffect(video, loop) {
        if (!loop || video == null) return@LaunchedEffect
        video.seekTo(2_000); video.setLoopA(); video.seekTo(9_000); video.setLoopB(); video.seekTo(4_000)
    }
    val photo = remember(current.viewerId) {
        val bitmap = fakePhoto(1200, 900, current.mediaKey?.mediaStoreId ?: 0)
        if (photoBitmap != null) PhotoLoadState.Thumbnail(photoBitmap)
        else if (qr == null) PhotoLoadState.Thumbnail(bitmap)
        else PhotoLoadState.Ready(
            drawable = android.graphics.drawable.BitmapDrawable(null, qr.paint(bitmap)),
            isAnimated = false,
            supportsDeepZoom = false,
            deepZoomUnavailableReason = null,
        )
    }
    val detailsState = rememberViewerDetailsState()
    ViewerDetailsScaffold(
        open = showDetails,
        onOpen = { showDetails = true },
        onClose = { showDetails = false },
        sidePanel = adaptive.supportsTwoPane,
        state = detailsState,
        viewer = {
            Box(Modifier.fillMaxSize()) {
                androidx.compose.runtime.CompositionLocalProvider(LocalFilmstripFrameReader provides PreviewFrameReader) {
                ViewerContent(
                    videoScrubbingMode = if (filmstrip) VideoScrubbingMode.Filmstrip else VideoScrubbingMode.LegacySeekBar,
                    playbackSpeed = speed,
                    media = current,
                    mediaItems = items,
                    photoState = if (current.kind == MediaKind.Image) photo else null,
                    qrSource = qr?.source,
                    videoController = video,
                    thumbnailLoader = thumbnails,
                    isFavorite = favorite,
                    onBack = {},
                    onToggleFavorite = if (trashed) null else ({ favorite = !favorite }),
                    onShare = if (trashed) null else ({}),
                    onShareSanitized = if (trashed) null else ({}),
                    onDetails = { showDetails = true },
                    onEdit = if (trashed) null else ({}),
                    onMotionPhoto = if (motion) ({}) else null,
                    motionPhotoLabel = if (motion) "Motion" else null,
                    onRename = if (trashed) null else ({}),
                    onCopy = if (trashed) null else ({}),
                    onMove = if (trashed) null else ({}),
                    onOpenWith = if (trashed) null else ({}),
                    onSetAs = if (trashed) null else ({}),
                    onPrint = if (trashed) null else ({}),
                    onRepairDate = if (trashed) null else ({}),
                    onTrash = {},
                    trashActionLabel = if (trashed) "Restore" else null,
                    onDelete = if (trashed) ({}) else null,
                    deleteActionLabel = if (trashed) "Delete permanently" else null,
                    onSelectMedia = { current = it },
                    detailsState = detailsState,
                    onShowOnOuterDisplay = if (trashed) null else ({}),
                    onFaceToFace = if (trashed) null else ({}),
                    onSaveFrame = if (trashed) null else ({ _ -> }),
                    outerDisplayActive = sharing,
                    onStopOuterDisplay = if (sharing) ({}) else null,
                    isInPip = inPip,
                    onEnterPip = {},
                    modifier = Modifier.fillMaxSize(),
                )
                }
                overlay?.invoke(this)
            }
        },
        details = { padding ->
            val isVideo = current.kind == MediaKind.Video
            DetailsContent(
                cheap = if (isVideo) DetailsPreviewData.video else DetailsPreviewData.photo,
                exif = if (isVideo) null else DetailsPreviewData.withLocation,
                isExifLoading = false,
                onLoadExif = {},
                modifier = Modifier.fillMaxSize(),
                placeName = "Buenos Aires",
                showTitle = false,
                contentPadding = padding,
            )
        },
    )
}

/** A white photo with a dark stripe down the middle, so both sides of the bar's contrast show. */
private fun brightPhoto(width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
    val canvas = Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.WHITE)
    canvas.drawRect(width * 0.45f, 0f, width * 0.6f, height.toFloat(), Paint().apply { color = android.graphics.Color.rgb(90, 60, 30) })
}

/** The bar over a white photo that reaches the top of the window. */
@Preview
@Composable
fun ViewerBrightPhotoPreview() = ViewerPreviewFrame(selected = 13, detailsOpen = false, motion = true, photoBitmap = remember { brightPhoto(900, 2000) })

/** The bar over the black band above a white landscape photo. */
@Preview
@Composable
fun ViewerBrightLandscapePhotoPreview() = ViewerPreviewFrame(selected = 13, detailsOpen = false, photoBitmap = remember { brightPhoto(1600, 900) })

private enum class PreviewHinge { None, Vertical }

/** The real face-to-face viewer over fake media; a vertical hinge is a 13 dp gap at the window centre. */
@Composable
private fun FaceToFacePreviewFrame(selected: Int, hinge: PreviewHinge) = LightforgeTheme {
    val items = previewItems
    var current by remember { mutableStateOf(items[selected]) }
    val configuration = LocalConfiguration.current
    val fold = when (hinge) {
        PreviewHinge.None -> null
        PreviewHinge.Vertical -> {
            val center = configuration.screenWidthDp / 2f
            GalleryFoldInfo(
                orientation = GalleryFoldOrientation.Vertical,
                isSeparating = true,
                left = (center - 6.5f).dp,
                top = 0.dp,
                right = (center + 6.5f).dp,
                bottom = configuration.screenHeightDp.dp,
            )
        }
    }
    val thumbnails = remember {
        ThumbnailLoader(
            source = { request, _ -> fakePhoto(request.widthPx, request.heightPx, request.mediaKey.mediaStoreId) },
            maxCacheBytes = 32L * 1024 * 1024,
            threadCount = 1,
        )
    }
    val video = remember(current.viewerId) {
        if (current.kind != MediaKind.Video) null
        else VideoViewerController(PreviewVideoEngine()).also { it.select(Uri.parse("content://preview/${current.viewerId}")) }
    }
    DisposableEffect(video) { onDispose { video?.close() } }
    val photo = remember(current.viewerId) {
        PhotoLoadState.Thumbnail(fakePhoto(1200, 900, current.mediaKey?.mediaStoreId ?: 0))
    }
    FaceToFaceViewer(
        media = current,
        mediaItems = items,
        photoState = if (current.kind == MediaKind.Image) photo else null,
        videoController = video,
        thumbnailLoader = thumbnails,
        foldInfo = fold,
        onSelectMedia = { current = it },
        onExit = {},
        modifier = Modifier.fillMaxSize(),
    )
}
