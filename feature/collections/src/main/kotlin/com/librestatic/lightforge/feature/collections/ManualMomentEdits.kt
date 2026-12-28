package com.librestatic.lightforge.feature.collections

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import com.librestatic.lightforge.core.model.MediaKey

/** What the person changed in a memory draft so far; null means still as it was opened. */
@Stable
class ManualMomentEdits(
    /** What a saved memory already had; empty for a new one. */
    private val initialTitle: String = "",
    internal val initialIncludeSpecial: Boolean? = null,
    internal val initialCover: String? = null,
) {
    internal var title by mutableStateOf(initialTitle)
    internal var includeSpecial by mutableStateOf<Boolean?>(null)

    /** Every photo left in the draft, in order, including the ones not listed at the moment. */
    internal var order by mutableStateOf<List<String>?>(null)

    /** The photo chosen for the cover, by the person or by leaving it there when reordering. */
    internal var cover by mutableStateOf<String?>(null)

    /** Whether the person is choosing the cover. Not saved: a restored app starts over. */
    internal var choosingCover by mutableStateOf(false)

    internal val untouched: Boolean get() = title == initialTitle && includeSpecial == null && order == null && cover == null

    /** Every photo of the draft now, given the [sources] it was opened with. */
    fun keys(sources: List<MediaKey>): List<MediaKey> {
        val current = order ?: return sources.distinct()
        return sources.filter { manualSourceId(it) in current }
    }

    /**
     * Adds [added] after the photos that were already there. [special] says that one of them is a
     * screenshot or a document: picking it by hand is asking for it to be included.
     */
    fun append(sources: List<MediaKey>, added: List<MediaKey>, special: Boolean) {
        order = ((order ?: sources.map(::manualSourceId)) + added.map(::manualSourceId)).distinct()
        if (special) includeSpecial = true
    }
}

/**
 * The draft of a memory made from photos picked one by one. As with photos added later, picking a
 * screenshot or a document ([special]) is asking for it: it must not disappear from the review.
 */
fun handPickedMemoryEdits(special: Boolean) = ManualMomentEdits().apply { if (special) includeSpecial = true }

/**
 * Saves the draft with the screen for when the whole app is restored. [live] wins if it already has
 * changes: the caller kept it, so the saved copy can only be older. Only bounded primitive
 * identities are saved, never media objects or bitmaps.
 */
internal fun manualMomentEditsSaver(live: ManualMomentEdits): Saver<ManualMomentEdits, ArrayList<Any?>> = Saver(
    save = { arrayListOf(it.title, it.includeSpecial, it.order?.let(::ArrayList), it.cover) },
    restore = { saved ->
        if (live.untouched) {
            live.title = saved[0] as String
            live.includeSpecial = saved[1] as Boolean?
            live.order = (saved[2] as List<*>?)?.map { it as String }
            live.cover = saved.getOrNull(3) as String?
        }
        live
    },
)
