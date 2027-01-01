package com.librestatic.lightforge.feature.viewer.slideshow

import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.view.SurfaceView
import android.widget.ImageView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.preferences.SlideshowTransition
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import com.librestatic.lightforge.feature.viewer.R
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.VideoViewerState

/** A media item and where to read it from. */
data class SlideshowItem(val media: ViewerMedia, val uri: Uri) {
    val id: String get() = media.viewerId
}

/**
 * What the stage shows: a photo already decoded, or a video whose frames come from the host's
 * controller. [generation] changes on every item change so the same item twice still transitions.
 */
data class SlideshowSlide(
    val item: SlideshowItem,
    val photo: PhotoLoadState.Ready?,
    val generation: Int,
) {
    val isVideo: Boolean get() = photo == null
}

const val SLIDESHOW_SCREEN_TEST_TAG = "slideshow-screen"
const val SLIDESHOW_CLOSE_TEST_TAG = "slideshow-close"
const val SLIDESHOW_OPTIONS_TEST_TAG = "slideshow-options"
const val SLIDESHOW_PLAY_PAUSE_TEST_TAG = "slideshow-play-pause"
const val SLIDESHOW_PREVIOUS_TEST_TAG = "slideshow-previous"
const val SLIDESHOW_NEXT_TEST_TAG = "slideshow-next"

internal const val SLIDESHOW_FADE_MILLIS = 700
private const val KEN_BURNS_ZOOM = 0.12f
private const val KEN_BURNS_PAN = 0.03f

/**
 * Black full-screen stage for [slide]. A tap toggles the minimal controls (close, options, previous,
 * pause or play, next); the host owns the timer and calls the callbacks.
 *
 * [transition] is already the effective one (see [effectiveTransition]); Ken Burns zooms and pans
 * slowly over [intervalMillis] and does not run while [paused].
 */
@Composable
fun SlideshowScreen(
    slide: SlideshowSlide?,
    videoController: VideoViewerController?,
    transition: SlideshowTransition,
    intervalMillis: Long,
    paused: Boolean,
    controlsVisible: Boolean,
    positionLabel: String?,
    onToggleControls: () -> Unit,
    onTogglePause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOptions: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.slideshow_description)
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag(SLIDESHOW_SCREEN_TEST_TAG)
            .semantics { contentDescription = description }
            .pointerInput(onToggleControls) { detectTapGestures(onTap = { onToggleControls() }) },
    ) {
        // A single surface owns the player across consecutive videos. Only photos crossfade.
        if (slide?.isVideo == true) {
            if (videoController != null) SlideshowVideo(videoController)
        } else {
            Crossfade(
                targetState = slide,
                animationSpec = tween(SLIDESHOW_FADE_MILLIS),
                modifier = Modifier.fillMaxSize(),
                label = "slideshowSlide",
            ) { shown ->
                if (shown != null) SlideStage(shown, transition, intervalMillis, paused)
            }
        }
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(CONTROLS_FADE_MILLIS)),
            exit = fadeOut(tween(CONTROLS_FADE_MILLIS)),
            modifier = Modifier.fillMaxSize(),
        ) {
            SlideshowControls(
                paused = paused,
                positionLabel = positionLabel,
                onTogglePause = onTogglePause,
                onPrevious = onPrevious,
                onNext = onNext,
                onOptions = onOptions,
                onClose = onClose,
            )
        }
    }
}

private const val CONTROLS_FADE_MILLIS = 180

@Composable
private fun SlideStage(
    slide: SlideshowSlide,
    transition: SlideshowTransition,
    intervalMillis: Long,
    paused: Boolean,
) {
    val photo = slide.photo ?: return
    val drawable = photo.drawable
    DisposableEffect(drawable) {
        (drawable as? AnimatedImageDrawable)?.start()
        onDispose { (drawable as? AnimatedImageDrawable)?.stop() }
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val progress = remember(slide.generation, transition) { Animatable(0f) }
    val kenBurns = transition == SlideshowTransition.KenBurns
    LaunchedEffect(slide.generation, transition, paused, intervalMillis) {
        if (!kenBurns || paused) return@LaunchedEffect
        val total = intervalMillis + SLIDESHOW_FADE_MILLIS
        val remaining = ((1f - progress.value) * total).toInt().coerceAtLeast(1)
        progress.animateTo(1f, tween(remaining, easing = LinearEasing))
    }
    // Alternate the pan direction so consecutive photos do not drift the same way.
    val direction = if (slide.generation % 2 == 0) 1f else -1f
    AndroidView(
        factory = { context -> ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
        update = { it.setImageDrawable(drawable) },
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .graphicsLayer {
                if (kenBurns) {
                    val scale = 1f + KEN_BURNS_ZOOM * progress.value
                    scaleX = scale
                    scaleY = scale
                    translationX = direction * size.width * KEN_BURNS_PAN * progress.value
                    translationY = -direction * size.height * KEN_BURNS_PAN * progress.value
                }
            },
    )
}

@Composable
private fun SlideshowVideo(controller: VideoViewerController) {
    val state by controller.state.collectAsState()
    val aspectRatio = (state as? VideoViewerState.Ready)?.aspectRatio
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        key(controller) {
            AndroidView(
                factory = { context -> SurfaceView(context).also(controller::attachSurface) },
                modifier = aspectRatio?.let { Modifier.aspectRatio(it) } ?: Modifier.fillMaxSize(),
            )
        }
    }
    DisposableEffect(controller) { onDispose { controller.attachSurface(null) } }
}

@Composable
private fun SlideshowControls(
    paused: Boolean,
    positionLabel: String?,
    onTogglePause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOptions: () -> Unit,
    onClose: () -> Unit,
) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(
            Modifier.align(Alignment.TopStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = onClose, modifier = Modifier.testTag(SLIDESHOW_CLOSE_TEST_TAG)) {
                Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.slideshow_close))
            }
        }
        FilledTonalIconButton(
            onClick = onOptions,
            modifier = Modifier.align(Alignment.TopEnd).testTag(SLIDESHOW_OPTIONS_TEST_TAG),
        ) {
            Icon(GalleryIcons.Tune, contentDescription = stringResource(R.string.slideshow_options))
        }
        SlideshowTransport(
            paused, positionLabel, onTogglePause, onPrevious, onNext,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
internal fun SlideshowTransport(
    paused: Boolean,
    positionLabel: String?,
    onTogglePause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onOptions: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onPrevious,
                modifier = Modifier.testTag(SLIDESHOW_PREVIOUS_TEST_TAG),
            ) {
                Icon(GalleryIcons.FastRewind, contentDescription = stringResource(R.string.slideshow_previous))
            }
            IconButton(
                onClick = onTogglePause,
                modifier = Modifier.testTag(SLIDESHOW_PLAY_PAUSE_TEST_TAG),
            ) {
                Icon(
                    if (paused) GalleryIcons.Play else GalleryIcons.Pause,
                    contentDescription = stringResource(if (paused) R.string.slideshow_play else R.string.slideshow_pause),
                )
            }
            IconButton(
                onClick = onNext,
                modifier = Modifier.testTag(SLIDESHOW_NEXT_TEST_TAG),
            ) {
                Icon(GalleryIcons.FastForward, contentDescription = stringResource(R.string.slideshow_next))
            }
            if (onOptions != null) {
                IconButton(onClick = onOptions, modifier = Modifier.testTag(SLIDESHOW_OPTIONS_TEST_TAG)) {
                    Icon(GalleryIcons.Tune, contentDescription = stringResource(R.string.slideshow_options))
                }
            }
            if (positionLabel != null) {
                Text(
                    positionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
}
