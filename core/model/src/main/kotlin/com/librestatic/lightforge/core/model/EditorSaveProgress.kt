package com.librestatic.lightforge.core.model

/** What a "Save copy" is doing right now, in the order it happens. */
enum class EditorSaveStage { Preparing, Saving, AddingToLibrary }

/**
 * How far a save has got. [fraction] is non-null only when it is exact (0..1); a stage whose length is not known
 * reports null and the screen shows an indeterminate indicator instead of guessing.
 */
data class EditorSaveProgress(val stage: EditorSaveStage, val fraction: Float? = null) {
    init { require(fraction == null || fraction in 0f..1f) }

    /** Whole percent for display, or null while the fraction is unknown. */
    val percent: Int? get() = fraction?.let { (it * 100f).toInt().coerceIn(0, 100) }
}

/** Exact fraction of [done] out of [total], or null when [total] is unknown. */
fun exactSaveFraction(done: Long, total: Long): Float? =
    if (total <= 0L) null else (done.coerceIn(0L, total).toDouble() / total.toDouble()).toFloat()

/**
 * Lets a progress report through only when the whole percentage changed (or the stage changed or the value became
 * unknown), so a long copy does not recompose the screen thousands of times.
 */
class SaveProgressThrottle {
    private var last: EditorSaveProgress? = null

    /** True when [next] should be shown; remembers it when so. */
    fun accept(next: EditorSaveProgress): Boolean {
        val previous = last
        val show = previous == null || previous.stage != next.stage || previous.percent != next.percent
        if (show) last = next
        return show
    }
}

/**
 * A background save that has a placeholder tile: [id] is unique per save, [sourceKey] the photo it was edited from.
 * [completedKey] is the finished copy once it exists; the placeholder steps aside as soon as that row is in the grid.
 */
data class PendingSaveSlot(
    val id: Long,
    val sourceKey: MediaKey,
    val completedKey: MediaKey? = null,
    /**
     * Set when the finished file carries no capture date, so the library first lists it on the day it was made and
     * then moves it next to its source: the place it ends up at. Until it is there the placeholder stays.
     */
    val completedSortMillis: Long? = null,
) {
    /** True while [media] is the finished copy, listed on a day it is about to leave. */
    internal fun isOnTheWay(media: TimelineMedia): Boolean =
        completedKey == media.key && completedSortMillis != null && completedSortMillis != media.timelineSortMillis
}

/**
 * The placeholder shown for [slot], placed with [source]'s date so it sorts next to it. Its key sits at the very top of
 * the id range, where MediaStore never goes.
 */
fun pendingSaveMedia(slot: PendingSaveSlot, source: TimelineMedia): TimelineMedia = source.copy(
    key = MediaKey(slot.sourceKey.volumeName, Long.MAX_VALUE - slot.id),
    isFavorite = false,
    isTrashed = false,
    isHiddenOverlay = false,
    stack = null,
    detailsPending = false,
    pendingSaveId = slot.id,
)

/**
 * Entries to show in place of [entry]: itself, preceded by the placeholder of every pending save made from it (the copy
 * keeps the source's capture date and is newer, so it will land right before it). Saves whose source is not loaded
 * (filtered out, inside a collapsed stack, not paged in yet) get no tile; the copy still appears when it is done.
 *
 * Call it for each entry in order with one [seen] set per pass: when a save's finished copy shows up in the data, its
 * placeholder is left out from then on (the real tile takes its place in the same pass, with no gap or duplicate) and
 * [onRealRowSeen] tells the caller the placeholder can be forgotten. A copy that is not in its final place yet
 * ([PendingSaveSlot.completedSortMillis]) is left out, so it is never seen on another day first.
 */
fun withPendingSaveTiles(
    entry: TimelineEntry,
    pending: List<PendingSaveSlot>,
    seen: MutableSet<MediaKey> = HashSet(),
    onRealRowSeen: (PendingSaveSlot) -> Unit = {},
): List<TimelineEntry> {
    if (pending.isEmpty() || entry !is TimelineEntry.Media) return listOf(entry)
    val source = entry.value
    if (source.pendingSaveId != null) return listOf(entry)
    if (pending.any { it.isOnTheWay(source) }) return emptyList()
    pending.forEach { slot ->
        if (slot.completedKey == source.key && seen.add(source.key)) onRealRowSeen(slot)
    }
    if (source.stack != null || source.isHiddenOverlay) return listOf(entry)
    val mine = pending.filter { it.sourceKey == source.key && (it.completedKey == null || it.completedKey !in seen) }
    if (mine.isEmpty()) return listOf(entry)
    return mine.sortedByDescending { it.id }.map { TimelineEntry.Media(pendingSaveMedia(it, source)) } + entry
}
