package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The folder of an album that is seen together with others. */
data class RemoteJoinedPart(val connectionId: String, val root: RemotePath)

/**
 * Several albums as one, of one server or of all of them. Each album is gone through as when it is open alone, with
 * the same rules and limits: first what is saved, also without a connection, and then what the server answers. One
 * after another in each server, and the servers at the same time, so that one that does not answer holds up no other.
 */
class RemoteJoined(
    private val scope: CoroutineScope,
    /** Goes through one album, up to so many files. */
    private val library: (files: Int) -> RemoteLibrary,
    private val maxFiles: Int = 100_000,
) {
    private class Part(val album: RemoteJoinedPart, val library: RemoteLibrary)

    private val mutableState = MutableStateFlow<RemoteLibraryState?>(null)
    val state: StateFlow<RemoteLibraryState?> = mutableState.asStateFlow()
    private var id: String? = null
    private var parts = emptyList<Part>()
    private var job: Job? = null

    /** [id] says which ones they are together; its [state] has it in the place of the server. */
    @Synchronized
    fun open(id: String, albums: List<RemoteJoinedPart>, again: Boolean = false) {
        if (this.id == id && parts.map { it.album } == albums) {
            if (!again && job?.isActive == true && mutableState.value?.running == true) return
        } else {
            parts.forEach { it.library.forget() }
            val each = maxOf(MinFiles, maxFiles / maxOf(1, albums.size))
            parts = albums.map { Part(it, library(each)) }
            mutableState.value = RemoteLibraryState(id, RemotePath.Root)
        }
        this.id = id
        job?.cancel()
        mutableState.update { it?.copy(running = true) }
        val now = parts
        job = scope.launch { goThrough(id, now, again) }
    }

    private suspend fun goThrough(id: String, now: List<Part>, again: Boolean) = coroutineScope {
        val waiting = MutableStateFlow(now.size)
        val shown = launch {
            combine(now.map { it.library.state }) { it.toList() }
                .combine(waiting) { found, left -> found to left }
                .conflate()
                .combineLatestInto { (found, left) -> joined(id, found, left > 0, maxFiles) }
        }
        now.groupBy { it.album.connectionId }.values
            .map { ofServer ->
                launch {
                    for (part in ofServer) {
                        part.library.open(part.album.connectionId, part.album.root, again)
                        part.library.state.first { it?.running != true }
                        waiting.update { it - 1 }
                    }
                }
            }
            .forEach { it.join() }
        // What is changed or read again later is still shown.
        shown.join()
    }

    private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.combineLatestInto(join: (T) -> RemoteLibraryState) =
        kotlinx.coroutines.flow.flow { collect { emit(join(it)) } }.flowOn(Dispatchers.Default).collect { mutableState.value = it }

    /** What was found stays, for coming back to it. */
    @Synchronized
    fun stop() {
        job?.cancel()
        parts.forEach { it.library.stop() }
        mutableState.update { it?.copy(running = false) }
    }

    @Synchronized
    fun forget() {
        job?.cancel()
        parts.forEach { it.library.forget() }
        parts = emptyList()
        id = null
        mutableState.value = null
    }

    /** Reads [paths] again after something changed in them. */
    @Synchronized
    fun refresh(connectionId: String, paths: Collection<RemotePath>) =
        parts.forEach { if (it.album.connectionId == connectionId) it.library.refresh(connectionId, paths) }

    private companion object {
        /** With many albums each one still shows something. */
        const val MinFiles = 5_000
    }
}

/** What was found in several albums as if it were one. */
internal fun joined(id: String, found: List<RemoteLibraryState?>, waiting: Boolean, maxFiles: Int): RemoteLibraryState {
    val known = found.filterNotNull()
    val media = ArrayList<RemoteMediaRef>(minOf(maxFiles, known.sumOf { it.media.size }))
    // One album can be inside another, and its photos are in both.
    val nested =
        known.any { one -> known.any { it !== one && it.connectionId == one.connectionId && it.root.contains(one.root) } }
    val seen = HashSet<Pair<String, RemotePath>>()
    var tooMany = false
    for (state in known) for (ref in state.media) {
        if (media.size >= maxFiles) tooMany = true
        else if (!nested || seen.add(ref.connectionId to ref.path)) media += ref
    }
    val running = waiting || known.any { it.running }
    return RemoteLibraryState(
        connectionId = id,
        root = RemotePath.Root,
        media = media,
        folders = known.sumOf { it.folders },
        checking = known.sumOf { it.checking },
        listed = !waiting && known.all { it.listed },
        running = running,
        complete = !running && known.isNotEmpty() && known.all { it.complete },
        // While others still go on, one that does not answer is no news yet.
        problem = if (running) null else known.firstNotNullOfOrNull { it.problem },
        leftOut = known.flatMap { it.leftOut },
        full = tooMany || known.any { it.full },
        generation = known.sumOf { it.generation },
        updatedAtMillis = known.filter { it.updatedAtMillis > 0 }.minOfOrNull { it.updatedAtMillis } ?: 0,
    )
}
