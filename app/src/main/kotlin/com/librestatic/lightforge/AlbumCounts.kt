package com.librestatic.lightforge

import androidx.paging.PagingData
import androidx.paging.map
import com.librestatic.lightforge.core.data.withoutHidden
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** The live item count of an album, as its grid shows it. */
internal data class LiveAlbumCount(val key: AlbumKey, val items: Long)

/** Follows the count of whichever album is open; [count] is the live count of one album. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun openAlbumCounts(open: Flow<AlbumKey?>, count: (AlbumKey) -> Flow<Long>): Flow<LiveAlbumCount> =
    open.distinctUntilChanged().flatMapLatest { key ->
        if (key == null) emptyFlow() else count(key).map { LiveAlbumCount(key, it) }
    }

/**
 * This album with the last [live] count known for it. An album picked from a list brings the number the list
 * had; picking the album that is already open would otherwise put that old number back for good.
 */
internal fun AlbumSummary.withLiveCount(live: LiveAlbumCount?): AlbumSummary =
    if (live == null || live.key != key || live.items == itemCount) this else copy(itemCount = live.items)

/** Album cards without the items the grids already hide. */
internal fun Flow<PagingData<AlbumSummary>>.withoutHidden(hidden: Flow<Map<AlbumKey, Long>>): Flow<PagingData<AlbumSummary>> =
    combine(this, hidden) { data, counts -> if (counts.isEmpty()) data else data.map { it.withoutHidden(counts) } }
