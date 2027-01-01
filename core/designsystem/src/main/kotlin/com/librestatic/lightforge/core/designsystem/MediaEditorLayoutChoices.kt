package com.librestatic.lightforge.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * What the person chose for the preview layout of the current media, read from a
 * [MediaEditorLayoutStore] and written back only when they choose something.
 */
@Stable
class MediaEditorLayoutChoices internal constructor(
    private val store: MediaEditorLayoutStore,
    private val bucket: String,
    private val mediaAspect: Float?,
) {
    private var chosenArrangement by mutableStateOf(store.arrangement(bucket))
    private var fillState by mutableStateOf(store.fill(bucket) ?: false)

    /** The arrangement last picked for this media shape, else the one that suits [mediaAspect]. */
    val arrangement: MediaEditorArrangement
        get() = chosenArrangement ?: preferredMediaEditorArrangement(mediaAspect)

    val fill: Boolean get() = fillState

    private val draggedFractions = mutableStateMapOf<MediaEditorArrangement, Float>()

    /** The preview's dragged share of the split in the current [arrangement], or null if never dragged. */
    val mediaFraction: Float?
        get() = arrangement.let { draggedFractions[it] ?: store.mediaFraction(bucket, it) }

    fun chooseArrangement(arrangement: MediaEditorArrangement) {
        chosenArrangement = arrangement
        store.saveArrangement(bucket, arrangement)
    }

    fun setFill(fill: Boolean) {
        fillState = fill
        store.saveFill(bucket, fill)
    }

    /** Remembers a dragged share; NaN forgets it, so the split is automatic again. */
    fun setMediaFraction(fraction: Float) {
        val current = arrangement
        if (fraction.isNaN()) draggedFractions.remove(current) else draggedFractions[current] = fraction
        store.saveMediaFraction(bucket, current, fraction)
    }
}

/**
 * Remembers [MediaEditorLayoutChoices] for the shape bucket of [mediaAspect] (see [mediaAspectBucket]):
 * fill and arrangement are keyed by store and bucket, the split fraction also by arrangement.
 */
@Composable
fun rememberMediaEditorLayoutChoices(store: MediaEditorLayoutStore, mediaAspect: Float?): MediaEditorLayoutChoices {
    val bucket = mediaAspectBucket(mediaAspect)
    return remember(store, bucket) { MediaEditorLayoutChoices(store, bucket, mediaAspect) }
}
