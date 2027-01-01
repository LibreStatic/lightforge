package com.librestatic.lightforge.core.database

import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.room.InvalidationTracker
import androidx.sqlite.db.SimpleSQLiteQuery
import kotlinx.coroutines.CancellationException

sealed interface AlbumTarget {
    data class Physical(val volumeName: String, val bucketId: Long) : AlbumTarget
    data class Virtual(val albumId: Long) : AlbumTarget
}

enum class AlbumMediaFilter(val mediaStoreType: Int) { All(0), Images(1), Videos(3) }
enum class AlbumSort {
    NewestFirst, OldestFirst, ModifiedNewest, ModifiedOldest,
    NameAscending, NameDescending, NameExactAscending, NameExactDescending, PathAscending, PathDescending,
    SizeAscending, SizeDescending, Random;
    val ascending: Boolean
        get() = when (this) {
            OldestFirst, ModifiedOldest, NameAscending, NameExactAscending, PathAscending, SizeAscending, Random -> true
            NewestFirst, ModifiedNewest, NameDescending, NameExactDescending, PathDescending, SizeDescending -> false
        }
    val order: MediaOrder
        get() = when (this) {
            NewestFirst, OldestFirst -> MediaOrder.DateTaken
            ModifiedNewest, ModifiedOldest -> MediaOrder.DateModified
            NameAscending, NameDescending -> MediaOrder.Name
            NameExactAscending, NameExactDescending -> MediaOrder.NameExact
            PathAscending, PathDescending -> MediaOrder.Path
            SizeAscending, SizeDescending -> MediaOrder.Size
            Random -> MediaOrder.Random
        }
}

class AlbumPagingSource(
    private val database: GalleryDatabase,
    private val target: AlbumTarget,
    private val filter: AlbumMediaFilter,
    private val sort: AlbumSort,
    private val dao: LibraryDao = database.libraryDao(),
    /** Which shuffle [AlbumSort.Random] shows. */
    private val seed: Long = 0,
) : PagingSource<OrderedRow, MediaItemEntity>() {
    private val observer = object : InvalidationTracker.Observer("media_items", "virtual_album_media") {
        override fun onInvalidated(tables: Set<String>) = invalidate()
    }

    init {
        database.invalidationTracker.addObserver(observer)
        registerInvalidatedCallback { database.invalidationTracker.removeObserver(observer) }
    }

    override fun getRefreshKey(state: PagingState<OrderedRow, MediaItemEntity>): OrderedRow? = null

    override suspend fun load(params: LoadParams<OrderedRow>): LoadResult<OrderedRow, MediaItemEntity> =
        try {
            val limit = params.loadSize.coerceIn(1, 500)
            val queriedRows = loadRows(params.key, limit + 1)
            val hasMore = queriedRows.size > limit
            val rows = queriedRows.take(limit)
            LoadResult.Page(
                data = rows,
                prevKey = null,
                nextKey = rows.lastOrNull()?.takeIf { hasMore }?.orderedRow(),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            LoadResult.Error(failure)
        }

    private suspend fun loadRows(key: OrderedRow?, limit: Int): List<MediaItemEntity> =
        if (sort == AlbumSort.NewestFirst || sort == AlbumSort.OldestFirst) {
            when (val album = target) {
                is AlbumTarget.Physical -> loadPhysical(album, key, limit)
                is AlbumTarget.Virtual -> loadVirtual(album, key, limit)
            }
        } else dao.rawSelectionPage(orderedQuery(key, limit))

    private fun orderedQuery(key: OrderedRow?, limit: Int) = query(target, filter, sort, seed, key, limit)

    companion object {
        /** The photos of [target] in order: all of them, or [limit] after [key]. */
        fun query(
            target: AlbumTarget,
            filter: AlbumMediaFilter,
            sort: AlbumSort,
            seed: Long = 0,
            key: OrderedRow? = null,
            limit: Int? = null,
        ): SimpleSQLiteQuery {
            val args = mutableListOf<Any>()
            val where = mutableListOf("m.isAccessible=1", "m.isTrashed=0")
            val from = when (val album = target) {
                is AlbumTarget.Physical -> {
                    where += "m.volumeName=?"; args += album.volumeName
                    where += "m.bucketId=?"; args += album.bucketId
                    "media_items m"
                }
                is AlbumTarget.Virtual -> {
                    where += "vm.albumId=?"; args += album.albumId
                    "virtual_album_media vm JOIN media_items m ON m.volumeName=vm.volumeName AND m.mediaStoreId=vm.mediaStoreId"
                }
            }
            if (filter != AlbumMediaFilter.All) {
                where += "m.mediaType=?"; args += filter.mediaStoreType
            }
            val field = sort.order.expression("m.", seed)
            val direction = if (sort.ascending) "ASC" else "DESC"
            if (key != null) where += keysetAfter(sort.order, sort.ascending, key, seed, args)
            if (limit != null) args += limit
            return SimpleSQLiteQuery("SELECT m.* FROM $from WHERE ${where.joinToString(" AND ")} " +
                "ORDER BY $field $direction, m.mediaStoreId $direction, m.volumeName $direction" +
                if (limit != null) " LIMIT ?" else "", args.toTypedArray())
        }
    }

    private suspend fun loadPhysical(
        album: AlbumTarget.Physical,
        key: OrderedRow?,
        limit: Int,
    ) = when (sort) {
        AlbumSort.NewestFirst -> key?.let {
            dao.physicalAlbumPageAfter(
                album.volumeName, album.bucketId, filter.mediaStoreType,
                it.timelineSortMillis, it.mediaStoreId, limit,
            )
        } ?: dao.firstPhysicalAlbumPage(album.volumeName, album.bucketId, filter.mediaStoreType, limit)
        AlbumSort.OldestFirst -> key?.let {
            dao.physicalAlbumPageAfterOldest(
                album.volumeName, album.bucketId, filter.mediaStoreType,
                it.timelineSortMillis, it.mediaStoreId, limit,
            )
        } ?: dao.firstPhysicalAlbumPageOldest(album.volumeName, album.bucketId, filter.mediaStoreType, limit)
        else -> error("Non-date ordering uses orderedQuery")
    }

    private suspend fun loadVirtual(
        album: AlbumTarget.Virtual,
        key: OrderedRow?,
        limit: Int,
    ) = when (sort) {
        AlbumSort.NewestFirst -> key?.let {
            dao.virtualAlbumPageAfter(
                album.albumId, filter.mediaStoreType, it.timelineSortMillis,
                it.mediaStoreId, it.volumeName, limit,
            )
        } ?: dao.firstVirtualAlbumPage(album.albumId, filter.mediaStoreType, limit)
        AlbumSort.OldestFirst -> key?.let {
            dao.virtualAlbumPageAfterOldest(
                album.albumId, filter.mediaStoreType, it.timelineSortMillis,
                it.mediaStoreId, it.volumeName, limit,
            )
        } ?: dao.firstVirtualAlbumPageOldest(album.albumId, filter.mediaStoreType, limit)
        else -> error("Non-date ordering uses orderedQuery")
    }
}
