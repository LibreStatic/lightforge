package com.librestatic.lightforge.feature.viewer.slideshow

import com.librestatic.lightforge.feature.viewer.ViewerColorModeEffect
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.preferences.SlideshowSettings
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.VideoViewerState
import com.librestatic.lightforge.feature.viewer.pip.LocalViewerPip
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlin.random.Random

/** In-memory playback position, without references to an activity, player or bitmap. */
class SlideshowProgress(internal val startId: String?) {
    internal val seed = Random.nextLong()
    internal var id = startId
    internal var paused = false
    internal var controlsVisible = false
}

/**
 * Runs a slideshow over [items] full screen: builds the plan from [settings], loads each photo with
 * [loadPhoto], plays videos through one [VideoViewerController], and reports the item on screen
 * when it ends through [onExit] (Back, the close button, or the last item without repeat).
 *
 * While it runs the screen stays on when [SlideshowSettings.keepScreenOn] is set, the system bars
 * are hidden, and picture-in-picture is held off so leaving the app never shrinks the slideshow.
 * [suspended] pauses it, for example while the options sheet is open. [onShown] reports the slide
 * on screen (and the video controller) for a mirror on another display; [alternateStage], when
 * given, replaces the plain stage, for example with the face-to-face view.
 */
@Composable
fun SlideshowHost(
    items: List<SlideshowItem>,
    progress: SlideshowProgress,
    settings: SlideshowSettings,
    startVideosMuted: Boolean,
    videoPlaybackSpeed: Float,
    loadPhoto: (Uri) -> Flow<PhotoLoadState>,
    onOptions: () -> Unit,
    onExit: (lastShownId: String?) -> Unit,
    modifier: Modifier = Modifier,
    suspended: Boolean = false,
    onShown: (SlideshowSlide?, VideoViewerController?) -> Unit = { _, _ -> },
    alternateStage: (@Composable (SlideshowSlide, VideoViewerController?, @Composable () -> Unit) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val byId = remember(items) { items.associateBy { it.id } }
    val plan = remember(items, settings.shuffle, settings.includeVideos, settings.repeat) {
        SlideshowPlan(
            source = items.map { SlideshowEntry(it.id, it.media.kind == MediaKind.Video) },
            shuffle = settings.shuffle,
            includeVideos = settings.includeVideos,
            repeat = settings.repeat,
            seed = progress.seed,
            startId = progress.startId,
            resumeId = progress.id,
        )
    }
    val controller = remember(plan) {
        SlideshowController(plan, scope, settings.intervalSeconds * 1_000L, initiallyPaused = progress.paused).apply {
            setControlsVisible(progress.controlsVisible)
            setSuspended(suspended)
        }
    }
    DisposableEffect(controller) { onDispose { controller.close() } }
    val state by controller.state.collectAsState()
    LaunchedEffect(settings.intervalSeconds, controller) {
        controller.setIntervalMillis(settings.intervalSeconds * 1_000L)
    }

    fun exit() = onExit(controller.lastShownId ?: progress.id)
    BackHandler { exit() }
    LaunchedEffect(plan) { if (plan.isEmpty) onExit(null) }
    LaunchedEffect(state.finished) { if (state.finished) exit() }

    val video = remember(plan.hasVideos) { if (plan.hasVideos) VideoViewerController(context) else null }
    DisposableEffect(video) { onDispose { video?.close() } }
    DisposableEffect(video, controller) {
        video?.onPlaybackEnded = controller::onVideoEnded
        onDispose { video?.onPlaybackEnded = null }
    }
    val videoState = video?.state?.collectAsState()?.value

    var slide by remember(plan) { mutableStateOf<SlideshowSlide?>(null) }
    LaunchedEffect(controller, state.generation) {
        val entry = controller.currentEntry ?: return@LaunchedEffect
        val item = byId[entry.id]
        if (item == null) {
            controller.onItemFailed()
            return@LaunchedEffect
        }
        val generation = controller.state.value.generation
        if (entry.isVideo && video != null) {
            video.setChosenSpeed(videoPlaybackSpeed)
            video.select(item.uri, autoplay = !controller.state.value.paused, startMuted = startVideosMuted)
            slide = SlideshowSlide(item, null, generation)
        } else {
            video?.pause()
            loadPhoto(item.uri).collect { loaded ->
                when (loaded) {
                    is PhotoLoadState.Ready -> {
                        progress.id = entry.id
                        slide = SlideshowSlide(item, loaded, generation)
                        controller.onItemReady()
                    }
                    is PhotoLoadState.Error -> controller.onItemFailed()
                    is PhotoLoadState.Thumbnail -> Unit
                }
            }
        }
    }
    // A video reports readiness (starting its path to the end) or failure through its own state.
    LaunchedEffect(controller, state.generation, videoState) {
        if (controller.currentEntry?.isVideo != true || state.generation != controller.state.value.generation ||
            videoState !== video?.state?.value
        ) return@LaunchedEffect
        when (videoState) {
            is VideoViewerState.Ready -> if (videoState.firstFrameRendered) {
                progress.id = controller.currentEntry?.id
                controller.onItemReady()
            }
            is VideoViewerState.Failure -> controller.onItemFailed()
            else -> Unit
        }
    }
    LaunchedEffect(state.paused, videoState is VideoViewerState.Ready, state.generation) {
        if (video == null || controller.currentEntry?.isVideo != true || videoState !is VideoViewerState.Ready) return@LaunchedEffect
        if (controller.state.value.finished || state.generation != controller.state.value.generation ||
            videoState.uri != byId[controller.currentEntry?.id]?.uri
        ) {
            return@LaunchedEffect
        }
        if (state.paused) video.pause() else video.play()
    }
    LaunchedEffect(suspended, controller) { controller.setSuspended(suspended) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller, video) {
        val lifecycle = lifecycleOwner.lifecycle
        controller.setBackgrounded(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    controller.setBackgrounded(true)
                    video?.onBackground()
                }
                Lifecycle.Event.ON_START -> controller.setBackgrounded(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(slide, video) { onShown(slide, video) }
    DisposableEffect(Unit) { onDispose { onShown(null, null) } }

    SlideshowWindowEffects(keepScreenOn = settings.keepScreenOn)
    // An HDR photo keeps the HDR window until it has faded out under an SDR one. A video and the alternate stage
    // cut, so nothing fades there.
    val currentHdr = slide?.photo?.hdr
    val fades = alternateStage == null && slide?.isVideo != true
    var fadingHdr by remember { mutableStateOf(currentHdr) }
    LaunchedEffect(slide?.generation, currentHdr, fades) {
        if (currentHdr == null && fades) delay(SLIDESHOW_FADE_MILLIS.toLong())
        fadingHdr = currentHdr
    }
    ViewerColorModeEffect(
        photoHdr = currentHdr ?: fadingHdr.takeIf { fades },
        hdrEnabled = settings.hdrPhotos,
        wideGamutFallback = false,
        overlay = true,
    )

    val animatorScale = remember { animatorDurationScale(context) }
    val transition = effectiveTransition(settings.transition, animatorScale)
    val shown = slide
    val togglePause = {
        controller.togglePause()
        progress.paused = controller.manuallyPaused
    }
    if (alternateStage != null && shown != null) {
        Box(modifier.fillMaxSize()) {
            alternateStage(shown, video) {
                SlideshowTransport(state.paused, null, togglePause, controller::previous, controller::next, onOptions = onOptions)
            }
        }
        return
    }
    SlideshowScreen(
        slide = shown,
        videoController = video,
        transition = transition,
        intervalMillis = settings.intervalSeconds * 1_000L,
        paused = state.paused,
        controlsVisible = state.controlsVisible,
        positionLabel = if (plan.size > 1) "${state.index + 1} / ${plan.size}" else null,
        onToggleControls = {
            controller.toggleControls()
            progress.controlsVisible = controller.state.value.controlsVisible
        },
        onTogglePause = togglePause,
        onPrevious = controller::previous,
        onNext = controller::next,
        onOptions = onOptions,
        onClose = ::exit,
        modifier = modifier,
    )
}

/** Screen on, system bars hidden and picture-in-picture held off for as long as it is composed. */
@Composable
private fun SlideshowWindowEffects(keepScreenOn: Boolean) {
    val view = LocalView.current
    val pip = LocalViewerPip.current
    val window = remember(view) { view.context.findActivity()?.window }
    DisposableEffect(pip) {
        val release = pip?.hold()
        onDispose { release?.invoke() }
    }
    DisposableEffect(window, keepScreenOn) {
        if (window != null && keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (window != null && keepScreenOn) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
    DisposableEffect(window, view) {
        if (window == null) return@DisposableEffect onDispose { }
        val controller = WindowCompat.getInsetsController(window, view)
        val previousBehavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.systemBarsBehavior = previousBehavior
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/** The system's animation speed; 0 means the user turned animations off. */
private fun animatorDurationScale(context: Context): Float = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
}.getOrDefault(1f)
