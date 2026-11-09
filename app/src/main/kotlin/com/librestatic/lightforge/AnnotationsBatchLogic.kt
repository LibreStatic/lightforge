package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.normalizeMediaTag
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.photos.TagsRatingRequest

/** The tags (display form) and star rating (0 = none) one item has. */
internal data class ItemAnnotationState(val tags: List<String>, val rating: Int)

/**
 * How to put the items of [keys] back after a batch: remove the tags the batch added, add the ones it removed (in
 * their old display form) and, when the batch changed the rating, restore [previousRating].
 */
internal data class AnnotationUndoStep(
    val keys: List<MediaKey>,
    val addedTags: List<String>,
    val removedTags: List<String>,
    val previousRating: Int?,
)

internal data class AnnotationPlan(val steps: List<AnnotationUndoStep>) {
    /** Items the batch actually changed; the rest already looked the way the request wanted. */
    val changedItems: Int get() = steps.sumOf { it.keys.size }
}

/**
 * Compares [request] with what each item of [before] has and returns the undo steps of the items that change, with items
 * that need the same inverse grouped so undo issues a few statements instead of one per item. A key missing from
 * [before] counts as having no tags and no rating.
 */
internal fun planAnnotationBatch(
    request: TagsRatingRequest,
    keys: Collection<MediaKey>,
    before: Map<MediaKey, ItemAnnotationState>,
): AnnotationPlan {
    val addByKey = request.addTags.associateBy(::normalizeMediaTag)
    val removeKeys = request.removeTags.map(::normalizeMediaTag).filter(String::isNotEmpty).toSet() - addByKey.keys
    val groups = LinkedHashMap<Triple<List<String>, List<String>, Int?>, MutableList<MediaKey>>()
    for (key in keys.distinct()) {
        val state = before[key] ?: ItemAnnotationState(emptyList(), 0)
        val had = state.tags.associateBy(::normalizeMediaTag)
        val added = addByKey.filterKeys { it !in had }.values.sorted()
        val removed = had.filterKeys { it in removeKeys }.values.sorted()
        val previousRating = request.rating?.takeIf { it != state.rating }?.let { state.rating }
        if (added.isEmpty() && removed.isEmpty() && previousRating == null) continue
        groups.getOrPut(Triple(added, removed, previousRating)) { ArrayList() }.add(key)
    }
    return AnnotationPlan(groups.map { (shape, group) -> AnnotationUndoStep(group, shape.first, shape.second, shape.third) })
}

/** The distinct tags on [states], one per key (the first display form wins), in alphabetical order. */
internal fun unionOfTags(states: Collection<ItemAnnotationState>): List<String> =
    states.flatMap { it.tags }.distinctBy(::normalizeMediaTag).sortedBy(::normalizeMediaTag)
