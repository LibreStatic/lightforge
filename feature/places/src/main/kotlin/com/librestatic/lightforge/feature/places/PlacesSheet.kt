package com.librestatic.lightforge.feature.places

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

/** Where the photo list over the map comes to rest: only its title, half the screen, or all of it. */
internal enum class PlacesSheetStop { Peek, Half, Full }

/** Speed, in px/s, from which a flick goes to the next stop whatever the distance. */
private const val FlickSpeed = 900f

/** The stop a panel [height] tall goes to when it is let go at [velocity] (px/s, up is positive). [heights] go up. */
internal fun settleStop(height: Float, velocity: Float, heights: List<Float>): PlacesSheetStop {
    val index = when {
        velocity > FlickSpeed -> heights.indexOfFirst { it > height + 1f }.takeIf { it >= 0 } ?: heights.lastIndex
        velocity < -FlickSpeed -> heights.indexOfLast { it < height - 1f }.coerceAtLeast(0)
        else -> heights.indices.minBy { abs(heights[it] - height) }
    }
    return PlacesSheetStop.entries[index]
}

/** The height of the photo list over the map, in px, and the stop it rests at or is going to. */
@Stable
internal class PlacesSheetState(initial: PlacesSheetStop) {
    var stop by mutableStateOf(initial)
        private set
    var height by mutableFloatStateOf(0f)
        private set
    private var heights by mutableStateOf(listOf(0f, 0f, 0f))
    private val mutex = MutatorMutex()

    fun heightOf(stop: PlacesSheetStop) = heights[stop.ordinal]

    /** How much of the map is under the list when it is at [height]; over half the screen the map stays as it was. */
    fun covering(height: Float = this.height) = minOf(height, heightOf(PlacesSheetStop.Half))

    /**
     * How far up the map goes when the list is at [height]: half of what the list hides, so that the middle of the
     * part left free always shows the same place.
     */
    fun mapShift(height: Float = this.height) =
        ((covering(height) - heightOf(PlacesSheetStop.Peek)) / 2).coerceAtLeast(0f)

    /** Takes the sizes of the screen; the list keeps its stop and jumps to the height it has now. */
    fun measure(peek: Float, half: Float, full: Float) {
        val measured = listOf(peek, maxOf(peek, half), maxOf(peek, half, full))
        if (measured == heights) return
        heights = measured
        height = heightOf(stop)
    }

    /** Follows the finger. Returns how much of [delta] (up is positive) it took. */
    fun drag(delta: Float): Float {
        val before = height
        height = (height + delta).coerceIn(heights.first(), heights.last())
        return height - before
    }

    suspend fun settle(velocity: Float) = moveTo(settleStop(height, velocity, heights), velocity)

    suspend fun moveTo(target: PlacesSheetStop, velocity: Float = 0f) {
        stop = target
        mutex.mutate(MutatePriority.Default) {
            animate(height, heightOf(target), velocity, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1f)) { value, _ ->
                height = value.coerceIn(heights.first(), heights.last())
            }
        }
    }

    /** Dragging the photos down past the first one lowers the list; scrolling them never raises it. */
    val nestedScroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // Going back up after lowering it a little, before the photos scroll again.
            val room = heightOf(stop) - height
            if (source != NestedScrollSource.UserInput || available.y >= 0f || room <= 0f) return Offset.Zero
            return Offset(0f, -drag(minOf(room, -available.y)))
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            return Offset(0f, -drag(-available.y))
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (abs(height - heightOf(stop)) < 1f) return Velocity.Zero
            settle(-available.y)
            return available
        }
    }

    companion object {
        val Saver = Saver<PlacesSheetState, String>({ it.stop.name }, { PlacesSheetState(PlacesSheetStop.valueOf(it)) })
    }
}
