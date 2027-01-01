package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What is in front of the person: the photos and videos on screen, and the ones just above and below. */
data class RemoteInView(
    val visible: List<RemoteMediaRef> = emptyList(),
    /** Half a screen more on each side. */
    val near: List<RemoteMediaRef> = emptyList(),
    /** On screen or a quarter of a screen away. */
    val videos: List<RemoteMediaRef> = emptyList(),
) {
    val all: Set<RemoteMediaRef>
        get() = (visible + near + videos).toCollection(LinkedHashSet())

    companion object {
        /** From the first and the last photo on screen, in a grid of so many [columns]. */
        fun of(media: List<RemoteMediaRef>, first: Int, last: Int, columns: Int): RemoteInView {
            if (first < 0 || last < first || last > media.lastIndex) return RemoteInView()
            val across = columns.coerceAtLeast(1)
            val rows = (last - first) / across + 1
            fun after(rows: Int) = media.subList(last + 1, minOf(media.size, last + 1 + rows * across))
            fun before(rows: Int) = media.subList(maxOf(0, first - rows * across), first)
            val visible = media.subList(first, last + 1)
            val quarter = (rows + 3) / 4
            return RemoteInView(
                visible = visible.toList(),
                near = after((rows + 1) / 2) + before((rows + 1) / 2).asReversed(),
                videos = (visible + after(quarter) + before(quarter)).filter { it.kind == MediaKind.Video },
            )
        }
    }
}

/** How the small photos of the open folder, or of the whole album in "All files", are going. */
data class RemoteSmallPhotos(val connectionId: String, val folder: RemotePath, val done: Int, val total: Int, val running: Boolean)

/**
 * Downloads by itself what the settings allow on the network of the moment: the complete photos on screen, the ones near,
 * the small ones of the open folder or album, and the start of the videos on screen, in that order. Everything stops for
 * what the person opens. A download that is no longer wanted stops too, and goes on from there if it is wanted again.
 *
 * It only knows photos that a listing of an album had. Nothing here lists folders or follows links.
 */
