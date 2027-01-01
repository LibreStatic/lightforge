package com.librestatic.lightforge.core.data

import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.room.InvalidationTracker
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaOrder
import com.librestatic.lightforge.core.database.OrderedRow
import com.librestatic.lightforge.core.database.StackTimelineRow
import com.librestatic.lightforge.core.database.orderedRow
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.preferences.LibraryGrouping
import com.librestatic.lightforge.core.preferences.LibrarySettings
import com.librestatic.lightforge.core.preferences.LibrarySort
import com.librestatic.lightforge.core.selection.MediaQuery
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pages of photos of the device and of servers, from a place on or up to it, without counting or skipping rows. A key
 * is an exclusive bound.
 */
internal abstract class ServerPagingSource<T : Any>(
    private val database: GalleryDatabase,
    private val ascending: Boolean,
) : PagingSource<OrderedRow, T>() {
    private val waiting = AtomicBoolean()
    private val observer =
        object : InvalidationTracker.Observer("media_items", "archived_media", "photo_stacks", "photo_stack_members", "server_items", "audio_items") {
            override fun onInvalidated(tables: Set<String>) {
                if (tables.all { it in ReadInParts }) invalidateSoon() else invalidate()
            }
        }

    init {
        database.invalidationTracker.addObserver(observer)
        registerInvalidatedCallback { database.invalidationTracker.removeObserver(observer) }
    }

    /** A collection is saved folder by folder: many of them in a row make one new list. */
    @OptIn(DelicateCoroutinesApi::class)
    private fun invalidateSoon() {
        if (waiting.compareAndSet(false, true)) GlobalScope.launch(Dispatchers.Default) {
            delay(TogetherMillis)
            invalidate()
        }
    }

    protected abstract fun place(row: T): OrderedRow

    /** At most [limit] rows from [key] on, or [up] from it with the nearest first. */
    protected abstract suspend fun page(limit: Int, key: OrderedRow?, up: Boolean): List<T>

    /** As timelineRefreshKey: near the top it starts over, so that what is new appears there. */
    override fun getRefreshKey(state: PagingState<OrderedRow, T>): OrderedRow? {
        val position = state.anchorPosition ?: return null
        if (state.pages.firstOrNull()?.prevKey == null && position <= NearTopRows) return null
        val item = place(state.closestItemToPosition(position) ?: return null)
        return justBefore(item)
    }

    /** A place next to the one of [item], so that a list from there on begins with it. */
    protected open fun justBefore(item: OrderedRow): OrderedRow =
        item.copy(volumeName = if (ascending) "" else item.volumeName + "\uFFFF")

    override suspend fun load(params: LoadParams<OrderedRow>): LoadResult<OrderedRow, T> =
        try {
            val limit = params.loadSize.coerceIn(1, 500)
            val up = params is LoadParams.Prepend
            val rows = page(limit, params.key, up).let { if (up) it.asReversed() else it }
            LoadResult.Page(
                data = rows,
                prevKey = rows.firstOrNull()?.takeIf { params.key != null && (!up || rows.size == limit) }?.let(::place),
                nextKey = rows.lastOrNull()?.takeIf { up || rows.size == limit }?.let(::place),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            LoadResult.Error(failure)
        }

    private companion object {
        val ReadInParts = setOf("server_items", "audio_items")
        const val NearTopRows = 60
        const val TogetherMillis = 500L
    }
}

/** Photos with server collections, audio or both in it, in any order the person chose. */
internal class ServerTimelinePagingSource(
    database: GalleryDatabase,
    private val settings: LibrarySettings,
    private val servers: Boolean = true,
    private val audio: Set<AudioKind> = emptySet(),
) :
    ServerPagingSource<StackTimelineRow>(database, settings.ascending) {
    private val dao = database.libraryDao()

    override fun place(row: StackTimelineRow) = row.media.orderedRow()

    // The storage is part of the path, so there the id makes the difference.
    override fun justBefore(item: OrderedRow) =
        if (settings.sort.order != MediaOrder.Path) super.justBefore(item)
        else item.copy(mediaStoreId = item.mediaStoreId + if (settings.ascending) -1 else 1)

    override suspend fun page(limit: Int, key: OrderedRow?, up: Boolean): List<StackTimelineRow> {
        val dates =
            if (settings.sort.order == MediaOrder.DateTaken || settings.grouping == LibraryGrouping.None) ServerTimelineQuery.Dates()
            else {
                val byDate = settings.copy(sort = LibrarySort.DateTaken)
                ServerTimelineQuery.wholeGroups(settings.grouping, settings.ascending != up, limit, key?.timelineSortMillis) { edge ->
                    dao.stackTimelinePage(ServerTimelineQuery.page(byDate, limit, edge, up, servers = servers, audio = audio)).map { it.media.timelineSortMillis }
                }
            }
        return dao.stackTimelinePage(ServerTimelineQuery.page(settings, limit, key, up, dates, servers = servers, audio = audio))
    }
}

/** What [query] describes, by date and with the photos of servers: the archive, or the favourites. */
internal class ServerQueryPagingSource(database: GalleryDatabase, private val query: MediaQuery) :
    ServerPagingSource<MediaItemEntity>(database, query.sort == MediaQuery.Sort.OldestFirst) {
    private val dao = database.libraryDao()

    init {
        require(ServerTimelineQuery.covers(query) && query.sortField == MediaQuery.SortField.DateTaken)
    }

    override fun place(row: MediaItemEntity) = row.orderedRow()

    override suspend fun page(limit: Int, key: OrderedRow?, up: Boolean): List<MediaItemEntity> {
        val anchor = when {
            key != null -> anchor(key.volumeName.ifEmpty { "!" }, key.mediaStoreId, key.timelineSortMillis)
            query.sort == MediaQuery.Sort.OldestFirst -> anchor("!", 0, Long.MIN_VALUE)
            else -> anchor("\uFFFF", Long.MAX_VALUE, Long.MAX_VALUE)
        }
        return dao.rawSelectionPage(ServerTimelineQuery.viewerPage(query, anchor, if (up) ViewerPageSide.Previous else ViewerPageSide.Next, limit))
    }

    private fun anchor(volumeName: String, id: Long, millis: Long) =
        TimelineMedia(MediaKey(volumeName, id), MediaKind.Image, 0, millis, 0, 0, 0)
}
