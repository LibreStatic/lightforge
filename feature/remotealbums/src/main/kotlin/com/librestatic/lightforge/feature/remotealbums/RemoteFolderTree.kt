package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** One line of the list of folders. [canExpand] also while it is not known what the folder holds. */
data class RemoteTreeRow(
    val path: RemotePath,
    val depth: Int,
    val link: Boolean = false,
    val expanded: Boolean = false,
    val canExpand: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false,
    /** Null while nobody read it, which only happens once it is opened. */
    val facts: RemoteFolderFacts? = null,
)

/** The folders of one album, from its own folder down, and which of them show what they hold. */
data class RemoteTreeState(
    val connectionId: String,
    val root: RemotePath,
    /** The open folder. */
    val selected: RemotePath,
    val known: Map<RemotePath, Names> = emptyMap(),
    val expanded: Set<RemotePath> = emptySet(),
    val loading: Set<RemotePath> = emptySet(),
    val failed: Set<RemotePath> = emptySet(),
    /** Left out because nothing is in them, by the folder that holds them; never the way to the open one. */
    val empty: Map<RemotePath, Set<String>> = emptyMap(),
) {
    data class Names(val folders: List<String>, val links: List<String>, val facts: RemoteFolderFacts? = null)

    val rows: List<RemoteTreeRow> by lazy {
        buildList {
            fun add(path: RemotePath, depth: Int) {
                val names = known[path]
                val expanded = path in expanded
                val out = empty[path].orEmpty()
                val inside = names?.folders.orEmpty().map(path::child).filter { it.name !in out || it.contains(selected) }
                add(
                    RemoteTreeRow(
                        path = path,
                        depth = depth,
                        expanded = expanded && names != null,
                        canExpand = names == null || inside.isNotEmpty() || names.links.isNotEmpty(),
                        loading = names == null && path in loading,
                        failed = names == null && path in failed,
                        facts = names?.facts,
                    )
                )
                if (!expanded || names == null) return
                inside.forEach { add(it, depth + 1) }
                names.links.forEach { add(RemoteTreeRow(path.child(it), depth + 1, link = true)) }
            }
            add(root, 0)
        }
    }

    /** Whether going to [path] would go through a link, which can lead out of the album. */
    fun throughLink(path: RemotePath): Boolean =
        root.downTo(path).drop(1).any { it.name in known[it.parent]?.links.orEmpty() }

    /** Whether the folder that holds [path] says that it is one of its folders, and not a link or something else. */
    internal fun lists(path: RemotePath) =
        path == root || root.contains(path) && path.name in known[path.parent]?.folders.orEmpty()
}

/** This folder and the ones on the way to [path], which is inside it. */
internal fun RemotePath.downTo(path: RemotePath): List<RemotePath> =
    if (!contains(path)) emptyList() else (segments.size..path.segments.size).map { RemotePath(path.segments.take(it)) }

/**
 * Keeps the list of folders while the person goes from one to another. It only reads folders that were expanded,
 * by their listings inside the album: never above its folder nor through a link. Call it from one thread.
 */
