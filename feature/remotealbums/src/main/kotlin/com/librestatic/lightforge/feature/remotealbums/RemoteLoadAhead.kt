package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class RemoteLoadAheadState(
    val connectionId: String,
    val folder: RemotePath,
    val done: Int = 0,
    /** Grows while deeper folders are being read. */
    val total: Int = 0,
    val status: Status = Status.Running,
    internal val run: Int = 0,
) {
    enum class Status {
        Running,
        Done,
        /** This visit alone would fill the space for thumbnails; going on would throw away its own work. It waits for more. */
        Full,
        /** The network changed to one where this is off, the storage is full, or the server does not let us in. */
        Paused,
    }
}

/** Thumbnails that were asked for and are not all there yet: of a folder and [levels] of it, or of the [whole] album in "All files". */
internal data class RemoteAhead(
    val connectionId: String,
    val root: RemotePath,
    val levels: Int,
    val sort: RemoteMediaSort = RemoteMediaSort.Newest,
    val whole: Boolean = false,
) {
    fun isSame(other: RemoteAhead) = connectionId == other.connectionId && root == other.root && whole == other.whole

    /** Whether doing this one does [other] too. */
    fun covers(other: RemoteAhead): Boolean {
        if (connectionId != other.connectionId || !root.contains(other.root)) return false
        if (levels == RemoteAlbumSettings.NoLevelLimit) return true
        return other.levels != RemoteAlbumSettings.NoLevelLimit && other.root.segments.size - root.segments.size + other.levels <= levels
    }
}

/**
 * Saves the thumbnails of the folders that the person opened and of the ones below them, level by level. The last one
 * goes first, and the ones before go on after it, also when no folder is open any more: only finishing it, the settings
 * or the album going away ends it. What was already saved is only checked. A server that stops answering is waited for,
 * and a photo that cannot be read again and again is left for the end. Without room it all waits until there is some.
 */
