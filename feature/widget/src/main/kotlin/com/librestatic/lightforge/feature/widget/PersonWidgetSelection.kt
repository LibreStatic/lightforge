package com.librestatic.lightforge.feature.widget

/** What a Person widget shows after one update. */
internal sealed interface PersonWidgetContent {
    /** Person gone, hidden, unnamed, or without a showable photo: empty state, cached photo dropped. */
    data object Empty : PersonWidgetContent
    data class Photo(val name: String, val mediaStoreId: Long) : PersonWidgetContent
}

internal object PersonWidgetSelection {
    const val PHOTO_LIMIT = 200

    /**
     * [name] is null when the person no longer qualifies (deleted, hidden, unnamed); the re-check
     * happens on every update. [mediaIds] are already filtered for trash, access and Archive.
     * Rotation advances past [previousId]; a vanished previous photo restarts from the first.
     */
    fun next(name: String?, mediaIds: List<Long>, previousId: Long?): PersonWidgetContent {
        if (name == null || mediaIds.isEmpty()) return PersonWidgetContent.Empty
        val previousIndex = if (previousId == null) -1 else mediaIds.indexOf(previousId)
        return PersonWidgetContent.Photo(name, mediaIds[(previousIndex + 1) % mediaIds.size])
    }
}
