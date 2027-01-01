package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** A folder whose photos are not all in "All files", and why. */
data class RemoteLeftOut(val path: RemotePath, val reason: Reason) {
    enum class Reason {
        /** Holds more than is read at once; its first files are shown. */
        TooManyFiles,
        NotAllowed,
        Failed,
        /** Belongs to the system of the server. */
        System,
        /** Leads to another place of the server, which may be outside the album. */
        Link,
    }
}

/** Every photo and video found so far in one folder of a server and in the ones below it. */
data class RemoteLibraryState(
    val connectionId: String,
    /** The folder of the album. Nothing outside it is read or shown. */
    val root: RemotePath,
    /** In no particular order. */
    val media: List<RemoteMediaRef> = emptyList(),
    /** Folders read in this search. */
    val folders: Int = 0,
    /** Files whose contents still have to be looked at. */
    val checking: Int = 0,
    /** Every folder was read; only the contents of files are left to look at. */
    val listed: Boolean = false,
    val running: Boolean = true,
    /** The whole album was gone through. */
    val complete: Boolean = false,
    val problem: RemoteProblem? = null,
    val leftOut: List<RemoteLeftOut> = emptyList(),
    /** There is more in the album than can be shown at once. */
    val full: Boolean = false,
    /** Grows with every answer of the server after a failure, so that missing pictures are asked for again. */
    val generation: Int = 0,
    /** When the server said what is shown: the oldest of the answers. 0 while nothing is known. */
    val updatedAtMillis: Long = 0,
    /** What this search brought that was not there before it. */
    val news: RemoteNews? = null,
)

/**
 * Goes through the folder of an album and all the ones below it, showing first what is saved and then what the
 * server answers. The person chose that folder and no other: nothing above or beside it is ever asked for, not
 * even to know whether the server answers, and links are not followed because they can lead out of it.
 *
 * One album at a time, and only while its photos are on screen: what was read stays saved for the next time.
 */
