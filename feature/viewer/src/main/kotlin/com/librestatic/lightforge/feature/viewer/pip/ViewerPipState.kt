package com.librestatic.lightforge.feature.viewer.pip

import androidx.compose.runtime.staticCompositionLocalOf
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.VideoViewerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.min

/** Actions offered on the picture-in-picture window. */
enum class PipCommand(val seekDeltaMillis: Long) {
    Rewind10(-PIP_SEEK_MILLIS),
    TogglePlay(0L),
    Forward10(PIP_SEEK_MILLIS),
}

/** Which glyph an action uses; the host maps it to a drawable. */
enum class PipActionIcon { Replay10, Play, Pause, Forward10 }

data class PipAction(val command: PipCommand, val icon: PipActionIcon)

/** Window-space rectangle in pixels, kept free of Android types so the rules stay unit-testable. */
data class PipRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

/** What the activity needs to describe the viewer's video to the system. */
data class PipSpec(
    /** Width over height of the video, already inside the range Android accepts. */
    val aspectRatio: Float,
    /** Where the video sits in the window, for the enter animation; null when not measured yet. */
    val sourceRect: PipRect?,
    val isPlaying: Boolean,
    val canEnter: Boolean,
)

const val PIP_SEEK_MILLIS = 10_000L
const val PIP_MIN_ASPECT_RATIO = 1f / 2.39f
const val PIP_MAX_ASPECT_RATIO = 2.39f
const val PIP_DEFAULT_ASPECT_RATIO = 16f / 9f

/** Android rejects ratios outside 1:2.39..2.39:1; an unknown or invalid ratio falls back to 16:9. */
fun clampPipAspectRatio(ratio: Float?): Float {
    if (ratio == null || ratio.isNaN() || ratio.isInfinite() || ratio <= 0f) return PIP_DEFAULT_ASPECT_RATIO
    return ratio.coerceIn(PIP_MIN_ASPECT_RATIO, PIP_MAX_ASPECT_RATIO)
}

/** Three actions, rewind, play or pause by state, forward. */
fun pipActions(isPlaying: Boolean): List<PipAction> = listOf(
    PipAction(PipCommand.Rewind10, PipActionIcon.Replay10),
    PipAction(PipCommand.TogglePlay, if (isPlaying) PipActionIcon.Pause else PipActionIcon.Play),
    PipAction(PipCommand.Forward10, PipActionIcon.Forward10),
)

/** Picture-in-picture is only offered for a ready video that is not mirrored on another display. */
fun canEnterPip(isVideo: Boolean, hasReadyVideo: Boolean, outerDisplayActive: Boolean): Boolean =
    isVideo && hasReadyVideo && !outerDisplayActive

/** The system may enter picture-in-picture by itself only while a video is actually playing. */
fun shouldAutoEnterPip(spec: PipSpec?, settingEnabled: Boolean): Boolean =
    settingEnabled && spec != null && spec.canEnter && spec.isPlaying

/** The part of [container] a video of [aspectRatio] covers when fitted and centred. */
fun fitVideoRect(container: PipRect, aspectRatio: Float): PipRect {
    if (container.isEmpty || aspectRatio.isNaN() || aspectRatio <= 0f) return container
    val containerRatio = container.width.toFloat() / container.height
    val width: Int
    val height: Int
    if (aspectRatio >= containerRatio) {
        width = container.width
        height = max(1, (container.width / aspectRatio).toInt())
    } else {
        height = container.height
        width = max(1, (container.height * aspectRatio).toInt())
    }
    val left = container.left + (container.width - width) / 2
    val top = container.top + (container.height - height) / 2
    return PipRect(left, top, left + min(width, container.width), top + min(height, container.height))
}

/**
 * Bridge between the viewer (which knows the playing video) and the activity (which owns the
 * picture-in-picture window). The viewer registers its controller and publishes a [PipSpec];
 * the activity collects [spec], pushes it to the system and reports [isInPip] back.
 */
class ViewerPipController {
    private val mutableSpec = MutableStateFlow<PipSpec?>(null)
    private val mutableIsInPip = MutableStateFlow(false)
    private var video: VideoViewerController? = null
    private var holds = 0

    /** Null whenever no video can enter picture-in-picture, so the system never auto-enters. */
    val spec: StateFlow<PipSpec?> = mutableSpec
    val isInPip: StateFlow<Boolean> = mutableIsInPip

    /** Set by the activity; asks the system to enter picture-in-picture now. */
    var enterRequest: (() -> Unit)? = null

    fun setInPip(inPip: Boolean) {
        mutableIsInPip.value = inPip
    }

    fun register(controller: VideoViewerController) {
        video = controller
    }

    fun update(spec: PipSpec) {
        if (holds > 0) return
        mutableSpec.value = spec
    }

    /**
     * Keeps picture-in-picture off while a full-screen surface such as the slideshow covers the
     * viewer: the published spec is cleared and later updates are ignored until the returned
     * release function runs (once; further calls do nothing).
     */
    fun hold(): () -> Unit {
        holds++
        mutableSpec.value = null
        var released = false
        return {
            if (!released) {
                released = true
                holds--
            }
        }
    }

    /** Drops the registration only if [controller] still owns it, so a newer viewer page is kept. */
    fun unregister(controller: VideoViewerController) {
        if (video !== controller) return
        video = null
        mutableSpec.value = null
    }

    fun requestEnter() {
        if (mutableSpec.value?.canEnter == true) enterRequest?.invoke()
    }

    fun execute(command: PipCommand) {
        val controller = video ?: return
        when (command) {
            PipCommand.TogglePlay -> {
                val playing = (controller.state.value as? VideoViewerState.Ready)?.isPlaying == true
                if (playing) controller.pause() else controller.play()
            }
            else -> controller.seekBy(command.seekDeltaMillis)
        }
    }
}

/** Provided by the activity; null in previews, tests and on screens that never offer picture-in-picture. */
val LocalViewerPip = staticCompositionLocalOf<ViewerPipController?> { null }
