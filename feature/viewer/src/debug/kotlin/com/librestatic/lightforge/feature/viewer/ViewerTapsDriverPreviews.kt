package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.preferences.GestureSettings
import com.librestatic.lightforge.core.preferences.VideoScrubbingMode
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader

/** What the taps of [ViewerTapsPreview] did, for the tests that count them. */
class ViewerTapsLog {
    var shown = 0
    var videoPosition = 0L
}

/** The real viewer over photos (P) and videos (V) in the order of [kinds], to try taps on. Each video has its own player at 30 s of 60. */
@Composable
fun ViewerTapsPreview(
    kinds: String = "PVVPPPP",
    log: ViewerTapsLog = remember { ViewerTapsLog() },
    settings: GestureSettings = GestureSettings(),
    filmstrip: Boolean = true,
    speed: Float = 1f,
    /** A video of a server that is loading and stays so, over a white picture. */
    serverStuck: Boolean = false,
) = LightforgeTheme {
    val items = remember(kinds) {
        kinds.mapIndexed { index, kind ->
            val video = kind == 'V'
            TimelineMedia(
                key = MediaKey("external_primary", index + 1L),
                kind = if (video) MediaKind.Video else MediaKind.Image,
                generationModified = 1,
                timelineSortMillis = index + 1L,
                width = if (video) 1_920 else 1_200,
                height = if (video) 1_080 else 1_600,
                durationMillis = if (video) 60_000 else 0,
            )
        }
    }
    var shown by remember { mutableIntStateOf(0) }
    val current = items[shown]
    val thumbnails = remember {
        ThumbnailLoader(
            source = { request, _ ->
                Bitmap.createBitmap(request.widthPx, request.heightPx, Bitmap.Config.ARGB_8888)
                    .also { if (serverStuck) it.eraseColor(android.graphics.Color.WHITE) }
            },
            maxCacheBytes = 2L * 1_024 * 1_024,
            threadCount = 1,
        )
    }
    val video = remember(shown) {
        if (current.kind != MediaKind.Video) null
        else {
            val engine = TapsVideoEngine(log)
            VideoViewerController(engine).also {
                it.isServerVideo = { serverStuck }
                it.select(Uri.parse("content://preview/$shown"))
                if (serverStuck) {
                    engine.listener?.onWaitingChanged(true)
                    engine.listener?.onBufferingChanged(true)
                }
            }
        }
    }
    DisposableEffect(video) { onDispose { video?.close() } }
    val photo = remember {
        PhotoLoadState.Ready(
            drawable = BitmapDrawable(null, Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)),
            isAnimated = false,
            supportsDeepZoom = false,
            deepZoomUnavailableReason = null,
        )
    }
    ViewerContent(
        media = current,
        mediaItems = items,
        photoState = photo.takeIf { video == null },
        videoController = video,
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
        onSelectMedia = { selected ->
            shown = items.indexOfFirst { it.viewerId == selected.viewerId }
            log.shown = shown
        },
        onSaveFrame = {},
        gestureSettings = settings,
        playbackSpeed = speed,
        videoScrubbingMode = if (filmstrip) VideoScrubbingMode.Filmstrip else VideoScrubbingMode.LegacySeekBar,
    )
}

/** A video of a server that has been loading for a while; the text shows after 15 s. */
@Composable
fun ViewerServerWaitingPreview() = ViewerTapsPreview(kinds = "V", serverStuck = true)

@OptIn(UnstableApi::class)
private class TapsVideoEngine(private val log: ViewerTapsLog) : VideoEngine {
    override var listener: VideoEngine.Listener? = null

    init { log.videoPosition = 30_000L }

    override fun setMedia(uri: Uri) = Unit
    override fun prepare() {
        listener?.onReady(60_000, false)
        listener?.onVideoAspectRatioChanged(16f / 9f)
    }
    override fun play() { listener?.onPlayingChanged(true, 60_000) }
    override fun pause() { listener?.onPlayingChanged(false, 60_000) }
    override fun setScrubbingModeEnabled(enabled: Boolean) = Unit
    override fun seekTo(positionMillis: Long) { log.videoPosition = positionMillis }
    override fun stopAndClear() = Unit
    override fun release() = Unit
    override fun attachSurface(surfaceView: SurfaceView?) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun setRepeatEnabled(enabled: Boolean) = Unit
    override fun setVideoEffects(effects: List<Effect>) = Unit
    override fun currentPositionMillis(): Long = log.videoPosition
}