class RemoteLibrary(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val folders: RemoteFolders,
    private val sessions: RemoteSessions,
    /** Whether files with an everyday name may be opened too, to see that they are what they say. */
    private val mayCheckAll: (connectionId: String) -> Boolean,
    private val limits: Limits = Limits(),
) {
    class Limits(
        val files: Int = 100_000,
        val folders: Int = 30_000,
        val depth: Int = 40,
        val retryMillis: Long = 5_500,
        /** How long the server may be away before the person is told of something that they did not ask for just now. */
        val quietMillis: Long = 60_000,
        val publishMillis: Long = 700,
    )

    private val mutableState = MutableStateFlow<RemoteLibraryState?>(null)
    val state: StateFlow<RemoteLibraryState?> = mutableState.asStateFlow()
    private var search: Search? = null

    /** Goes on with what is already there; with [again] everything is asked for once more. */
    @Synchronized
    fun open(connectionId: String, root: RemotePath, again: Boolean = false) {
        val current = search?.takeIf { it.connectionId == connectionId && it.root == root }
        if (current != null && !again) {
            if (current.job?.isActive == true) return
            val shown = mutableState.value
            if (shown?.complete == true && current.fresh) return
        }
        search?.job?.cancel()
        val next = Search(connectionId, root, current, maxAgeMillis = if (again) 0 else FreshMillis, again)
        search = next
        next.start()
    }

    /** What was found stays, for coming back to it. */
    @Synchronized
    fun stop() {
        search?.job?.cancel()
        mutableState.update { it?.copy(running = false) }
    }

    @Synchronized
    fun forget(connectionId: String? = null) {
        if (connectionId != null && search?.connectionId != connectionId) return
        search?.job?.cancel()
        search = null
        mutableState.value = null
    }

    /** Reads [paths] again after something changed in them. */
    fun refresh(connectionId: String, paths: Collection<RemotePath>) {
        val current = synchronized(this) { search }?.takeIf { it.connectionId == connectionId } ?: return
        scope.launch(io) { current.reload(paths) }
    }

    private class Pending(val path: RemotePath, val attempts: Int = 0, val read: RemoteFolder? = null)

    private class Check(val path: RemotePath, val items: List<RemoteItem>, val attempts: Int = 0)

    private inner class Search(
        val connectionId: String,
        val root: RemotePath,
        previous: Search?,
        private var maxAgeMillis: Long,
        /** The person asked for it, and wants to know also when there is nothing new. */
        private val again: Boolean,
    ) {
        /** The person is in front of it and waits: there is nothing to see yet, or they asked for it again. */
        private val awaited = again || previous == null || previous.found.isEmpty()

        /** Since when nothing gets through; 0 while it does. */
        @Volatile private var goneSince = 0L
        /** The server answered something since the search began. */
        @Volatile private var reached = false
        /** Whether to compare everything. */
        private var whole = again
        var job: Job? = null
        private val lock = Any()
        private val found = LinkedHashMap<RemotePath, List<RemoteMediaRef>>()
        private val visited = HashSet<RemotePath>()
        private val marks = HashMap<RemotePath, RemoteFolderMark>()
        private val leftOut = LinkedHashMap<RemotePath, RemoteLeftOut>()
        private val queue = ArrayDeque<Pending>()
        private val doubtful = ArrayDeque<Check>()
        private val usual = ArrayDeque<Check>()
        private var files = 0
        private var reading = 0
        private var checking = 0
        private var full = false
        private var asked = false
        private var dirty = false
        private var generation = 0
        @Volatile private var failing = false
        /** The folders inside each one, from every listing seen. */
        private val names = HashMap<RemotePath, Set<String>>()
        private var oldest = Long.MAX_VALUE
        private var news: RemoteNews? = null
        @Volatile private var updatedAt = 0L
        val fresh: Boolean
            get() = System.currentTimeMillis() - updatedAt in 0 until RefreshAfterMillis

        init {
            previous?.let {
                synchronized(it.lock) {
                    found += it.found
                    names += it.names
                }
                updatedAt = it.updatedAt
            }
            files = found.values.sumOf { it.size }
        }

        fun start() {
            val shown = mutableState.value?.takeIf { it.connectionId == connectionId && it.root == root }
            generation = (shown?.generation ?: 0) + 1
            mutableState.value =
                RemoteLibraryState(connectionId, root, shown?.media.orEmpty(), generation = generation, updatedAtMillis = updatedAt)
            job =
                scope.launch(io) {
                    if (found.isEmpty()) showSaved()
                    val known = synchronized(lock) { RemoteKnown(found.toMap(), names.toMap()) }
                    while (true) {
                        val error =
                            try {
                                goThrough()
                                finished(known)
                                null
                            } catch (error: RemoteStorageException) {
                                error
                            }
                        currentCoroutineContext().ensureActive()
                        if (error?.isLost != true) {
                            publish(problem = error?.let(RemoteProblem::of), running = false)
                            break
                        }
                        // It goes on by itself when the server is back, and only then takes back what it said.
                        lost()
                        val tell = awaited && !reached || now() - goneSince >= limits.quietMillis
                        if (tell) publish(problem = RemoteProblem.Connection, running = false)
                        delay(limits.retryMillis)
                        folders.awaitAnswer(connectionId, RemoteTask(RemoteActivity.Search, root))
                        synchronized(lock) { beginAgain() }
                    }
                }
        }

        private fun now() = System.nanoTime() / 1_000_000

        private fun lost() {
            if (goneSince == 0L) goneSince = now()
        }

        /** With the lock. What was read a moment ago is not asked for again. */
        private fun beginAgain() {
            generation++
            failing = false
            queue.clear()
            doubtful.clear()
            usual.clear()
            visited.clear()
            marks.clear()
            leftOut.clear()
            checking = 0
            reading = 0
            asked = false
            full = false
            whole = false
            maxAgeMillis = maxOf(maxAgeMillis, FreshMillis)
        }

        private fun finished(known: RemoteKnown) {
            forgetGone()
            synchronized(lock) {
                updatedAt = oldest
                if (!full) news = RemoteNews.of(known, root, found, asked = again)
            }
        }

        fun reload(paths: Collection<RemotePath>) {
            for (path in paths) {
                if (!searched(path)) continue
                try {
                    keep(path, folders.load(connectionId, path, activity = RemoteActivity.Search))
                } catch (error: RemoteStorageException) {
                    if (error.failure == RemoteFailure.NOT_FOUND) synchronized(lock) { found.remove(path) }
                }
            }
            val shown = mutableState.value ?: return
            publish(shown.problem, shown.running, shown.complete)
        }

        /** Whether the search goes through [path]: it is in the album, not left out of it, and not behind a link. */
        private fun searched(path: RemotePath): Boolean =
            root.contains(path) &&
                // The listings already lack what was left out; this path did not come from one.
                !folders.isLeftOut(connectionId, root, path) &&
                (root.segments.size until path.segments.size).none { depth ->
                    val parent = RemotePath(path.segments.take(depth))
                    folders.saved(connectionId, parent)?.links?.any { it.name == path.segments[depth] } == true
                }

        /** What was seen the last time, also without a connection. */
        private suspend fun showSaved() {
            val next = ArrayDeque(listOf(root))
            var folder = 0
            while (next.isNotEmpty() && folder++ < limits.folders && files < limits.files) {
                currentCoroutineContext().ensureActive()
                val path = next.removeFirst()
                val saved = folders.saved(connectionId, path) ?: continue
                if (keep(path, saved)) next += inside(path, saved, report = false)
                if (folder % 200 == 0) publish()
            }
            synchronized(lock) {
                if (oldest != Long.MAX_VALUE) updatedAt = oldest
                // From here on, only what is read or accepted in this search.
                oldest = Long.MAX_VALUE
            }
            if (found.isNotEmpty()) publish()
            synchronized(lock) {
                visited.clear()
                marks.clear()
                full = false
            }
        }

        private suspend fun goThrough() {
            folders.awaitInUse()
            // When it cannot be read there is nothing to go through: no other folder takes its place. The person waits
            // for it only the first time.
            val top = folders.load(connectionId, root, maxAgeMillis, first = awaited && !reached, full = whole, activity = RemoteActivity.Search, onConnected = ::heard)
            synchronized(lock) {
                queue += Pending(root, read = top)
                asked = true
            }
            val together = if (sessions.concurrent(connectionId).also { heard() }) 3 else 1
            coroutineScope {
                val listers = List(together) { launch { listFolders() } }
                val workers = listers + List(together) { launch { checkFiles() } }
                // Without waiting until every file has been looked at, which takes long on a slow server.
                launch {
                    listers.joinAll()
                    forgetGone()
                }
                val reporter =
                    launch {
                        while (isActive) {
                            delay(limits.publishMillis + files / 50)
                            folders.awaitInUse()
                            if (synchronized(lock) { dirty.also { dirty = false } }) publish()
                        }
                    }
                workers.forEach { it.join() }
                reporter.cancel()
            }
        }

        /** Leaves only what is in the folders seen this time. */
        private fun forgetGone() =
            synchronized(lock) {
                if (!full && found.keys.retainAll(visited)) {
                    files = found.values.sumOf { it.size }
                    dirty = true
                }
            }

        private suspend fun listFolders() {
            while (true) {
                folders.awaitInUse()
                currentCoroutineContext().ensureActive()
                val next =
                    synchronized(lock) {
                        if (full) queue.clear()
                        queue.removeFirstOrNull()?.also { reading++ } ?: if (reading == 0) return else null
                    }
                if (next == null) {
                    delay(25)
                    continue
                }
                try {
                    list(next)
                } finally {
                    synchronized(lock) { reading-- }
                }
            }
        }

        private suspend fun list(next: Pending) {
            val path = next.path
            val folder =
                try {
                    next.read ?: folders.load(connectionId, path, maxAgeMillis, full = whole, activity = RemoteActivity.Search, onConnected = ::heard)
                } catch (error: RemoteStorageException) {
                    if (mayTryAgain(error, next.attempts)) {
                        synchronized(lock) { queue.addLast(Pending(path, next.attempts + 1)) }
                        return
                    }
                    val reason =
                        if (error.failure == RemoteFailure.PERMISSION) RemoteLeftOut.Reason.NotAllowed else RemoteLeftOut.Reason.Failed
                    synchronized(lock) {
                        visited += path
                        if (error.failure == RemoteFailure.NOT_FOUND) found.remove(path)
                        else leftOut[path] = RemoteLeftOut(path, reason)
                        dirty = true
                    }
                    return
                }
            answered()
            if (!keep(path, folder)) return
            val inside = inside(path, folder, report = true)
            val all = mayCheckAll(connectionId)
            synchronized(lock) {
                inside.forEach { queue += Pending(it) }
                if (visited.size + queue.size > limits.folders) full = true
                if (folder.truncated) leftOut[path] = RemoteLeftOut(path, RemoteLeftOut.Reason.TooManyFiles)
                val (named, unnamed) = folder.unchecked.partition { RemoteMediaTypes.known(it.name) != null }
                unnamed.chunked(ChecksAtOnce).forEach { doubtful += Check(path, it) }
                checking += unnamed.size
                if (all) {
                    named.chunked(ChecksAtOnce).forEach { usual += Check(path, it) }
                    checking += named.size
                }
            }
        }

        /**
         * True after waiting a moment when the connection failed and it is worth insisting. Ends the search when
         * the server is gone or does not let us in.
         */
        private suspend fun mayTryAgain(error: RemoteStorageException, attempts: Int): Boolean {
            if (error.failure in RefusedByServer) throw error
            if (error.failure !in EndsSearch || error.answered) return false
            failing = true
            if (attempts + 1 < Attempts) {
                delay(limits.retryMillis)
                return true
            }
            // Only this one, or everything? The server says.
            sessions.use(connectionId, ownWork = true, task = RemoteTask(RemoteActivity.Search, root)) { it.stat(root) }
            return false
        }

        /** Something came from the server. */
        private fun heard() {
            reached = true
            goneSince = 0
        }

        private fun answered() {
            if (failing) {
                failing = false
                synchronized(lock) { generation++ }
            }
        }

        /** False when this folder is one of those above it, seen again through a link. */
        private fun keep(path: RemotePath, folder: RemoteFolder): Boolean {
            val mark = folder.mark
            synchronized(lock) {
                visited += path
                if (mark.repeatsAbove(path, marks)) {
                    found.remove(path)?.let { files -= it.size }
                    return false
                }
                marks[path] = mark
                names[path] = folder.folders.mapTo(HashSet()) { it.name }
                oldest = minOf(oldest, folder.readAtMillis)
                files -= found[path]?.size ?: 0
                val room = maxOf(0, limits.files - files)
                if (folder.media.size > room) full = true
                // The folder makes each one when it is asked for, and these are put together many times.
                val media = folder.media.take(room)
                if (media.isEmpty()) found.remove(path) else found[path] = media
                files += media.size
                dirty = true
            }
            return true
        }

        private fun inside(path: RemotePath, folder: RemoteFolder, report: Boolean): List<RemotePath> {
            if (report) {
                synchronized(lock) {
                    folder.links.map { path.child(it.name) }.forEach { leftOut[it] = RemoteLeftOut(it, RemoteLeftOut.Reason.Link) }
                }
            }
            return folder.folders.mapNotNull { item ->
                val child = path.child(item.name)
                val reason =
                    RemoteLeftOut.Reason.System.takeIf { isSystemFolder(path, folder.folders, item.name) }
                        ?: RemoteLeftOut.Reason.Failed.takeIf { child.segments.size > limits.depth }
                if (reason == null) child
                else {
                    if (report) synchronized(lock) { leftOut[child] = RemoteLeftOut(child, reason) }
                    null
                }
            }
        }

        private suspend fun checkFiles() {
            while (true) {
                folders.awaitInUse()
                currentCoroutineContext().ensureActive()
                val next =
                    synchronized(lock) {
                        doubtful.removeFirstOrNull() ?: usual.removeFirstOrNull() ?: if (reading == 0 && queue.isEmpty()) return else null
                    }
                if (next == null) {
                    delay(25)
                    continue
                }
                val job = currentCoroutineContext()[Job]!!
                val types =
                    try {
                        folders.findTypes(connectionId, next.path, next.items) { !job.isActive }.also { heard(); answered() }
                    } catch (error: RemoteStorageException) {
                        if (mayTryAgain(error, next.attempts)) {
                            synchronized(lock) { doubtful.addLast(Check(next.path, next.items, next.attempts + 1)) }
                            continue
                        }
                        // Their names still count; the next search looks at them again.
                        emptyMap()
                    }
                currentCoroutineContext().ensureActive()
                synchronized(lock) {
                    checking = maxOf(0, checking - next.items.size)
                    val before = found[next.path].orEmpty()
                    val room = maxOf(0, limits.files - files + before.size)
                    val after =
                        before.corrected(connectionId, next.path, next.items, types).let {
                            if (it.size > room) it.take(room).also { full = true } else it
                        }
                    if (after !== before) {
                        if (after.isEmpty()) found.remove(next.path) else found[next.path] = after
                        files += after.size - before.size
                    }
                    dirty = true
                }
            }
        }

        private fun publish(
            problem: RemoteProblem? = null,
            running: Boolean = true,
            complete: Boolean = !running && problem == null,
        ) {
            val next =
                synchronized(lock) {
                    RemoteLibraryState(
                        connectionId = connectionId,
                        root = root,
                        media = ArrayList<RemoteMediaRef>(files).apply { found.values.forEach(::addAll) },
                        folders = visited.size,
                        checking = checking,
                        listed = !running || (asked && queue.isEmpty() && reading == 0),
                        running = running,
                        complete = complete,
                        problem = problem,
                        leftOut = leftOut.values.toList(),
                        full = full,
                        generation = generation,
                        updatedAtMillis = updatedAt,
                        news = news,
                    )
                }
            synchronized(this@RemoteLibrary) {
                // A search that was stopped has nothing more to say about being under way.
                if (search === this && (!running || job?.isActive != false)) mutableState.value = next
            }
        }
    }

    private companion object {
        /** A folder read this recently is not asked for again. */
        const val FreshMillis = RefreshAfterMillis
        const val ChecksAtOnce = 40
        const val Attempts = 3
        val EndsSearch = RefusedByServer + RemoteFailure.CONNECTION + RemoteFailure.CANCELLED
    }
}

