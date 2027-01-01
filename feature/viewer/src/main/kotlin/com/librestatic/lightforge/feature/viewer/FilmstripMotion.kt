package com.librestatic.lightforge.feature.viewer

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

/** How long the strip takes to open or close the frames, and to move to another item. */
internal const val FILMSTRIP_MOTION_MILLIS = 320

/** How many frames the strip shows for a video: about one every two seconds, within reason. */
internal fun filmstripFrameCount(durationMillis: Long): Int =
    (durationMillis.coerceAtLeast(0L) / 2_000L + 1L).coerceIn(3L, 40L).toInt()

/** Item sizes in pixels. */
internal data class FilmstripSizes(val thumbnailWidth: Float, val selectedWidth: Float, val frameWidth: Float)

/** Where one item of the strip is between a plain thumbnail, the selected one and its open frames. */
@Stable
internal class FilmstripItemMotion(selected: Boolean, open: Boolean, playhead: Float, frameCount: Int) {
    /** 0 is any thumbnail, 1 the selected one, which is a little larger. */
    var selected by mutableFloatStateOf(if (selected) 1f else 0f)

    /** 0 is the thumbnail, 1 the whole row of frames. */
    var open by mutableFloatStateOf(if (open) 1f else 0f)

    /** The played part of the video, 0 to 1. */
    var playhead by mutableFloatStateOf(playhead)
    var frameCount by mutableFloatStateOf(frameCount.toFloat())

    fun openWidth(sizes: FilmstripSizes): Float = sizes.frameWidth * frameCount

    fun closedWidth(sizes: FilmstripSizes): Float = lerp(sizes.thumbnailWidth, sizes.selectedWidth, selected)

    fun width(sizes: FilmstripSizes): Float = lerp(closedWidth(sizes), openWidth(sizes), open)

    /**
     * The point of the item that sits at the centre of the strip: the middle of a closed thumbnail,
     * the playhead of open frames.
     */
    fun anchor(sizes: FilmstripSizes): Float = lerp(closedWidth(sizes) / 2f, playhead * openWidth(sizes), open)

    /** The white line inside the item. Open, it is exactly the [anchor]; closed, it stays inside the thumbnail. */
    fun line(sizes: FilmstripSizes, inset: Float): Float {
        val closed = lerp(inset, closedWidth(sizes) - inset, playhead)
        return lerp(closed, playhead * openWidth(sizes), open)
    }
}

/**
 * Moves the strip. Item widths, the playhead and the scroll position always change in the same step,
 * so the open frames slide under a line that stays at the centre of the screen.
 */
@Stable
internal class FilmstripMotion(val listState: LazyListState, val sizes: FilmstripSizes) {
    private val items = mutableStateMapOf<String, FilmstripItemMotion>()
    var selectedId: String? = null
        private set
    private var selectedIndex = 0

    /** How far the selected item still is from the centre while a move is under way. */
    private var remainingError = 0f
    private var moving = false

    fun of(id: String): FilmstripItemMotion? = items[id]

    val selected: FilmstripItemMotion? get() = selectedId?.let(items::get)

    /** Puts the selection in place without moving; the first composition starts from here. */
    fun start(id: String, index: Int, open: Boolean, playhead: Float, frameCount: Int) {
        items[id] = FilmstripItemMotion(true, open, playhead, frameCount)
        selectedId = id
        selectedIndex = index
    }

    /** Keeps up with items added or removed before the selected one. */
    fun updateIndex(id: String, index: Int) {
        if (id == selectedId) selectedIndex = index
    }

    fun movePlayhead(value: Float) {
        val item = selected ?: return
        item.playhead = value.coerceIn(0f, 1f)
        if (item.open > 0f && !moving) center(item)
    }

    private fun center(item: FilmstripItemMotion) {
        listState.requestScrollToItem(selectedIndex, (item.anchor(sizes) - remainingError).roundToInt())
    }

    /** Selects [id] and opens or closes its frames, starting from wherever the strip is now. */
    suspend fun moveTo(id: String, index: Int, open: Boolean, playhead: () -> Float, frameCount: Int, reducedMotion: Boolean) {
        val target = items.getOrPut(id) { FilmstripItemMotion(false, false, playhead(), frameCount) }
        val layout = listState.layoutInfo
        val visible = layout.visibleItemsInfo.firstOrNull { it.key == id }
        // Offsets count from the end of the leading padding, which is the centre of the strip.
        val startError = visible?.let { it.offset + target.anchor(sizes) }
            ?: if (index >= selectedIndex) layout.viewportSize.width / 2f else -layout.viewportSize.width / 2f
        target.frameCount = frameCount.toFloat()
        selectedId = id
        selectedIndex = index
        val from = items.mapValues { (_, item) -> item.selected to item.open }
        val step = { progress: Float ->
            from.forEach { (key, start) ->
                val item = items.getValue(key)
                item.selected = lerp(start.first, if (key == id) 1f else 0f, progress)
                item.open = lerp(start.second, if (key == id && open) 1f else 0f, progress)
            }
            remainingError = startError * (1f - progress)
            center(target)
        }
        moving = true
        try {
            if (reducedMotion) {
                step(1f)
            } else {
                animate(0f, 1f, animationSpec = tween(FILMSTRIP_MOTION_MILLIS, easing = FastOutSlowInEasing)) { value, _ -> step(value) }
            }
        } finally {
            moving = false
            remainingError = 0f
        }
        items.keys.filter { it != id }.forEach(items::remove)
    }

    /**
     * Drags the open frames by [delta] pixels and returns how much of it fitted: nothing past the
     * start or the end of the video, so a fling stops there instead of reaching the next item.
     */
    fun drag(delta: Float): Float {
        val item = selected ?: return 0f
        val width = item.openWidth(sizes)
        val before = item.playhead
        movePlayhead(before - delta / width)
        return (before - item.playhead) * width
    }
}