class RemoteLoadAhead(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val folders: RemoteFolders,
    private val thumbnails: RemoteThumbnails,
    /** On the network of the moment. */
    private val allowed: (connectionId: String) -> Boolean,
    private val effort: (RemoteMediaRef) -> RemoteThumbnailEffort = { RemoteThumbnailEffort(embedded = true, full = true) },
    /** How many files at once at the most, where the server takes them over one connection. */
    private val workers: Int = 2,
    /** How many of them may work now. It changes with the heat and the battery of the phone. */
    private val pace: StateFlow<Int> = MutableStateFlow(Int.MAX_VALUE),
    private val cache: RemoteCache = RemoteCache(null),
    /** Where it ends when the person sets no limit, the same as "All files". */
    private val limits: RemoteLibrary.Limits = RemoteLibrary.Limits(),
    /** Whether the person wants this at all for a folder of a server: it is in an album, and not turned off. */
    private val wanted: (connectionId: String, folder: RemotePath) -> Boolean = { _, _ -> true },
    /** How many levels the person wants now. */
    private val levels: (connectionId: String) -> Int = { RemoteAlbumSettings.NoLevelLimit },
    /** While it is true, the person is opening or playing something and it goes before. */
    private val busy: StateFlow<Boolean> = MutableStateFlow(false),
    /** Remembers what is left for the next time that the app is opened. */
    private val pendingFile: File? = null,
) {
    private val mutableState = MutableStateFlow<RemoteLoadAheadState?>(null)
    val state: StateFlow<RemoteLoadAheadState?> = mutableState.asStateFlow()

    /** The first one is under way or about to be. */
    private val pending = MutableStateFlow<List<RemoteAhead>>(emptyList())

    private class Open(val work: RemoteAhead, val plan: RemoteAheadPlan)

    /** The files of what is on screen, in its order: of the album in "All files", or of a folder that may still be arriving. */
    private var open: Open? = null

    @Volatile private var view: RemoteInView? = null

    /** What waits for room since the limit was reached with [written] bytes. What the person opens after that is tried again. */
    private data class Full(val limitBytes: Long, val written: Long, val works: Set<RemoteAhead>)

    private val full = MutableStateFlow<Full?>(null)

    /** How far each one got, so that going back to it does not begin to count again. */
    private val reached = HashMap<RemoteAhead, RemoteLoadAheadState>()
    private val written = AtomicLong()
    private var job: Job? = null
    private var runs = 0

    /** What [job] does, and how many levels of it. */
    private var running: Pair<RemoteAhead, Int>? = null

    /**
     * With [RemoteAlbumSettings.NoLevelLimit] it goes on until the last folder. In the order of the screen, [sort],
     * both ends of a folder go first: see [endsFirst].
     */
    fun enter(
        connectionId: String, folder: RemotePath, levels: Int, sort: RemoteMediaSort = RemoteMediaSort.Newest,
        /** What is in it, where that is already known. */
        media: List<RemoteMediaRef>? = null,
    ) = first(RemoteAhead(connectionId, folder, levels, sort), media)

    /** The same for a folder that is still being read, with what came until now. It ends with [enter] or [notArriving]. */
    fun arriving(connectionId: String, folder: RemotePath, levels: Int, sort: RemoteMediaSort, media: List<RemoteMediaRef>) =
        first(RemoteAhead(connectionId, folder, levels, sort), media, arriving = true)

    /** The folder could not be read to its end. What came of it is done, and then it is read again. */
    @Synchronized
    fun notArriving(connectionId: String, folder: RemotePath) {
        val now = open?.takeIf { it.work.connectionId == connectionId && it.work.root == folder && it.plan.arriving } ?: return
        now.plan.replace(now.plan.media, arriving = false)
    }

    /** What is in front of the person: the work goes on around it. */
    fun look(now: RemoteInView) {
        if (now.visible.isNotEmpty()) view = now
    }

    /** The same for "All files" of [root], where [media] are all of them in the order of the screen. */
    fun enterAll(connectionId: String, root: RemotePath, media: List<RemoteMediaRef>) =
        first(RemoteAhead(connectionId, root, RemoteAlbumSettings.NoLevelLimit, whole = true), media)

    @Synchronized
    private fun first(work: RemoteAhead, media: List<RemoteMediaRef>?, arriving: Boolean = false) {
        if (!wanted(work.connectionId, work.root)) {
            if (job?.isActive != true) mutableState.value = null
            return
        }
        val now = open?.takeIf { it.work == work }?.plan
        if (job?.isActive == true && running?.first == work) {
            when {
                now == null -> if (media == null) return
                // The same folder, with more in it or none of it new.
                !now.finished -> {
                    if (media != null && (now.media !== media || now.arriving != arriving)) now.replace(media, arriving)
                    else if (media == null && now.arriving) now.replace(now.media, arriving = false)
                    return
                }
                media == null || now.media === media -> return
            }
        }
        // The person opened something: they may see it even if it takes the place of what was saved before.
        written.set(0)
        open = media?.let { Open(work, RemoteAheadPlan(it, if (work.whole) Int.MAX_VALUE else limits.files, arriving)) }
        val before = pending.value.filterNot { it.isSame(work) || work.covers(it) }
        reached.keys.retainAll(before.toSet() + work)
        full.update { now -> now?.copy(works = now.works intersect before.toSet() - work) }
        keep(listOf(work) + before.take(MaxPending - 1))
        restart()
    }

    /** What was left the last time that the app was open. Reads the disk. */
    fun resume() {
        val (left, waiting) = pendingFile?.let(::read) ?: return
        synchronized(this) {
            if (left.isEmpty()) return
            if (full.value == null) full.value = waiting?.let { it.copy(works = it.works - pending.value.toSet()) }
            pending.update { now -> (now + left.filter { old -> now.none { it.isSame(old) || it.covers(old) } }).take(MaxPending) }
            if (job?.isActive != true) restart()
        }
    }

    /** After the settings, the albums, the network or the room for it changed: what is not wanted any more is forgotten. */
    @Synchronized
    fun changed() {
        val left = pending.value.filter { wanted(it.connectionId, it.root) }
        if (left.isEmpty() && pending.value.isEmpty()) return
        val room = hasRoomAgain()
        if (room || left != pending.value) keep(left)
        val next = left.firstOrNull(::canGo)
        if (job?.isActive != true || next != running?.first || next?.let(::levelsOf) != running?.second) restart()
    }

    private fun canGo(work: RemoteAhead) = allowed(work.connectionId) && full.value?.works?.contains(work) != true

    /** With the lock. Whether what waited for room does not have to any more. */
    private fun hasRoomAgain(): Boolean {
        val before = full.value ?: return false
        val limit = cache.limitBytes
        when {
            // What it saved until then stays.
            limit == null || limit > before.limitBytes -> written.set(maxOf(written.get(), before.written))
            // Most of what was saved left.
            (cache.use.value?.total ?: return false) < limit / 2 -> written.set(0)
            else -> return false
        }
        full.value = null
        return true
    }

    /** Forgets everything. */
    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        full.value = null
        keep(emptyList())
        mutableState.value = null
    }

    /** Waits until there is nothing left to do for [folder] itself, or no room for it. */
    suspend fun awaitDone(connectionId: String, folder: RemotePath) {
        combine(pending, full, cache.paused) { all, full, paused ->
            paused || all.none { it.connectionId == connectionId && it.root == folder && !it.whole && full?.works?.contains(it) != true }
        }.first { it }
    }

    private fun levelsOf(work: RemoteAhead): Int {
        val now = levels(work.connectionId)
        return when {
            work.whole || now == RemoteAlbumSettings.NoLevelLimit -> work.levels
            work.levels == RemoteAlbumSettings.NoLevelLimit -> now
            else -> minOf(now, work.levels)
        }
    }

    /** With the lock. */
    private fun restart() {
        job?.cancel()
        job = null
        running = null
        val works = pending.value
        val work = works.firstOrNull(::canGo)?.takeIf { cache.check() }
        if (work == null) {
            val first = works.firstOrNull { full.value?.works?.contains(it) != true }
            // Everything waits for room: what was last said about it still holds.
            if (first == null && works.isNotEmpty() && mutableState.value?.status != RemoteLoadAheadState.Status.Running) return
            mutableState.value = first?.let { reached[it]?.copy(status = RemoteLoadAheadState.Status.Paused) }
            return
        }
        running = work to levelsOf(work)
        val run = RemoteLoadAheadState(work.connectionId, work.root, reached[work]?.done ?: 0, reached[work]?.total ?: 0, run = ++runs)
        val from = Counted(run)
        mutableState.value = run
        val plan = open?.takeIf { it.work == work }?.plan?.also(RemoteAheadPlan::again)
        job =
            scope.launch(io) {
                var refused = false
                val status =
                    try {
                        val status = plan?.let { saveAll(from, it) }
                        plan?.finished = true
                        status ?: if (work.whole && plan != null) RemoteLoadAheadState.Status.Done else run(from, levelsOf(work), work.sort, saved = plan)
                    } catch (_: IOException) {
                        refused = true
                        RemoteLoadAheadState.Status.Paused
                    }
                if (isActive) ended(work, run, status, refused)
            }
    }

    @Synchronized
    private fun ended(work: RemoteAhead, run: RemoteLoadAheadState, status: RemoteLoadAheadState.Status, refused: Boolean) {
        if (mutableState.value?.run != run.run) return
        mutableState.update { it?.copy(status = status) }
        when (status) {
            // It goes on when something changes; a server that does not let us in, when the person opens it again.
            RemoteLoadAheadState.Status.Paused -> if (refused) keep(pending.value.filterNot { it.connectionId == work.connectionId })
            // The rest would throw away what was just saved, so all of it waits.
            RemoteLoadAheadState.Status.Full -> {
                full.value = Full(cache.limitBytes ?: 0, written.get(), pending.value.toSet())
                keep(pending.value)
                // It may have changed since.
                if (hasRoomAgain()) keep(pending.value)
            }
            else -> keep(pending.value - work)
        }
        reached.keys.retainAll(pending.value.toSet())
        if (pending.value.any(::canGo)) restart()
    }

    /** With the lock. */
    private fun keep(works: List<RemoteAhead>) {
        pending.value = works
        val file = pendingFile ?: return
        scope.launch(io) { synchronized(file) { write(file, pending.value, full.value) } }
    }

    private fun write(file: File, works: List<RemoteAhead>, full: Full?) {
        try {
            if (works.isEmpty()) {
                file.delete()
                return
            }
            file.parentFile!!.mkdirs()
            val next = File(file.parentFile, "${file.name}.new")
            DataOutputStream(next.outputStream().buffered()).use { output ->
                output.writeInt(Version)
                output.writeInt(works.size)
                works.forEach {
                    output.writeUTF(it.connectionId)
                    output.writeUTF(it.root.toString())
                    output.writeInt(it.levels)
                    output.writeUTF(it.sort.name)
                    output.writeBoolean(it.whole)
                    output.writeBoolean(full != null && it in full.works)
                }
                output.writeLong(full?.limitBytes ?: 0)
                output.writeLong(full?.written ?: 0)
            }
            next.renameTo(file)
        } catch (_: IOException) {
            // Without room for it, it only goes on while the app is open.
        }
    }

    private fun read(file: File): Pair<List<RemoteAhead>, Full?>? =
        try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != Version) return null
                val waiting = HashSet<RemoteAhead>()
                val works = List(input.readInt().coerceIn(0, MaxPending)) {
                    val connectionId = input.readUTF()
                    val root = RemotePath.parse(input.readUTF())
                    val levels = input.readInt()
                    val sort = input.readUTF()
                    RemoteAhead(connectionId, root, levels, RemoteMediaSort.entries.firstOrNull { it.name == sort } ?: RemoteMediaSort.Newest, input.readBoolean())
                        .also { if (input.readBoolean()) waiting += it }
                }
                works to Full(input.readLong(), input.readLong(), waiting).takeIf { waiting.isNotEmpty() }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    /** One run, and what it counted. While it checks what was done before, the screen keeps the numbers of then. */
    private class Counted(val run: RemoteLoadAheadState) {
        val connectionId = run.connectionId
        var done = 0
        var total = 0
    }

    /** Ignores what a replaced run still reports. */
    private fun count(run: Counted, done: Int = 0, total: Int = 0) {
        synchronized(this) {
            run.done += done
            run.total += total
            val now = mutableState.value?.takeIf { it.run == run.run.run } ?: return
            val next = now.copy(done = maxOf(run.done, run.run.done), total = maxOf(run.total, run.run.total))
            mutableState.value = next
            pending.value.firstOrNull { it.connectionId == next.connectionId && it.root == next.folder }?.let { reached[it] = next }
        }
    }

    private fun budget() = cache.limitBytes?.let { it * 8 / 10 } ?: Long.MAX_VALUE

    /** [saved] is what was already done of the first folder. */
    private suspend fun run(run: Counted, levels: Int, sort: RemoteMediaSort, saved: RemoteAheadPlan?): RemoteLoadAheadState.Status {
        val connectionId = run.connectionId
        var level = listOf(run.run.folder)
        val marks = HashMap<RemotePath, RemoteFolderMark>()
        var files = 0
        var read = 0
        for (depth in 0 until if (levels == RemoteAlbumSettings.NoLevelLimit) Int.MAX_VALUE else levels) {
            val next = mutableListOf<RemotePath>()
            val left = ArrayDeque(level)
            val cut = HashSet<RemotePath>()
            while (left.isNotEmpty()) {
                val path = left.removeFirst()
                if (read >= limits.folders || files >= limits.files) return RemoteLoadAheadState.Status.Done
                goesFirst()
                if (!allowed(connectionId)) return RemoteLoadAheadState.Status.Paused
                if (!wanted(connectionId, path)) continue
                val folder =
                    try {
                        // One that did not change since is not listed again.
                        val listed = folders.insisting(connectionId, RemoteTask(RemoteActivity.Thumbnails, path)) { folders.load(connectionId, path, FreshMillis, full = false) }
                        // The folder on screen is looked at by the screen.
                        if (saved != null && path == run.run.folder) listed else looked(connectionId, path, listed)
                    } catch (error: RemoteStorageException) {
                        // One folder without permission does not stop the others.
                        if (error.failure in RefusedByServer) throw error
                        if (error.isLost && cut.add(path)) left += path
                        continue
                    }
                read++
                if (folder.mark.repeatsAbove(path, marks)) continue
                marks[path] = folder.mark
                if (path.segments.size < limits.depth) next += folder.folders.map { path.child(it.name) }
                if (saved != null && path == run.run.folder) {
                    files += endsFirst(folder.media.size, limits.files).sumOf(IntRange::count)
                    if (saved.media.size >= folder.media.size) continue
                    // It had stopped arriving.
                    saved.replace(folders.inOrder(folder.media, sort), arriving = false)
                    val status = saveAll(run, saved)
                    if (status != null) return status
                    continue
                }
                val plan = RemoteAheadPlan(folders.inOrder(folder.media, sort), limits.files - files)
                files += endsFirst(folder.media.size, limits.files - files).sumOf(IntRange::count)
                val status = saveAll(run, plan)
                if (status != null) return status
            }
            if (next.isEmpty()) break
            level = next.take(MaxFoldersPerLevel)
        }
        return RemoteLoadAheadState.Status.Done
    }

    /**
     * [folder] once the contents of its files say what they are, so that each one gets the thumbnail of what it
     * is: also the ones without an ending, or with the one of something else. Each file is looked at once.
     */
    private suspend fun looked(connectionId: String, path: RemotePath, folder: RemoteFolder): RemoteFolder {
        var current = folder
        for (group in folder.unchecked.chunked(ChecksAtOnce)) {
            goesFirst()
            if (!allowed(connectionId)) break
            current = folders.insisting(connectionId, RemoteTask(RemoteActivity.Details, path)) { folders.checkTypes(connectionId, path, current, group) {} }
        }
        return current
    }

    /** Waits while the app is not in use or the person is opening or playing something. */
    private suspend fun goesFirst() {
        while (true) {
            folders.awaitInUse()
            if (!busy.value) return
            busy.first { !it }
        }
    }

    /** Null when everything was tried and the run can go on. */
    private suspend fun saveAll(run: Counted, plan: RemoteAheadPlan): RemoteLoadAheadState.Status? {
        val later = ArrayDeque<RemoteMediaRef>()
        val stop = MutableStateFlow<RemoteLoadAheadState.Status?>(null)
        val bytes = MutableStateFlow(0L)
        // Nothing is left for the ones that wait for the phone to cool down.
        val over = MutableStateFlow(false)
        if (plan.media.isEmpty() && !plan.arriving) return null
        // Asking connects, which is not done only to see that everything is there.
        val some = allowed(run.connectionId) && (plan.arriving || plan.media.any { !thumbnails.store.has(it) })
        val atOnce = if (some) folders.insisting(run.connectionId, RemoteTask(RemoteActivity.Thumbnails, run.run.folder)) { folders.atOnce(run.connectionId, workers) } else 1
        coroutineScope {
            repeat(atOnce) { number ->
                launch {
                    while (isActive && stop.value == null) {
                        goesFirst()
                        if (number >= minOf(pace.value, folders.atOnceNow(run.connectionId, atOnce))) {
                            // What the person chose is looked at again now and then: nothing tells of it.
                            withTimeoutOrNull(LookMillis) {
                                combine(pace, over, stop) { now, over, stopped -> number < minOf(now, folders.atOnceNow(run.connectionId, atOnce)) || over || stopped != null }
                                    .first { it }
                            }
                            if (over.value) break
                            continue
                        }
                        val version = plan.version.value
                        val new = plan.next(view)
                        plan.more().let { if (it > 0) count(run, total = it) }
                        val ref =
                            new ?: synchronized(later) { later.removeFirstOrNull() }
                                ?: if (plan.arriving || plan.version.value != version) {
                                    combine(plan.version, stop) { now, stopped -> now != version || stopped != null }.first { it }
                                    continue
                                } else {
                                    over.value = true
                                    break
                                }
                        if (thumbnails.store.has(ref)) {
                            count(run, done = 1)
                            continue
                        }
                        if (!allowed(run.connectionId) || !cache.check()) {
                            stop.value = RemoteLoadAheadState.Status.Paused
                            break
                        }
                        // Many small files wait for answers together; large ones only take the network from each other.
                        val effort = effort(ref)
                        // Of the photos of a camera, most of the time only the beginning is read.
                        val likely = if (effort.embedded && ref.mimeType == "image/jpeg" && ref.size > RemoteThumbnails.WholeBytes) ref.size / 8 else ref.size
                        val weight = likely.coerceIn(0, MaxBytesAtOnce)
                        while (true) {
                            val now = bytes.first { it == 0L || it + weight <= MaxBytesAtOnce }
                            if (bytes.compareAndSet(now, now + weight)) break
                        }
                        val saved =
                            try {
                                folders.insisting(run.connectionId, RemoteTask(RemoteActivity.Thumbnails, run.run.folder)) { thumbnails.obtain(ref, needFull = false, effort, RemoteTurn.Last) }
                            } catch (error: IOException) {
                                val remote = error as? RemoteStorageException
                                if (remote?.failure in RefusedByServer) throw error
                                if (remote?.isLost == true && new != null) {
                                    synchronized(later) { later += ref }
                                    continue
                                }
                                null
                            } finally {
                                bytes.update { it - weight }
                            }
                        count(run, done = 1)
                        if (written.addAndGet((saved?.image?.size ?: 0).toLong()) > budget()) {
                            stop.value = RemoteLoadAheadState.Status.Full
                        }
                    }
                }
            }
        }
        return stop.value
    }

    internal companion object {
        /** How many of each end of a folder go before the rest: where the person starts, and where a jump leads. */
        const val Ends = 1_000

        /**
         * The places of [size] files in the order they are saved: the first [Ends], the last ones, and then the rest, up
         * to [room] in all. Of a folder too large to be saved whole, only the first ones.
         */
        fun endsFirst(size: Int, room: Int = Int.MAX_VALUE): List<IntRange> {
            val first = minOf(size, Ends)
            val last = maxOf(first, size - Ends)
            val turns = if (size > RemoteBrowser.MaxItems) listOf(0 until first) else listOf(0 until first, last until size, first until last)
            var left = room
            return turns.mapNotNull { turn ->
                val count = minOf(turn.count(), left)
                left -= count
                if (count <= 0) null else turn.first until turn.first + count
            }
        }

        /** How long a worker that may not go waits before it looks again. */
        const val LookMillis = 500L

        /** Of three large photos: enough for one to be opened while the others come. */
        const val MaxBytesAtOnce = 12L * 1024 * 1024

        /** A folder read this recently is not asked for again. */
        const val FreshMillis = 10 * 60 * 1000L
        const val MaxFoldersPerLevel = 1_000
        const val ChecksAtOnce = 20

        /** Of many folders opened one after another, the last ones. */
        const val MaxPending = 20
        private const val Version = 2
    }
}