private val LinuxFolders =
    setOf(
        "bin", "boot", "dev", "etc", "lib", "lib32", "lib64", "libx32", "proc", "run", "sbin", "snap", "sys", "tmp",
        "usr", "var",
    )
private val MacFolders = setOf("Applications", "Library", "System", "bin", "cores", "dev", "etc", "opt", "private", "sbin", "tmp", "usr", "var")

/**
 * Whether [name], one of the [folders] inside [path], belongs to the system of the server: thousands of folders of
 * programs, without a single photo of the user.
 */
internal fun isSystemFolder(path: RemotePath, folders: List<RemoteItem>, name: String): Boolean {
    fun has(vararg expected: String) = expected.all { wanted -> folders.any { it.name == wanted } }
    return when {
        path.segments.isEmpty() && has("etc", "usr") -> name in LinuxFolders
        path.segments.isEmpty() && has("System", "Library") -> name in MacFolders
        // Nextcloud and ownCloud: calendars, contacts and copies of the same files.
        has("files", "principals") -> name != "files"
        else -> false
    }
}

/** Looks at the files of an open folder, a few at a time, and gives the folder corrected after each group. */
internal suspend fun RemoteFolders.checkTypes(
    connectionId: String,
    path: RemotePath,
    folder: RemoteFolder,
    items: List<RemoteItem>,
    onChange: (RemoteFolder) -> Unit,
): RemoteFolder {
    var current = folder
    val job = currentCoroutineContext()[Job]!!
    for (group in items.chunked(20)) {
        currentCoroutineContext().ensureActive()
        current = current.corrected(connectionId, path, group, findTypes(connectionId, path, group) { !job.isActive })
        onChange(current)
    }
    return current
}
