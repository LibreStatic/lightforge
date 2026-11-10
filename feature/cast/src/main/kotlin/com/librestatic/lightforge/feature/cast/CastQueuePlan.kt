package com.librestatic.lightforge.feature.cast

/** The items to cast and where to start, derived from the list the viewer or album shows. */
data class CastQueuePlan(val items: List<CastItem>, val startIndex: Int, val skippedPrivate: Int) {
    companion object {
        /**
         * Keeps non-private items (and only photos when [photosOnly], for a slideshow) in their order. The
         * start is the item with [currentId]; when that item was dropped, the next kept item after it, or
         * the first one.
         */
        fun build(all: List<CastItem>, currentId: String, photosOnly: Boolean = false): CastQueuePlan {
            val skipped = all.count { it.isPrivate }
            val currentPosition = all.indexOfFirst { it.id == currentId }
            val kept = all.withIndex().filter { (_, item) ->
                !item.isPrivate && (!photosOnly || item.kind == CastKind.Image)
            }
            val items = kept.map { it.value }
            val start = kept.indexOfFirst { it.value.id == currentId }.takeIf { it >= 0 }
                ?: kept.indexOfFirst { it.index > currentPosition }.takeIf { it >= 0 && currentPosition >= 0 }
                ?: 0
            return CastQueuePlan(items, start, skipped)
        }
    }
}
