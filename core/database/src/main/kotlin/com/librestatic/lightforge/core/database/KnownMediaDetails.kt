package com.librestatic.lightforge.core.database

/** An item whose date the person chose; for use inside a statement over media_items. */
internal const val ChosenDateSql =
    "SELECT 1 FROM portable_timeline_overrides o WHERE o.volumeName = media_items.volumeName " +
        "AND o.mediaStoreId = media_items.mediaStoreId AND o.generationAdded = media_items.generationAdded"

/**
 * This row as MediaStore lists it, without losing what an earlier look at the file found.
 *
 * A file that did not change keeps its details. A changed one is read again, but until then an item without a
 * capture date stays where it was in the timeline instead of jumping to the day it was added. That place is only
 * kept for a photo about to be read: [LibraryDao.applyProbedDetails] settles it, also when the file has no date.
 */
internal fun MediaItemEntity.keepingKnownDetails(before: KnownMediaGeneration?): MediaItemEntity = when {
    before == null || before.generationAdded != generationAdded -> this
    before.generationModified == generationModified && !before.needsProbe -> copy(
        durationMillis = if (durationMillis > 0) durationMillis else before.durationMillis,
        width = if (width > 0) width else before.width,
        height = if (height > 0) height else before.height,
        isAnimated = isAnimated || before.isAnimated,
        dateTakenMillis = dateTakenMillis ?: before.dateTakenMillis,
        timelineSortMillis = if (dateTakenMillis == null) before.timelineSortMillis else timelineSortMillis,
        needsProbe = false,
    )
    dateTakenMillis == null && needsProbe && mediaType == 1 -> copy(timelineSortMillis = before.timelineSortMillis)
    else -> this
}
