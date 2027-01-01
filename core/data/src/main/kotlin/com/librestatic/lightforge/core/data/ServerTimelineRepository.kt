package com.librestatic.lightforge.core.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.map
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineDayCover
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.preferences.LibraryGrouping
import com.librestatic.lightforge.core.preferences.LibrarySettings
import com.librestatic.lightforge.core.preferences.LibrarySort
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** A folder of a server that the person added; [root] is its path from the top of the server, "/photos". */
data class ServerCollection(val connectionId: String, val root: String)

/** Where a photo with a saved number is, and which version of the file it stands for. */
data class ServerItemPlace(
    val connectionId: String,
    val folder: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    val mimeType: String,
    val isVideo: Boolean,
)

/**
 * Several server collections as one list, without the photos of the device. It knows the ones that are shown in
 * Photos: the others are not read by themselves.
 */
class ServerTimelineRepository(private val database: GalleryDatabase) {
    private val dao = database.serverItemsDao()

    fun timeline(
        zoneId: ZoneId,
        collections: Set<ServerCollection>,
        settings: LibrarySettings = LibrarySettings(),
    ): Flow<PagingData<TimelineEntry>> =
        Pager(PagingConfig(pageSize = 120, initialLoadSize = 180, prefetchDistance = 180, enablePlaceholders = false, maxSize = 720)) {
            dao.serverPagingSource(ServerTimelineQuery.joined(collections, settings))
        }.flow.map { data ->
            val media = data.map { TimelineEntry.Media(it.toTimelineMedia()) as TimelineEntry }
            if (settings.grouping == LibraryGrouping.None) media
            else
                media.insertSeparators { before: TimelineEntry?, after: TimelineEntry? ->
                    val next = (after as? TimelineEntry.Media)?.value?.dateGroup(zoneId, settings.grouping) ?: return@insertSeparators null
                    val previous = (before as? TimelineEntry.Media)?.value?.dateGroup(zoneId, settings.grouping)
                    if (previous == next) null else TimelineEntry.DayHeader(next.first, next.second)
                }
        }

    /** The photos of each day, or null when the order is not by date. */
    @OptIn(FlowPreview::class)
    fun timelineIndex(collections: Set<ServerCollection>, settings: LibrarySettings): Flow<TimelineIndex?> {
        if (settings.sort != LibrarySort.DateTaken) return flowOf(null)
        return dao.timelineDayCounts(ServerTimelineQuery.joinedDayCounts(collections, settings))
            .debounce(IndexDebounceMillis)
            .map { rows ->
                TimelineIndex(
                    rows.map { row ->
                        val cover = row.mediaStoreId?.let { id ->
                            row.volumeName?.let { TimelineDayCover(MediaKey(it, id), (row.generationModified ?: 0L).coerceAtLeast(0L)) }
                        }
                        TimelineDayBucket(LocalDate.parse(row.day).toEpochDay(), row.count, cover)
                    },
                    settings.ascending,
                )
            }
            .flowOn(Dispatchers.Default)
    }

    suspend fun place(id: Long): ServerItemPlace? =
        dao.item(id)?.let {
            ServerItemPlace(it.connectionId, it.folder, it.displayName, it.sizeBytes, it.modifiedMillis, it.mimeType, it.mediaType == 3)
        }
}