class RemoteAutoLoader(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val originals: RemoteOriginals,
    private val starts: RemoteVideoStarts?,
    private val cache: RemoteCache,
    private val rules: (connectionId: String) -> RemoteAutoLoad,
    /** Whether a file is in an album and not left out of it. */
    private val inAlbum: (RemoteMediaRef) -> Boolean,
    /** Whether the server takes several requests over one connection. Only asked when there is one. */
    private val concurrent: (connectionId: String) -> Boolean,
    /** Something new when the network changes. */
    private val networkChanges: Flow<Any?> = emptyFlow(),
    private val now: () -> Long = System::currentTimeMillis,
    private val inUse: RemoteInUse = RemoteInUse(),
    /** Whether the server is not answering anybody, and what waits until it is worth asking it again. */
    private val gone: (connectionId: String) -> Boolean = { true },
    private val awaitAnswer: suspend (connectionId: String, task: RemoteTask) -> Unit = { _, _ -> awaitCancellation() },
) {
    private enum class Kind { Photo, Small, Video }

    private class Task(val ref: RemoteMediaRef, val kind: Kind)

    /** It is not wanted any more, or something goes before it. */
    private class NotNow : IOException()

    private class Small(val connectionId: String, val folder: RemotePath) {
        val waiting = LinkedHashSet<RemoteMediaRef>()
        val known = HashSet<RemoteMediaRef>()
        var done = 0
        /** There was no room for the next one. */
        var full = false
    }

    private val lock = Any()
    private val wake = MutableStateFlow(0)
    private var view = RemoteInView()
    private var viewKeys = emptySet<String>()
    private var small: Small? = null
    private val before = HashSet<String>()
    private val mutableBusy = MutableStateFlow(false)
    /** While something goes before what comes by itself: see [giveWay]. */
    val busy: StateFlow<Boolean> = mutableBusy.asStateFlow()
    private val running = HashSet<RemoteMediaRef>()
    private val failed = HashSet<RemoteMediaRef>()
    /** How many times the connection was cut with each one while the server answered to the rest. */
    private val cut = HashMap<RemoteMediaRef, Int>()
    /** Servers that did not answer or refused, and when. Only the person or, without an answer, time clears it. */
    private val stopped = HashMap<String, Pair<RemoteFailure, Long>>()
    private val together = HashSet<String>()
    private var active = true
    private var jobs: List<Job> = emptyList()

    private val mutableArrived = MutableSharedFlow<RemoteMediaRef>(extraBufferCapacity = 64)
    /** The complete photos that came by themselves. */
    val arrived: SharedFlow<RemoteMediaRef> = mutableArrived.asSharedFlow()

    private val mutableSmall = MutableStateFlow<RemoteSmallPhotos?>(null)
    val smallPhotos: StateFlow<RemoteSmallPhotos?> = mutableSmall.asStateFlow()

    /**
     * The videos whose first seconds are being downloaded at this moment. One that waits for its turn, for the network or
     * to be tried again is not here, and it leaves when it ends, fails or is not wanted any more.
     */
    val videosArriving: StateFlow<Set<RemoteMediaRef>> = starts?.arriving ?: MutableStateFlow(emptySet())

    /** What is on screen now, instead of what was. Blocking. */
    fun look(next: RemoteInView) {
        val all = next.all.filter(inAlbum)
        val keys = all.mapTo(HashSet()) { it.key }
        // Nothing that is on screen is removed, whoever downloaded it.
        cache.hold(OnScreen, keys)
        cache.seen(all.mapNotNull(originals::saved))
        synchronized(lock) {
            view = next
            viewKeys = keys
            failed.clear()
            cut.clear()
            // A server that did not answer gets another chance after a while; one that refused does not.
            stopped.values.removeAll { (failure, at) -> failure == RemoteFailure.CONNECTION && now() - at > RetryMillis }
        }
        changed()
    }

    /**
     * The photos of the open [folder], or everything found so far in the album. For another folder it starts over,
     * and what was waiting of the one before is dropped; for the same one it goes on where it was.
     */
    fun open(connectionId: String, folder: RemotePath, media: List<RemoteMediaRef>) {
        val found = media.filter { it.kind == MediaKind.Image && it.size in 1 until SmallPhotoBytes }
        synchronized(lock) {
            val current =
                small?.takeIf { it.connectionId == connectionId && it.folder == folder } ?: Small(connectionId, folder).also { small = it }
            current.waiting.retainAll(found.toHashSet())
            found.forEach { if (current.known.add(it)) current.waiting += it }
        }
        changed()
    }

    /** Nothing is open. */
    fun close() {
        synchronized(lock) {
            small = null
            mutableSmall.value = null
        }
        look(RemoteInView())
    }

    /** While [on], [what] goes before everything here: the downloads under way stop and their connections are free. */
    fun giveWay(what: String, on: Boolean) {
        synchronized(lock) {
            if (on) before += what else before -= what
            mutableBusy.value = before.isNotEmpty()
        }
        changed()
    }

    /** Whether a screen of a server is open. The app being in use is another matter, and is looked at apart. */
    fun setActive(on: Boolean) {
        synchronized(lock) { active = on }
        changed()
    }

    /** The server answered to the person, so it can be asked again. */
    fun answered(connectionId: String) {
        synchronized(lock) { stopped -= connectionId }
        changed()
    }

    /** After the settings, the network or the room changed. */
    fun changed() {
        synchronized(lock) { if (jobs.isEmpty()) start() }
        wake.update { it + 1 }
    }

    /**
     * How the complete photo is wanted by who has to read all of it for its thumbnail, so that it is kept and not asked
     * for again when it is on screen; null to throw it away. One that nobody looks at yet only stays where there is room.
     */
    fun wants(ref: RemoteMediaRef, turn: RemoteTurn): RemoteWish? {
        val rules = rules(ref.connectionId)
        if (!rules.loads(ref) || !cache.takes(ref.size) || !inAlbum(ref)) return null
        return when {
            turn != RemoteTurn.Last -> RemoteWish.Tile
            synchronized(lock) { ref.key in viewKeys } -> RemoteWish.InView
            cache.hasRoom(ref.size) -> RemoteWish.Small
            else -> null
        }
    }

    private fun start() {
        jobs =
            listOf(
                scope.launch(io) { work(first = true) },
                scope.launch(io) { work(first = false) },
                scope.launch(io) { inUse.flow.collect { wake.update { it + 1 } } },
                scope.launch(io) {
                    networkChanges.collect {
                        synchronized(lock) { stopped.values.removeAll { it.first == RemoteFailure.CONNECTION } }
                        changed()
                    }
                },
            )
    }

    /** With servers that do one thing at a time only the [first] one works, so that connections stay free for the person. */
    private suspend fun work(first: Boolean) {
        while (true) {
            coroutineContext.ensureActive()
            val seen = wake.value
            val task = next(first)
            if (task == null) {
                wake.first { it != seen }
                continue
            }
            val leaves = inUse.leaves
            try {
                load(task)
                if (first && task.ref.connectionId !in together && concurrent(task.ref.connectionId)) {
                    synchronized(lock) { together += task.ref.connectionId }
                    wake.update { it + 1 }
                }
            } catch (_: NotNow) {
                // Whether it is still wanted is looked at again.
            } catch (error: RemoteStorageException) {
                // It failed because the person left: it is tried again when they are back.
                if (leaves != inUse.leaves) continue
                if (error.failure in OfTheFile || error.answered || error.isLost && isAlone(task)) fail(task)
                else if (!error.isLost || gone(task.ref.connectionId)) stop(task, error.failure)
            } catch (_: IOException) {
                if (leaves == inUse.leaves) fail(task)
            } finally {
                synchronized(lock) { running -= task.ref }
            }
        }
    }

    /** Whether it is this file that cuts the connection every time. */
    private fun isAlone(task: Task): Boolean =
        !gone(task.ref.connectionId) && synchronized(lock) { cut.merge(task.ref, 1, Int::plus)!! } >= Alone

    private fun stop(task: Task, why: RemoteFailure) {
        val connectionId = task.ref.connectionId
        synchronized(lock) { stopped[connectionId] = why to now() }
        if (why != RemoteFailure.CONNECTION) return
        scope.launch(io) {
            val activity = if (task.kind == Kind.Video) RemoteActivity.VideoStarts else RemoteActivity.Photos
            awaitAnswer(connectionId, RemoteTask(activity, task.ref.path.parent))
            synchronized(lock) { if (stopped[connectionId]?.first == why) stopped -= connectionId }
            changed()
        }
    }

    private fun fail(task: Task) {
        synchronized(lock) {
            failed += task.ref
            small?.waiting?.remove(task.ref)
        }
    }

    private fun load(task: Task) {
        val ref = task.ref
        val check: (Long) -> Unit = { if (!wanted(task)) throw NotNow() }
        if (task.kind == Kind.Video) {
            starts!!.fetch(ref, rules(ref.connectionId).maxBytes, check)
            return
        }
        originals.fetch(ref, if (task.kind == Kind.Small) RemoteWish.Small else RemoteWish.InView, resume = true, onProgress = check)
        synchronized(lock) { small?.let { if (it.waiting.remove(ref)) it.done++ } }
        mutableArrived.tryEmit(ref)
    }

    /** The first one that is missing, in order of who needs it more. Reads the disk. */
    private fun next(first: Boolean): Task? {
        val seen = synchronized(lock) { if (goes()) view else null }
        if (seen != null) {
            for (ref in seen.visible + seen.near) {
                if (rules(ref.connectionId).loads(ref) && isFree(ref, first) && !originals.has(ref) && cache.takes(ref.size)) {
                    take(ref, Kind.Photo)?.let { return it }
                }
            }
            if (first) nextSmall()?.let { return it }
            for (ref in seen.videos) {
                if (starts == null || !rules(ref.connectionId).videos || !isFree(ref, first)) continue
                if (originals.has(ref) || starts.has(ref) || !cache.takes(MinStartBytes)) continue
                take(ref, Kind.Video)?.let { return it }
            }
        }
        tell()
        return null
    }

    /** One at a time, and never in the place of something else that is saved. */
    private fun nextSmall(): Task? {
        while (true) {
            val open = synchronized(lock) { small } ?: return null
            val ref = synchronized(lock) { open.waiting.firstOrNull { it !in running } } ?: return null
            if (originals.has(ref)) {
                synchronized(lock) { if (open.waiting.remove(ref)) open.done++ }
                continue
            }
            if (!inAlbum(ref)) {
                synchronized(lock) { open.waiting.remove(ref) }
                continue
            }
            if (!rules(open.connectionId).isSmall(ref) || !isFree(ref, first = true)) return null
            open.full = !cache.hasRoom(ref.size)
            if (open.full) return null
            return take(ref, Kind.Small)
        }
    }

    private fun take(ref: RemoteMediaRef, kind: Kind): Task? {
        val taken = synchronized(lock) { running.add(ref) }
        if (taken && kind == Kind.Small) tell()
        return if (taken) Task(ref, kind) else null
    }

    private fun isFree(ref: RemoteMediaRef, first: Boolean): Boolean =
        synchronized(lock) {
            ref !in running && ref !in failed && ref.connectionId !in stopped && (first || ref.connectionId in together)
        } && inAlbum(ref)

    /** With the lock. */
    private fun goes() = active && inUse.now && before.isEmpty()

    private fun wanted(task: Task): Boolean {
        val rules = rules(task.ref.connectionId)
        return synchronized(lock) {
            goes() &&
                when (task.kind) {
                    Kind.Photo -> task.ref.key in viewKeys && rules.loads(task.ref)
                    Kind.Video -> task.ref.key in viewKeys && rules.videos
                    Kind.Small -> small?.waiting?.contains(task.ref) == true && rules.isSmall(task.ref)
                }
        }
    }

    private fun tell() {
        val open = synchronized(lock) { small }
        val allowed = open != null && rules(open.connectionId).small
        synchronized(lock) {
            mutableSmall.value =
                open?.takeIf { it === small && it.known.isNotEmpty() }?.let {
                    val goes = allowed && goes() && !it.full && it.waiting.isNotEmpty() && it.connectionId !in stopped
                    RemoteSmallPhotos(it.connectionId, it.folder, it.done, it.done + it.waiting.size, goes)
                }
        }
    }

    private companion object {
        const val OnScreen = "on screen"
        const val RetryMillis = 30_000L
        const val MinStartBytes = 1024L * 1024
        const val Alone = 3
        /** Problems of one file. With any other, the rest of the files of the server would have it too. */
        val OfTheFile =
            setOf(
                RemoteFailure.PERMISSION, RemoteFailure.NOT_FOUND, RemoteFailure.ALREADY_EXISTS, RemoteFailure.CONFLICT,
                RemoteFailure.UNSUPPORTED, RemoteFailure.INVALID_PATH,
            )
    }
}
