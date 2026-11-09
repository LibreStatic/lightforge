package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.designsystem.tagKey

/** What the batch "Tags and rating" sheet asks for: tags to add and remove, and a rating (null leaves it as is, 0 clears it). */
data class TagsRatingRequest(
    val addTags: List<String>,
    val removeTags: List<String>,
    val rating: Int?,
) {
    val isEmpty: Boolean get() = addTags.isEmpty() && removeTags.isEmpty() && rating == null
}

/**
 * Builds the request from what the sheet holds. Tags are trimmed and de-duplicated by their key; a tag that is both
 * added and removed is only added, so the result never depends on the order the two lists are applied in.
 */
fun buildTagsRatingRequest(add: List<String>, remove: Collection<String>, rating: Int?): TagsRatingRequest {
    val added = add.map(String::trim).filter { tagKey(it).isNotEmpty() }.distinctBy(::tagKey)
    val addedKeys = added.mapTo(HashSet(), ::tagKey)
    val removed = remove.map(String::trim).filter { tagKey(it).isNotEmpty() && tagKey(it) !in addedKeys }.distinctBy(::tagKey)
    return TagsRatingRequest(added, removed, rating?.coerceIn(0, 5))
}
