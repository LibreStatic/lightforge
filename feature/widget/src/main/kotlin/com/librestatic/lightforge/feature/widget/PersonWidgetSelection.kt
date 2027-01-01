package com.librestatic.lightforge.feature.widget

import com.librestatic.lightforge.core.database.WidgetPersonRow

/** What a Person widget shows after one update. */
internal sealed interface PersonWidgetContent {
    /** Person gone, hidden, or without a showable photo: empty state, cached photo dropped. */
    data object Empty : PersonWidgetContent
    /** [name] is null for a person nobody has named yet: the photo then goes without a caption. */
    data class Photo(val name: String?, val mediaStoreId: Long) : PersonWidgetContent
}

internal object PersonWidgetSelection {
    const val PHOTO_LIMIT = 200

    /**
     * [person] is null when they no longer qualify (deleted, hidden); the re-check
     * happens on every update. [mediaIds] are already filtered for trash, access and Archive.
     * Rotation advances past [previousId]; a vanished previous photo restarts from the first.
     */
    fun next(person: WidgetPersonRow?, mediaIds: List<Long>, previousId: Long?): PersonWidgetContent {
        if (person == null || mediaIds.isEmpty()) return PersonWidgetContent.Empty
        val previousIndex = if (previousId == null) -1 else mediaIds.indexOf(previousId)
        return PersonWidgetContent.Photo(person.displayName, mediaIds[(previousIndex + 1) % mediaIds.size])
    }
}
