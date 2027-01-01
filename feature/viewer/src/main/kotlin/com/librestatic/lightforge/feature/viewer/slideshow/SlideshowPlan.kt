package com.librestatic.lightforge.feature.viewer.slideshow

import com.librestatic.lightforge.core.preferences.SlideshowTransition
import kotlin.random.Random

/** One item of a slideshow as the plan sees it; the screen maps [id] back to the media. */
data class SlideshowEntry(val id: String, val isVideo: Boolean)

/**
 * The order a slideshow plays in. Built once from the source items: videos are dropped when they
 * are not wanted, the order is shuffled (deterministically for a [seed]) when asked, and the
 * item the slideshow starts from comes first. Pure logic, so it is unit tested without Android.
 */
class SlideshowPlan(
    source: List<SlideshowEntry>,
    shuffle: Boolean,
    includeVideos: Boolean,
    val repeat: Boolean,
    seed: Long = 0L,
    startId: String? = null,
    resumeId: String? = null,
) {
    /** The entries in play order, without duplicates. */
    val entries: List<SlideshowEntry>
    val size: Int get() = entries.size
    val isEmpty: Boolean get() = entries.isEmpty()
    val hasVideos: Boolean get() = entries.any { it.isVideo }

    /** Index in [entries] to start from. */
    val startIndex: Int

    init {
        val unique = source.distinctBy { it.id }
        val wanted = if (includeVideos) unique else unique.filterNot { it.isVideo }
        val startInSource = (resumeId ?: startId)?.let { id -> unique.indexOfFirst { it.id == id } } ?: -1
        if (shuffle) {
            val shuffled = wanted.shuffled(Random(seed))
            val first = startId?.let { id -> shuffled.indexOfFirst { it.id == id } } ?: -1
            entries = if (first > 0) listOf(shuffled[first]) + shuffled.filterIndexed { i, _ -> i != first } else shuffled
            startIndex = entries.indexOfFirst { it.id == resumeId }.coerceAtLeast(0)
        } else {
            entries = wanted
            // A start item that was filtered out (a video) falls to the next one that stayed.
            startIndex = if (startInSource < 0) 0 else {
                val keptIds = wanted.mapTo(HashSet()) { it.id }
                val following = unique.drop(startInSource).firstOrNull { it.id in keptIds }
                    ?: unique.take(startInSource).lastOrNull { it.id in keptIds }
                wanted.indexOfFirst { it.id == following?.id }.coerceAtLeast(0)
            }
        }
    }

    /** The index after [index]; wraps when the slideshow repeats and is null at the end otherwise. */
    fun next(index: Int): Int? = when {
        isEmpty -> null
        index + 1 < size -> index + 1
        repeat -> 0
        else -> null
    }

    /** The index before [index]; wraps when the slideshow repeats and is null at the start otherwise. */
    fun previous(index: Int): Int? = when {
        isEmpty -> null
        index - 1 >= 0 -> index - 1
        repeat -> size - 1
        else -> null
    }

    fun idAt(index: Int): String? = entries.getOrNull(index)?.id
}

/** Ken Burns pans and zooms; it stays off when the user turned system animations off. */
fun kenBurnsEnabled(animatorDurationScale: Float): Boolean = animatorDurationScale > 0f

/** Which slide-to-slide effect actually runs. */
fun effectiveTransition(
    requested: SlideshowTransition,
    animatorDurationScale: Float,
): SlideshowTransition =
    if (requested == SlideshowTransition.KenBurns &&
        !kenBurnsEnabled(animatorDurationScale)
    ) SlideshowTransition.Fade else requested
