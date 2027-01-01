package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.FolderSummaryRow
import com.librestatic.lightforge.core.database.LibraryDao
import com.librestatic.lightforge.core.database.ListedPerFolderRow
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/*
 * The grids hide items as soon as their move to trash is approved, while the index hears about it only when the
 * undo window ends. These counts leave out the same items, so a number never disagrees with the grid it describes.
 */

private const val IdsPerRead = 500

private fun Set<MediaKey>.idsByVolume(): Map<String, List<Long>> = groupBy({ it.volumeName }, { it.mediaStoreId })

/**
 * The number of items the grid of [key] shows with [hidden] left out. A read in progress is finished instead of
 * being restarted by the next write, so a busy scan or analysis cannot keep an old number on screen.
 */
internal fun LibraryDao.visibleItemCount(key: AlbumKey, hidden: Flow<Set<MediaKey>>): Flow<Long> {
    val changes: Flow<Long> = when (key) {
        is AlbumKey.Physical -> observePhysicalAlbumCount(key.volumeName, key.bucketId)
        is AlbumKey.Virtual -> observeVirtualAlbumCount(key.albumId)
    }
    return combine(changes, hidden) { _, keys -> keys }.conflate().map { keys ->
        val ids = keys.idsByVolume()
        when (key) {
            is AlbumKey.Physical -> visiblePhysicalAlbumCount(key.volumeName, key.bucketId, ids[key.volumeName].orEmpty())
            is AlbumKey.Virtual -> visibleVirtualAlbumCount(key.albumId, ids)
        }
    }.distinctUntilChanged()
}

/** How many of the [hidden] items each album still counts in the index. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun LibraryDao.hiddenItemCounts(hidden: Flow<Set<MediaKey>>): Flow<Map<AlbumKey, Long>> =
    hidden.distinctUntilChanged().flatMapLatest { keys ->
        if (keys.isEmpty()) flowOf(emptyMap()) else observeAlbumContents().conflate().map { hiddenItemCounts(keys) }
    }.distinctUntilChanged()

private suspend fun LibraryDao.hiddenItemCounts(keys: Set<MediaKey>): Map<AlbumKey, Long> {
    val counts = HashMap<AlbumKey, Long>()
    for ((volumeName, ids) in keys.idsByVolume()) for (chunk in ids.chunked(IdsPerRead)) {
        listedPerPhysicalAlbum(volumeName, chunk).forEach { counts.merge(AlbumKey.Physical(volumeName, it.albumRef), it.itemCount, Long::plus) }
        listedPerVirtualAlbum(volumeName, chunk).forEach { counts.merge(AlbumKey.Virtual(it.albumRef), it.itemCount, Long::plus) }
    }
    return counts
}

/** This album with the items the grids hide taken off its count; [hidden] comes from [GalleryAlbumRepository.hiddenItemCounts]. */
fun AlbumSummary.withoutHidden(hidden: Map<AlbumKey, Long>): AlbumSummary =
    hidden[key]?.let { copy(itemCount = (itemCount - it).coerceAtLeast(0)) } ?: this

/** The folder rows with the [hidden] items taken off their counts. An emptied folder stays until the index drops it. */
internal fun LibraryDao.folderSummariesWithout(hidden: Flow<Set<MediaKey>>): Flow<List<FolderSummaryRow>> =
    combine(folderSummaries(), hidden.distinctUntilChanged()) { rows, keys -> rows to keys }.conflate().map { (rows, keys) ->
        keys.idsByVolume().entries.fold(rows) { current, (volumeName, ids) ->
            ids.chunked(IdsPerRead).fold(current) { left, chunk -> left.minus(volumeName, listedPerFolder(volumeName, chunk)) }
        }
    }

private fun List<FolderSummaryRow>.minus(volumeName: String, listed: List<ListedPerFolderRow>): List<FolderSummaryRow> {
    if (listed.isEmpty()) return this
    fun groupKey(relativePath: String?, bucketId: Long?) = relativePath to bucketId.takeIf { relativePath == null }
    val byGroup = listed.associateBy { groupKey(it.relativePath, it.bucketId) }
    return map { row ->
        val less = byGroup[groupKey(row.relativePath, row.bucketId)]?.takeIf { row.volumeName == volumeName } ?: return@map row
        row.copy(
            directCount = (row.directCount - less.itemCount).coerceAtLeast(0),
            imageCount = (row.imageCount - less.imageCount).coerceAtLeast(0),
            videoCount = (row.videoCount - less.videoCount).coerceAtLeast(0),
            totalBytes = (row.totalBytes - less.totalBytes).coerceAtLeast(0),
        )
    }
}
