package com.librestatic.lightforge

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.selection.MediaQuery
import java.time.Instant
import java.time.ZoneId

/**
 * Remembers on disk which items are inside their undo window. The index still lists them as if they
 * were not in the trash, so if the app dies in that window the next start re-reads them.
 */
internal class HeldTrashJournal(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("held_trash", Context.MODE_PRIVATE))

    @Synchronized fun keys(): Set<MediaKey> = preferences.getStringSet(Key, emptySet()).orEmpty().mapNotNullTo(LinkedHashSet()) { entry ->
        val id = entry.substringAfterLast('/').toLongOrNull()
        val volume = entry.substringBeforeLast('/', "")
        if (id == null || volume.isBlank()) null else MediaKey(volume, id)
    }

    @Synchronized fun add(keys: Collection<MediaKey>) = store(keys() + keys)

    @Synchronized fun remove(keys: Collection<MediaKey>) = store(keys() - keys.toSet())

    private fun store(keys: Set<MediaKey>) = preferences.edit {
        if (keys.isEmpty()) remove(Key) else putStringSet(Key, keys.mapTo(HashSet()) { "${it.volumeName}/${it.mediaStoreId}" })
    }

    private companion object {
        const val Key = "keys"
    }
}

/**
 * Grids that hide items as soon as the move to trash is approved. Only there can the index wait for
 * the undo window: any other list would keep showing the item meanwhile.
 */
internal fun MediaQuery.Scope.hidesTrashedAtOnce(): Boolean = when (this) {
    is MediaQuery.Scope.Timeline, is MediaQuery.Scope.PhysicalAlbum, is MediaQuery.Scope.VirtualAlbum,
    is MediaQuery.Scope.Folder, is MediaQuery.Scope.Search -> true
    else -> false
}

/** The timeline histogram without rows that are hidden but still indexed, and the days left with nothing to show. */
internal data class VisibleTimelineIndex(val index: TimelineIndex?, val emptiedDays: Set<Long>)

/** [hidden] are the indexed rows of the items being hidden; those already marked as trashed are not counted twice. */
internal fun TimelineIndex.withoutHidden(hidden: List<MediaItemEntity>, zone: ZoneId): VisibleTimelineIndex {
    fun MediaItemEntity.epochDay() = Instant.ofEpochMilli(timelineSortMillis).atZone(zone).toLocalDate().toEpochDay()
    val days = hidden.mapTo(HashSet()) { it.epochDay() }
    val stillCounted = hidden.filter { !it.isTrashed && it.isAccessible }.groupingBy { it.epochDay() }.eachCount()
    val visible = this.days.mapNotNull { day ->
        val count = day.count - (stillCounted[day.epochDay] ?: 0)
        if (count > 0) day.copy(count = count) else null
    }
    return VisibleTimelineIndex(TimelineIndex(visible, ascending), days - visible.mapTo(HashSet()) { it.epochDay })
}