class RemoteFolderTree(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val folders: RemoteFolders,
) {
    private val mutableState = MutableStateFlow<RemoteTreeState?>(null)

    /** Null while no album is open. */
    val state: StateFlow<RemoteTreeState?> = mutableState.asStateFlow()

    private val jobs = mutableSetOf<Job>()
    private var turn = 0

    /** The photos on screen are first: most servers do few things at once. */
    private val atOnce = Semaphore(2)

    /** Whether the open folder is read by its screen, which tells what it holds with [know]. */
    private var openIsRead = true

    /**
     * [path] is open now. What was expanded stays so, and the way to it is expanded too. With [listed] its screen reads
     * its list; the ones that show all the files or folders below it do not, and the list is read here.
     */
    fun enter(connectionId: String, root: RemotePath, path: RemotePath, listed: Boolean = true) {
        openIsRead = listed
        val before = mutableState.value?.takeIf { it.connectionId == connectionId && it.root == root }
        if (before == null) clear()
        if (before?.selected != path) {
            val state = before ?: RemoteTreeState(connectionId, root, path)
            mutableState.value = state.copy(selected = path, expanded = state.expanded + root.downTo(path))
        }
        fill()
    }

    /** What a folder holds, read by someone else. */
    fun know(connectionId: String, path: RemotePath, content: RemoteFolder) {
        val state = mutableState.value ?: return
        if (state.connectionId != connectionId || !state.root.contains(path)) return
        val names = RemoteTreeState.Names(content.folders.map { it.name }, content.links.map { it.name }, content.facts())
        if (state.known[path] == names) return
        mutableState.value = state.copy(known = state.known + (path to names), failed = state.failed - path)
        fill()
    }

    /** Shows or hides what [path] holds, without opening it. One that failed is tried again. */
    fun toggle(path: RemotePath) {
        val state = mutableState.value ?: return
        mutableState.value =
            if (path in state.expanded && path !in state.failed) state.copy(expanded = state.expanded - path)
            else state.copy(expanded = state.expanded + path, failed = state.failed - path)
        fill()
    }

    /** Asks the server again for everything that is expanded; the open folder is read by its screen. */
    fun refresh() {
        val state = mutableState.value ?: return
        mutableState.value = state.copy(known = state.known.filterKeys { it in state.expanded }, failed = emptySet())
        state.known.keys.filter { it in state.expanded && !state.readElsewhere(it) }.forEach { read(it, maxAgeMillis = 0) }
        fill()
    }

    /** Something was added, renamed or deleted in [paths]. */
    fun changed(connectionId: String, paths: List<RemotePath>) {
        val state = mutableState.value?.takeIf { it.connectionId == connectionId } ?: return
        val (shown, other) = paths.filter { !state.readElsewhere(it) && it in state.known }.partition { it in state.expanded }
        mutableState.value = state.copy(known = state.known - other.toSet())
        shown.forEach { read(it, maxAgeMillis = 0) }
    }

    /** Which folders are shown is decided in another way now. The next [enter] reads them again. */
    fun forgetNames() {
        stop()
        mutableState.update { it?.copy(known = emptyMap(), loading = emptySet(), failed = emptySet()) }
    }

    fun clear() {
        stop()
        mutableState.value = null
    }

    private fun stop() {
        turn++
        jobs.forEach(Job::cancel)
        jobs.clear()
    }

    private fun RemoteTreeState.readElsewhere(path: RemotePath) = openIsRead && path == selected

    private fun fill() {
        val state = mutableState.value ?: return
        state.expanded
            .filter { it !in state.known && it !in state.failed && !state.readElsewhere(it) && state.lists(it) }
            .forEach { read(it, ListedAgeMillis) }
    }

    private fun read(path: RemotePath, maxAgeMillis: Long) {
        val state = mutableState.value ?: return
        if (path in state.loading) return
        mutableState.value = state.copy(loading = state.loading + path)
        val mine = turn
        fun ifMine(next: () -> Unit) {
            if (mine == turn) next()
        }
        val job =
            scope.launch {
                try {
                    atOnce.withPermit {
                        if (path !in state.known) {
                            withContext(io) { folders.saved(state.connectionId, path) }?.let { ifMine { know(state.connectionId, path, it) } }
                        }
                        val read = withContext(io) { folders.load(state.connectionId, path, maxAgeMillis, first = true) }
                        ifMine { know(state.connectionId, path, read) }
                    }
                } catch (_: IOException) {
                    ifMine { mutableState.update { it?.copy(failed = it.failed + path) } }
                } finally {
                    ifMine { mutableState.update { it?.copy(loading = it.loading - path) } }
                }
            }
        jobs += job
        job.invokeOnCompletion { scope.launch { jobs -= job } }
    }

    private companion object {
        /** The same listing serves for the photo of the folder and for the list. */
        const val ListedAgeMillis = 10 * 60 * 1000L
    }
}
