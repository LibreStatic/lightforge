package com.librestatic.lightforge.core.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.map
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteQuery
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.database.AlbumFolderMemberEntity
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumPagingSource
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.AlbumTarget
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.PhysicalAlbumRow
import com.librestatic.lightforge.core.database.VirtualAlbumEntity
import com.librestatic.lightforge.core.database.VirtualAlbumMediaEntity
import com.librestatic.lightforge.core.database.VirtualAlbumRow
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.util.Locale

class GalleryAlbumRepository(
    private val database: GalleryDatabase,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.libraryDao()
    private val summaries = PagingInvalidator()

    /** Reloads album summaries (and their counts) even when Room saw no table change. */
    fun invalidateSummaries() = summaries.invalidate()

    fun physicalAlbums(duplicates: Set<String>): Flow<PagingData<AlbumSummary>> = Pager(
        config = summaryPagingConfig(),
        pagingSourceFactory = summaries.track(dao::physicalAlbums),
    ).flow.map { page -> page.map { it.summary(duplicates) } }

    fun virtualAlbums(): Flow<PagingData<AlbumSummary>> = Pager(
        config = summaryPagingConfig(),
        pagingSourceFactory = summaries.track(dao::virtualAlbums),
    ).flow.map { page -> page.map { it.summary() } }

    /** Live number of items the grid of [key] shows while it leaves [hidden] out. */
    fun itemCount(key: AlbumKey, hidden: Flow<Set<MediaKey>>): Flow<Long> = dao.visibleItemCount(key, hidden)

    /** How many of the [hidden] items each album summary still counts; see [withoutHidden]. */
    fun hiddenItemCounts(hidden: Flow<Set<MediaKey>>): Flow<Map<AlbumKey, Long>> = dao.hiddenItemCounts(hidden)

    /**
     * [seed] picks the shuffle [AlbumSort.Random] shows. With [jumping] the pages know their place among all the
     * photos: what is not loaded yet arrives as null, and the grid can go straight to any position.
     */
    fun media(
        key: AlbumKey,
        filter: AlbumMediaFilter = AlbumMediaFilter.All,
        sort: AlbumSort = AlbumSort.NewestFirst,
        seed: Long = 0,
        jumping: Boolean = false,
    ): Flow<PagingData<TimelineMedia>> = Pager(
        config = mediaPagingConfig(jumping),
        pagingSourceFactory = {
            if (jumping) dao.rawAlbumPagingSource(AlbumPagingSource.query(key.target(), filter, sort, seed))
            else AlbumPagingSource(database, key.target(), filter, sort, seed = seed)
        },
    ).flow.map { page -> page.map { it.toTimelineMedia() } }

    /** Media stored in one folder by exact path, optionally with every subfolder below it; [jumping] as in [media]. */
    fun mediaInFolder(
        volumeName: String,
        relativePath: String,
        includeSubfolders: Boolean,
        filter: AlbumMediaFilter = AlbumMediaFilter.All,
        sort: AlbumSort = AlbumSort.NewestFirst,
        seed: Long = 0,
        jumping: Boolean = false,
    ): Flow<PagingData<TimelineMedia>> = Pager(
        config = mediaPagingConfig(jumping),
        pagingSourceFactory = {
            if (jumping) dao.rawAlbumPagingSource(
                FolderMediaSql.page(volumeName, relativePath, includeSubfolders, filter, sort, key = null, limit = null, seed),
            ) else FolderMediaPagingSource(database, volumeName, relativePath, includeSubfolders, filter, sort, seed)
        },
    ).flow.map { page -> page.map { it.toTimelineMedia() } }

    /** How many photos each day of [media] has, in its order; none when that is not the order of a date. */
    fun mediaDays(key: AlbumKey, filter: AlbumMediaFilter, sort: AlbumSort): Flow<List<TimelineDayBucket>> =
        days(AlbumPagingSource.query(key.target(), filter, sort), sort)

    /** As [mediaDays], for [mediaInFolder]. */
    fun folderDays(
        volumeName: String,
        relativePath: String,
        includeSubfolders: Boolean,
        filter: AlbumMediaFilter,
        sort: AlbumSort,
    ): Flow<List<TimelineDayBucket>> =
        days(FolderMediaSql.page(volumeName, relativePath, includeSubfolders, filter, sort, key = null, limit = null), sort)

    @OptIn(FlowPreview::class)
    private fun days(list: SupportSQLiteQuery, sort: AlbumSort): Flow<List<TimelineDayBucket>> {
        val counts = AlbumDays.counts(list, sort) ?: return flowOf(emptyList())
        return flow {
            // Only later changes wait: the grid is not shown until its dates are known.
            var first = true
            emitAll(dao.albumDayCounts(counts).debounce { if (first) 0L.also { first = false } else IndexDebounceMillis })
        }.map { rows -> rows.map { TimelineDayBucket(LocalDate.parse(it.day).toEpochDay(), it.count) } }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
    }

    /** The photos at [places] of [media], read or not. Not for a random order. */
    suspend fun mediaAt(key: AlbumKey, filter: AlbumMediaFilter, sort: AlbumSort, places: IntRange): List<TimelineMedia> =
        dao.albumRows(AlbumDays.rows(AlbumPagingSource.query(key.target(), filter, sort), places)).map { it.toTimelineMedia() }

    /** As [mediaAt], for [mediaInFolder]. */
    suspend fun folderMediaAt(
        volumeName: String,
        relativePath: String,
        includeSubfolders: Boolean,
        filter: AlbumMediaFilter,
        sort: AlbumSort,
        places: IntRange,
    ): List<TimelineMedia> =
        dao.albumRows(
            AlbumDays.rows(FolderMediaSql.page(volumeName, relativePath, includeSubfolders, filter, sort, key = null, limit = null), places),
        ).map { it.toTimelineMedia() }

    suspend fun folderMediaCount(
        volumeName: String,
        relativePath: String,
        includeSubfolders: Boolean,
        filter: AlbumMediaFilter = AlbumMediaFilter.All,
    ): Long = dao.rawCount(FolderMediaSql.count(volumeName, relativePath, includeSubfolders, filter))

    suspend fun createVirtualAlbum(name: String): Long {
        val displayName = validateName(name)
        val now = nowMillis()
        return dao.insertVirtualAlbum(
            VirtualAlbumEntity(
                name = displayName,
                normalizedName = displayName.normalized(),
                createdAtMillis = now,
                updatedAtMillis = now,
            ),
        )
    }

    suspend fun renameVirtualAlbum(albumId: Long, name: String): Boolean {
        require(albumId > 0)
        val displayName = validateName(name)
        return dao.renameVirtualAlbum(albumId, displayName, displayName.normalized(), nowMillis()) == 1
    }

    suspend fun setVirtualAlbumCover(albumId: Long, key: MediaKey?): Boolean {
        require(albumId > 0)
        return dao.setVirtualAlbumCover(albumId, key?.volumeName, key?.mediaStoreId, nowMillis()) == 1
    }

    suspend fun deleteVirtualAlbum(albumId: Long): Boolean {
        require(albumId > 0)
        return database.withTransaction {
            dao.deleteAlbumFolderMember(AlbumFolderMemberEntity.Virtual, "", albumId)
            dao.deleteVirtualAlbum(albumId) == 1
        }
    }

    /** Adds references only; MediaStore rows and files are never moved or renamed. */
    suspend fun addToVirtualAlbum(albumId: Long, keys: List<MediaKey>): Int {
        require(albumId > 0)
        require(keys.size <= MaxMutationChunk) { "Album mutations must be streamed in bounded chunks" }
        val now = nowMillis()
        return dao.addVirtualAlbumMedia(
            keys.distinct().map { VirtualAlbumMediaEntity(albumId, it.volumeName, it.mediaStoreId, now) },
        ).count { it != -1L }
    }

    suspend fun removeFromVirtualAlbum(albumId: Long, key: MediaKey): Boolean =
        dao.removeVirtualAlbumMedia(albumId, key.volumeName, key.mediaStoreId) == 1

    suspend fun physicalAvailability(key: AlbumKey.Physical): AlbumAvailability =
        if (dao.isPhysicalAlbumAvailable(key.volumeName, key.bucketId)) {
            AlbumAvailability.Available
        } else {
            AlbumAvailability.VolumeUnavailable
        }

    private fun validateName(name: String): String = name.trim().replace(Whitespace, " ").also {
        require(it.isNotEmpty()) { "Album name cannot be blank" }
        require(it.length <= MaxAlbumNameLength) { "Album name is too long" }
    }

    private fun String.normalized() = lowercase(Locale.ROOT)

    private fun AlbumKey.target(): AlbumTarget = when (this) {
        is AlbumKey.Physical -> AlbumTarget.Physical(volumeName, bucketId)
        is AlbumKey.Virtual -> AlbumTarget.Virtual(albumId)
    }

    private fun VirtualAlbumRow.summary() = AlbumSummary(
        key = AlbumKey.Virtual(albumId),
        name = name,
        itemCount = itemCount,
        latestSortMillis = latestSortMillis,
        cover = if (coverVolumeName != null && coverMediaStoreId != null) {
            MediaKey(requireNotNull(coverVolumeName), requireNotNull(coverMediaStoreId))
        } else {
            null
        },
        availability = AlbumAvailability.Available,
    )

    private fun mediaPagingConfig(jumping: Boolean) = PagingConfig(
        pageSize = 120,
        initialLoadSize = 180,
        prefetchDistance = 120,
        enablePlaceholders = jumping,
        maxSize = 600,
        jumpThreshold = if (jumping) 360 else PagingSource.LoadResult.Page.COUNT_UNDEFINED,
    )

    private fun summaryPagingConfig() = PagingConfig(
        pageSize = 40,
        initialLoadSize = 60,
        prefetchDistance = 40,
        enablePlaceholders = false,
        maxSize = 240,
    )

    companion object {
        const val MaxMutationChunk = 500
        const val MaxAlbumNameLength = 200
        private val Whitespace = Regex("\\s+")
    }
}

/**
 * The name a device folder shows: its display name, else the last segment of its path, else null
 * (media the system filed without any folder information).
 */
internal fun physicalAlbumName(displayName: String?, relativePath: String?): String? =
    displayName?.takeIf(String::isNotBlank)
        ?: relativePath?.trim('/')?.substringAfterLast('/')?.takeIf(String::isNotBlank)

public fun duplicateAlbumNames(rows: List<PhysicalAlbumRow>): Set<String> =
    rows.mapNotNull { physicalAlbumName(it.displayName, it.relativePath) }
        .groupingBy { it }.eachCount().filterValues { it > 1 }.keys

internal fun PhysicalAlbumRow.summary(duplicates: Set<String>): AlbumSummary {
    val name = physicalAlbumName(displayName, relativePath)
    val parent = relativePath?.trim('/')?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() && name in duplicates }
    return AlbumSummary(
        key = AlbumKey.Physical(volumeName, bucketId),
        name = name,
        parentPath = parent,
        itemCount = itemCount,
        latestSortMillis = latestSortMillis,
        cover = coverMediaStoreId?.let { MediaKey(volumeName, it) },
        availability = if (isAvailable) AlbumAvailability.Available else AlbumAvailability.VolumeUnavailable,
    )
}
