package com.librestatic.lightforge

import androidx.paging.PagingData
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.model.TimelineDayBucket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn

internal data class AlbumRequest(val key: AlbumKey, val filter: AlbumMediaFilter, val sort: AlbumSort)

/** The photos of one request and their dates. What one of these gives is never of another album, filter or order. */
internal class AlbumListing<T : Any>(
    val request: AlbumRequest,
    /** Grows with each new listing, so that a grid starts at the top for each one and keeps its place within it. */
    val opening: Int,
    val pages: Flow<PagingData<T>>,
    /** Null until read; empty where the order has no dates. */
    val days: StateFlow<List<TimelineDayBucket>?>,
)

/** What an album showed last, to show while it is read again. */
internal class AlbumSaved<T : Any>(val page: PagingData<T>, val days: List<TimelineDayBucket>)

/**
 * The listing of the album that is open. Asking for another one changes [current] at once and stops the one before,
 * instead of leaving its photos on screen until the new ones are read.
 */
internal class AlbumListings<T : Any>(
    private val parent: CoroutineScope,
    private val media: (AlbumRequest, CoroutineScope) -> Flow<PagingData<T>>,
    private val days: (AlbumRequest) -> Flow<List<TimelineDayBucket>>,
    private val saved: (AlbumRequest) -> AlbumSaved<T>? = { null },
) {
    private val mutableCurrent = MutableStateFlow<AlbumListing<T>?>(null)
    val current: StateFlow<AlbumListing<T>?> = mutableCurrent.asStateFlow()
    private var running: Job? = null
    private var openings = 0

    fun show(request: AlbumRequest, reopen: Boolean = false) {
        if (!reopen && mutableCurrent.value?.request == request) return
        running?.cancel()
        val job = SupervisorJob(parent.coroutineContext[Job])
        running = job
        val scope = CoroutineScope(parent.coroutineContext + job)
        val last = saved(request)
        val live = media(request, scope)
        mutableCurrent.value = AlbumListing(
            request,
            ++openings,
            // What was kept is there from the first frame, until the first reading arrives.
            if (last == null) live else live.startingWith(last.page, scope),
            days(request).stateIn(scope, SharingStarted.Eagerly, last?.days),
        )
    }
}
