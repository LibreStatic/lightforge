package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What a link of an album leads to, by its real place in the album. */
sealed interface RemoteLinkTarget {
    data class Folder(val path: RemotePath) : RemoteLinkTarget

    data class Media(val ref: RemoteMediaRef) : RemoteLinkTarget
}

/** How much is known of a folder, while it is being read and at the end. See [RemoteFolders.read]. */
class RemoteFolderRead(
    /** Its photos and videos are already in the order of [sort]: showing them is not sorting them again. */
    val content: RemoteFolder,
    val sort: RemoteMediaSort,
    val state: State,
    /** False while the photos are shown as the server gives them, because the folder is too large to wait for all. */
    val inOrder: Boolean,
    /** Files and folders known until now, also the ones that are not shown. */
    val entries: Int,
    /** What is different from what was saved; null while it is not known, or when nothing was saved. */
    val changes: RemoteRowChanges? = null,
) {
    enum class State {
        /** What was there the last time. The server is being asked. */
        Saved,
        /** It is arriving; there is more. */
        Reading,
        Complete,
        /** It holds more than [RemoteBrowser.MaxRows], and the rest is not shown. */
        Cut,
    }
}

/** The orders to offer in a folder with [files] files. With SFTP they are the ones that the server gives by itself. */
fun remoteSorts(sftp: Boolean, server: RemoteServerSort, files: Int): List<RemoteMediaSort> {
    val large = files > RemoteBrowser.MaxItems
    return RemoteMediaSort.entries.filter {
        when (it) {
            // They come with the thumbnails, which a folder this large never has for all.
            RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest -> !large
            RemoteMediaSort.Random -> !sftp
            RemoteMediaSort.Name, RemoteMediaSort.NameDescending -> !large || !sftp || server != RemoteServerSort.LsNoNatural
            else -> true
        }
    }
}

/** This order, or the nearest one of [offered] when it is not there any more. */
fun RemoteMediaSort.nearest(offered: List<RemoteMediaSort>): RemoteMediaSort =
    if (this in offered) this
    else
        when (this) {
            RemoteMediaSort.TakenOldest -> RemoteMediaSort.Oldest
            RemoteMediaSort.Name -> RemoteMediaSort.NameExact
            RemoteMediaSort.NameDescending -> RemoteMediaSort.NameExactDescending
            else -> RemoteMediaSort.Newest
        }

/** Reads folders from the server and remembers them. Blocking. */
class RemoteFolders(
    private val sessions: RemoteSessions,
    private val cache: RemoteFolderCache,
    private val types: RemoteFileTypes? = null,
    /** Whether the contents of the files of this server count more than their names. */
    private val readTypes: (connectionId: String) -> Boolean = { types != null },
    /** Whether the hidden folders of this server are shown. */
    private val showHidden: (connectionId: String) -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
    /** The folders of this server that the person took out of their albums. */
    private val leftOut: (connectionId: String) -> Set<RemotePath> = { emptySet() },
    /** When a photo was taken, for the ones whose thumbnail is saved. */
    private val taken: (RemoteMediaRef) -> Long? = { null },
) {
    /** One folder. Only one reads it at a time; the person's reading looks at what arrives to another one meanwhile. */
    private class Place {
        val lock = ReentrantLock()

        /** How many wait for what is being read here. */
        val waiting = AtomicInteger()

        /** What arrived until now, with whether it is in the order of [sort]. */
        @Volatile var part: Part? = null

        @Volatile var answer: Answer? = null
    }

    private class Part(val rows: RemoteRows, val sort: RemoteMediaSort, val inOrder: Boolean)

    private val places = ConcurrentHashMap<String, Place>()

    private fun place(connectionId: String, path: RemotePath) = places.computeIfAbsent(remoteKey(connectionId, path.toString())) { Place() }

    private val mutableChanges = MutableStateFlow(0)

    /** Changes when what is known of any folder does, which can be many times a second. */
    val changes: StateFlow<Int> = mutableChanges.asStateFlow()

    private data class Asked(val connectionId: String, val path: RemotePath, val hidden: Boolean, val keepOthers: Boolean)

    /** What was found out about whole branches; it holds until something in them is read and is different. */
    private val empty = ConcurrentHashMap<Asked, Boolean>()
    @Volatile private var emptyWithout: Map<String, Set<RemotePath>> = emptyMap()

    /**
     * How many files of this server can be asked for at once without holding back the person. Most of the time of a small
     * file goes in waiting for answers, and over one connection many can wait together.
     */
    fun atOnce(connectionId: String, most: Int): Int =
        if (most > FewAtOnce && !sessions.concurrent(connectionId)) minOf(most, MostOneByOne) else most

    /** How many of the [atOnce] may go now: where each connection does one thing at a time, what the person chose. */
    fun atOnceNow(connectionId: String, atOnce: Int): Int =
        if (sessions.isOneByOne(connectionId)) minOf(atOnce, sessions.thumbnailsOneByOne(connectionId)) else atOnce

    /** Waits until the app is in use. For what goes on by itself, before each thing it does. */
    suspend fun awaitInUse() = sessions.inUse.await()

    /** See [RemoteSessions.awaitAnswer]. */
    suspend fun awaitAnswer(connectionId: String, task: RemoteTask? = null) = sessions.awaitAnswer(connectionId, task)

    /**
     * Does [what] until the server answers, however long it is away: nobody is waiting for it, so nobody is told. Fails when
     * the server answers and this alone is cut every time, and at once when the person is not let in.
     */
    internal suspend fun <T> insisting(connectionId: String, task: RemoteTask? = null, what: suspend () -> T): T {
        var alone = 0
        while (true) {
            awaitInUse()
            val entered = sessions.entered(connectionId)
            try {
                return what()
            } catch (error: RemoteStorageException) {
                currentCoroutineContext().ensureActive()
                if (!error.isLost) throw error
                val gone = sessions.isGone(connectionId)
                // It let us in, so it is not that it was away.
                if ((!gone || sessions.entered(connectionId) != entered) && ++alone == Alone) throw error
                if (gone) sessions.awaitAnswer(connectionId, task)
            }
        }
    }

    /**
     * Takes out of a listing what the person left out of the album. Every folder that is read, shown or gets a
     * picture comes from a listing, so what is not in it is never asked for. Links too: one can be left out as any
     * other folder. The mark stays as it was, to go on telling when a folder is seen twice.
     */
    private fun RemoteFolder.withoutLeftOut(connectionId: String, path: RemotePath): RemoteFolder {
        val names = leftOut(connectionId).mapNotNullTo(HashSet()) { if (it.parent == path) it.name else null }
        if (names.isEmpty()) return this
        return copy(folders = folders.filter { it.name !in names }, links = links.filter { it.name !in names })
    }

    /** Whether [path], which is inside [root], is in a folder that the person left out. */
    fun isLeftOut(connectionId: String, root: RemotePath, path: RemotePath): Boolean {
        val out = leftOut(connectionId)
        return out.isNotEmpty() && root.downTo(path).drop(1).any { it in out }
    }

    /** With [all], also what the person left out: only for choosing folders. */
    fun saved(
        connectionId: String,
        path: RemotePath,
        hidden: Boolean = showHidden(connectionId),
        all: Boolean = false,
    ): RemoteFolder? =
        cache.read(connectionId, path)?.let { shown(connectionId, path, it, RemoteMediaSort.Newest, hidden, all) }

    /**
     * Uses what is saved when it is newer than [maxAgeMillis]; 0 always asks the server. The folder itself always
     * opens, hidden or not: [hidden] is about what is inside.
     */
    fun load(
        connectionId: String,
        path: RemotePath,
        maxAgeMillis: Long = 0,
        hidden: Boolean = showHidden(connectionId),
        /** For the folder that the person is waiting for. */
        first: Boolean = false,
        /** Also what the person left out of the album: only for choosing folders. */
        all: Boolean = false,
        /**
         * Whether to compare everything. Without it, a folder whose date is the same counts as it was, which does not
         * see a file that changed without changing its name: only for what the app does by itself.
         */
        full: Boolean = true,
        /** For later; see [loadLast]. */
        background: Boolean = false,
        /** What it is read for. */
        activity: RemoteActivity = if (background) RemoteActivity.Search else RemoteActivity.Folders,
        /** Called when the server is there and is about to be asked. */
        onConnected: () -> Unit = {},
    ): RemoteFolder =
        place(connectionId, path).lock.withLock {
            if (maxAgeMillis > 0) {
                saved(connectionId, path, hidden, all)?.takeIf { now() - it.readAtMillis in 0..maxAgeMillis }?.let {
                    return it
                }
            }
            val answer = ask(connectionId, path, RemoteMediaSort.Newest, full, first, onConnected, background, activity, null)
            shown(connectionId, path, answer.saved, RemoteMediaSort.Newest, hidden, all)
        }

    /**
     * [load] for what is read for later: it waits until neither the screen, nor the open folder, nor what is loaded
     * ahead of it uses the server. It waits before taking the folder, so whoever opens it meanwhile does not wait for it.
     */
    suspend fun loadLast(connectionId: String, path: RemotePath, maxAgeMillis: Long = 0, full: Boolean = false): RemoteFolder {
        awaitInUse()
        if (maxAgeMillis > 0) saved(connectionId, path)?.takeIf { now() - it.readAtMillis in 0..maxAgeMillis }?.let { return it }
        sessions.awaitQuiet(connectionId)
        return load(connectionId, path, maxAgeMillis, full = full, background = true)
    }

    /**
     * The folder on screen, in the order of the screen: first what is saved, then what the server says. [onChange] gets
     * each step, from this same thread, and the last one is also the result. The first photos that arrive are told at
     * once, whoever is reading the folder. In a server that sorts by itself they are in their place while the rest
     * arrives. In the others, and while the server takes long to sort, they come in no order and are put in order at the
     * end ([RemoteFolderRead.inOrder]).
     */
    fun read(
        connectionId: String,
        path: RemotePath,
        sort: RemoteMediaSort,
        full: Boolean = true,
        stop: () -> Boolean = { false },
        onConnected: () -> Unit = {},
        onChange: (RemoteFolderRead) -> Unit = {},
    ): RemoteFolderRead {
        val hidden = showHidden(connectionId)
        cache.read(connectionId, path)?.let {
            onChange(
                RemoteFolderRead(
                    shown(connectionId, path, it, sort, hidden), sort, RemoteFolderRead.State.Saved, inOrder = true, it.listing.items.size,
                )
            )
        }
        val place = place(connectionId, path)
        var next = RemoteBrowser.FirstRows
        fun arrived(rows: RemoteRows, inOrder: Boolean) {
            if (stop()) throw RemoteStorageException(RemoteFailure.CANCELLED)
            // Each part takes as long to prepare as it is long, so they come every time further apart.
            if (rows.isEmpty() || rows.size < next && next > RemoteBrowser.FirstRows) return
            next = maxOf(RemoteBrowser.FirstRows, rows.size) * 2
            val part =
                RemoteFolderCache.Saved(RemoteListing(rows, truncated = false, sort.serverOrder.takeIf { inOrder }), readAtMillis = 0)
            onChange(
                RemoteFolderRead(
                    shown(connectionId, path, part, sort, hidden, asItComes = true), sort, RemoteFolderRead.State.Reading, inOrder, rows.size,
                )
            )
        }
        var waited: Answer? = null
        place.waiting.incrementAndGet()
        try {
            // Something else of the app can be reading it, for a long time if it is large.
            var seen: Part? = null
            while (!place.lock.tryLock(LookMillis, TimeUnit.MILLISECONDS)) {
                if (stop()) throw RemoteStorageException(RemoteFailure.CANCELLED)
                val part = place.part?.takeIf { it !== seen } ?: continue
                seen = part
                onConnected()
                arrived(part.rows, part.inOrder && part.sort == sort)
            }
            // It ended while this waited, so it is as new as asking again.
            waited = place.answer
        } finally {
            if (place.waiting.decrementAndGet() == 0) place.answer = null
        }
        return try {
            val answer = waited ?: ask(connectionId, path, sort, full, first = true, onConnected, onPart = ::arrived)
            if (stop()) throw RemoteStorageException(RemoteFailure.CANCELLED)
            val listing = answer.saved.listing
            RemoteFolderRead(
                shown(connectionId, path, answer.saved, sort, hidden), sort,
                if (listing.truncated) RemoteFolderRead.State.Cut else RemoteFolderRead.State.Complete, inOrder = true, listing.items.size,
                answer.changes,
            ).also(onChange)
        } finally {
            place.lock.unlock()
        }
    }

    private class Answer(val saved: RemoteFolderCache.Saved, /** Null when nothing was known before. */ val changes: RemoteRowChanges?)

    /** Asks for as little as it takes to know what there is now, and saves it. */
    private fun ask(
        connectionId: String,
        path: RemotePath,
        sort: RemoteMediaSort,
        full: Boolean,
        first: Boolean,
        onConnected: () -> Unit,
        background: Boolean = false,
        activity: RemoteActivity = RemoteActivity.Folders,
        onPart: ((RemoteRows, inOrder: Boolean) -> Unit)?,
    ): Answer {
        val place = place(connectionId, path)
        place.answer = null
        try {
            val answer =
                askServer(connectionId, path, sort, full, first, onConnected, background, activity) { rows, inOrder ->
                    place.part = Part(rows, sort, inOrder)
                    onPart?.invoke(rows, inOrder)
                }
            if (place.waiting.get() > 0) place.answer = answer
            return answer
        } finally {
            place.part = null
        }
    }

    private fun askServer(
        connectionId: String,
        path: RemotePath,
        sort: RemoteMediaSort,
        full: Boolean,
        first: Boolean,
        onConnected: () -> Unit,
        background: Boolean,
        activity: RemoteActivity,
        onPart: (RemoteRows, inOrder: Boolean) -> Unit,
    ): Answer {
        val before = cache.read(connectionId, path)
        val order = sort.serverOrder ?: RemoteMediaSort.Newest.serverOrder
        try {
            return sessions.use(
                connectionId, turn = if (first) RemoteTurn.First else RemoteTurn.Normal, background = background, ownWork = true,
                task = RemoteTask(activity, path),
            ) { browser ->
                onConnected()
                val startedAt = now()
                // Before the listing: what changes while it is read shows in the next one.
                val folderTime = browser.folderTime(path)
                val known = before?.takeIf { it.isWhole }
                if (known != null) {
                    val sinceFull = startedAt - known.fullAtMillis
                    // The open folder is compared more often where the server can do it by itself.
                    val dateIsEnough = sinceFull in 0 until if (first && known.listing.fingerprint != null) HashEveryMillis else FullEveryMillis
                    if (!full && dateIsEnough && known.isStill(folderTime) && cache.trustsDates(connectionId))
                        return@use same(connectionId, path, known, startedAt, known.fullAtMillis, folderTime)
                    val print = known.listing.fingerprint
                    // For a short folder, the listing itself takes no longer than the question: that is for whoever waits.
                    if (print != null && (!full || known.listing.items.size >= WorthAsking) && browser.fingerprint(path, print.kind) == print)
                        return@use same(connectionId, path, known, startedAt, startedAt, folderTime)
                }
                val sorts = browser.orders()
                sessions.sortsBy(connectionId, sorts)
                val inOrder = order != null && sort.serverOrder == order && order.by in sorts
                val listing = browser.read(path, order, onPart = { rows -> onPart(rows, inOrder && !rows.loose) })
                val rows = RemoteRows.of(listing.items)
                val print = fingerprintOf(rows)
                if (known != null && known.fingerprint == print && known.listing.order == listing.order)
                    return@use same(connectionId, path, known, startedAt, startedAt, folderTime)
                val saved = RemoteFolderCache.Saved(listing, startedAt, startedAt, folderTime, print)
                // Without space to remember it, the folder still opens.
                runCatching { cache.write(connectionId, path, saved) }
                if (before == null || before.fingerprint != print || before.listing.truncated != listing.truncated) changed(connectionId, path)
                val changes =
                    when {
                        before == null -> null
                        before.fingerprint == print -> RemoteRowChanges(emptyList(), emptyList(), emptyList())
                        else ->
                            RemoteRowChanges.between(
                                RemoteTable(connectionId, path, RemoteRows.of(before.listing.items)), RemoteTable(connectionId, path, rows),
                            )
                    }
                if (changes != null && known != null && !listing.truncated && known.isStill(folderTime) && (changes.added.isNotEmpty() || changes.removed.isNotEmpty()))
                    runCatching { cache.distrustDates(connectionId) }
                Answer(saved, changes)
            }
        } catch (error: RemoteStorageException) {
            if (error.failure == RemoteFailure.NOT_FOUND) {
                cache.forget(connectionId, path)
                changed(connectionId, path)
            }
            throw error
        }
    }

    private val RemoteFolderCache.Saved.isWhole: Boolean
        get() = !listing.truncated && fingerprint != null

    /**
     * Whether the date of the folder says that nothing came or went. It has whole seconds, so what changed in the same
     * second in which it was read cannot be told: those count as changed. So does a server whose clock is ahead.
     */
    private fun RemoteFolderCache.Saved.isStill(time: Long?): Boolean =
        time != null && time == folderTime && time < fullAtMillis - SameMomentMillis

    private fun same(
        connectionId: String, path: RemotePath, known: RemoteFolderCache.Saved, readAt: Long, fullAt: Long, folderTime: Long?,
    ): Answer {
        runCatching { cache.seenAgain(connectionId, path, readAt, fullAt, folderTime) }
        return Answer(
            RemoteFolderCache.Saved(known.listing, readAt, fullAt, folderTime, known.fingerprint),
            RemoteRowChanges(emptyList(), emptyList(), emptyList()),
        )
    }

    /** [media], which come newest first, as another order shows them. Not for the main thread. */
    internal fun inOrder(media: List<RemoteMediaRef>, sort: RemoteMediaSort): List<RemoteMediaRef> =
        when {
            sort == RemoteMediaSort.Newest -> media
            media is RemoteMediaRows -> media.inOrder(sort, taken = taken)
            else -> visibleMedia(media, emptySet(), sort)
        }

    private fun shown(
        connectionId: String,
        path: RemotePath,
        saved: RemoteFolderCache.Saved,
        sort: RemoteMediaSort,
        hidden: Boolean,
        all: Boolean = false,
        /** While it arrives: in the order of the server, whatever it is. */
        asItComes: Boolean = false,
    ): RemoteFolder {
        val listing = saved.listing
        return remoteFolder(
            connectionId, path, listing.items, listing.truncated, saved.readAtMillis, knownTypes(connectionId, path), hidden,
            order = sort,
            ordered = asItComes || listing.order != null && listing.order == sort.serverOrder,
            likeServer = listing.order != null,
            taken = taken,
        ).let { if (all) it else it.withoutLeftOut(connectionId, path) }
    }

    /**
     * The newest photo of a folder, or the newest of its first subfolders. A [link] has none: it can lead out of
     * the album, and nobody asked to see what is there.
     */
    fun cover(connectionId: String, path: RemotePath, read: Boolean, link: Boolean): RemoteMediaRef? {
        if (link) return null
        return newest(connectionId, path, read, 1).firstOrNull()
    }

    /**
     * The newest photos of a folder shown inside the album of [root], for its tile. Like [cover], nothing is asked
     * for through a [link], and neither about a folder that is not in the album.
     */
    fun previews(
        connectionId: String,
        root: RemotePath,
        path: RemotePath,
        read: Boolean,
        link: Boolean,
        count: Int = 3,
    ): List<RemoteMediaRef> =
        if (link || !root.contains(path) || isLeftOut(connectionId, root, path)) emptyList()
        else newest(connectionId, path, read, count)

    /**
     * The folders inside [parent] with nothing that the app would show, neither in them nor in any folder below. Only of
     * the ones that were read to the end: one that was not read, could not be, was cut short, has a link or a file of a
     * kind not known yet is not here. With [keepOthers] any other file counts too. Reads what is saved and never asks the
     * server.
     */
    fun emptyOnes(connectionId: String, parent: RemotePath, keepOthers: Boolean): Set<String> {
        val hidden = showHidden(connectionId)
        val listed = saved(connectionId, parent, hidden) ?: return emptySet()
        return listed.folders.mapNotNullTo(HashSet()) { item ->
            item.name.takeIf { isEmpty(connectionId, parent.child(it), item.modifiedMillis, hidden, keepOthers) }
        }
    }

    /** The same for the folder at [path]. */
    fun isEmpty(connectionId: String, path: RemotePath, keepOthers: Boolean): Boolean {
        val hidden = showHidden(connectionId)
        val date = path.parent?.let { saved(connectionId, it, hidden) }?.folders?.firstOrNull { it.name == path.name }?.modifiedMillis ?: 0
        return isEmpty(connectionId, path, date, hidden, keepOthers)
    }

    /** [date] is the one that the folder above says it has, or 0. */
    private fun isEmpty(connectionId: String, path: RemotePath, date: Long, hidden: Boolean, keepOthers: Boolean): Boolean {
        val out = leftOut(connectionId)
        if (emptyWithout[connectionId].orEmpty() != out) {
            empty.keys.removeAll { it.connectionId == connectionId }
            emptyWithout = emptyWithout + (connectionId to out)
        }
        val asked = Asked(connectionId, path, hidden, keepOthers)
        val before = changes.value
        val known = cache.times(connectionId, path) ?: return false
        // Something came or went since it was read.
        if (date > 0 && known.folderTime != null && known.folderTime != date && cache.trustsDates(connectionId)) return false
        empty[asked]?.let { return it }
        if (path.segments.size > MaxEmptyDepth) return false
        val folder = saved(connectionId, path, hidden, all = true) ?: return false
        val found =
            !folder.truncated && folder.media.isEmpty() && folder.sounds.isEmpty() && folder.links.isEmpty() && folder.unchecked.isEmpty() &&
                (!keepOthers || folder.others.isEmpty()) &&
                folder.folders.all { path.child(it.name) !in out && isEmpty(connectionId, path.child(it.name), it.modifiedMillis, hidden, keepOthers) }
        // Not when something was read meanwhile: it could be of this branch.
        if (before == changes.value) empty[asked] = found
        return found
    }

    /** What is known of [path] is not what it was, and so neither of the folders above it. */
    private fun changed(connectionId: String, path: RemotePath) {
        mutableChanges.update { it + 1 }
        empty.keys.removeAll { it.connectionId == connectionId && it.path.contains(path) }
    }

    /** From the folder itself, or else from the first ones inside it. */
    private fun newest(connectionId: String, path: RemotePath, read: Boolean, count: Int): List<RemoteMediaRef> {
        fun folder(path: RemotePath) =
            if (read) runCatching { withUnnamed(connectionId, path, load(connectionId, path, CoverAgeMillis), count) }.getOrNull()
            else saved(connectionId, path)
        return nearestPictures(path, count, ::folder)
    }

    /**
     * A folder whose photos have no ending has none to show until some are looked at. Only a few for each time,
     * and each file once.
     */
    private fun withUnnamed(connectionId: String, path: RemotePath, folder: RemoteFolder, count: Int): RemoteFolder {
        if (folder.media.size >= count) return folder
        val unnamed = folder.unchecked.filter { RemoteMediaTypes.known(it.name) == null }.take(CoverChecks)
        if (unnamed.isEmpty()) return folder
        return folder.corrected(connectionId, path, unnamed, findTypes(connectionId, path, unnamed))
    }

    /**
     * Where [link] leads, or null when that is out of [root], the folder of the album, or cannot be known. The link
     * itself is never opened: what it says is followed step by step through the folders of the album, as they are
     * now, so nothing outside is asked for. Whoever opens the result goes to the real place and not through the link.
     */
    fun follow(connectionId: String, root: RemotePath, link: RemotePath): RemoteLinkTarget? {
        if (!root.contains(link)) return null
        val read = HashMap<RemotePath, RemoteFolder>()
        val steps = ArrayDeque(link.segments.drop(root.segments.size))
        var at = root
        var links = 0
        while (steps.isNotEmpty()) {
            val name = steps.removeFirst()
            if (name == "..") {
                if (at == root) return null
                at = at.parent!!
                continue
            }
            val here = read.getOrPut(at) { load(connectionId, at) }
            val next = here.links.firstOrNull { it.name == name }
            if (next != null) {
                if (++links > MaxLinks) return null
                val target = next.target ?: return null
                var parts = target.split('/').filter { it.isNotEmpty() && it != "." }
                if (target.startsWith('/')) {
                    val above = root.segments.size
                    if (parts.take(above) != root.segments) return null
                    parts = parts.drop(above)
                    at = root
                }
                steps.addAll(0, parts)
            } else if (here.folders.any { it.name == name }) {
                at = at.child(name)
            } else {
                return here.media.firstOrNull { it.name == name }?.takeIf { steps.isEmpty() }?.let(RemoteLinkTarget::Media)
            }
        }
        return RemoteLinkTarget.Folder(at)
    }

    private fun knownTypes(connectionId: String, path: RemotePath) =
        types?.takeIf { readTypes(connectionId) }?.saved(connectionId, path)

    /** Finds out what [items] are, some of the `unchecked` ones of this folder. Blocking. */
    fun findTypes(
        connectionId: String,
        path: RemotePath,
        items: List<RemoteItem>,
        turn: RemoteTurn = RemoteTurn.Normal,
        stop: () -> Boolean = { false },
    ): Map<String, RemoteFileType> {
        val types = types ?: return emptyMap()
        // Another one may have looked at some of them since the folder was listed: each file is read once.
        val before = types.saved(connectionId, path)
        val known = HashMap<String, RemoteFileType>()
        val left = items.filter { item -> before[item.name]?.takeIf { it.isOf(item) }?.also { known[item.name] = it } == null }
        val found = if (left.isEmpty()) emptyMap() else types.find(connectionId, path, left, stop, turn)
        if (found.isNotEmpty()) changed(connectionId, path)
        return known + found
    }

    /** [ref] with the type that its contents say, when that is not the one that it has. Blocking. */
    fun realType(ref: RemoteMediaRef, mayRead: Boolean, turn: RemoteTurn = RemoteTurn.Normal): RemoteMediaRef? {
        // Sounds without a cover are common, and they are not taken for anything else.
        if (types == null || ref.isAudio || !readTypes(ref.connectionId)) return null
        val parent = ref.path.parent ?: return null
        val item = RemoteItem(ref.name, directory = false, size = ref.size, modifiedMillis = ref.modifiedMillis)
        val type =
            types.saved(ref.connectionId, parent)[ref.name]?.takeIf { it.isOf(item) }
                ?: (if (mayRead) findTypes(ref.connectionId, parent, listOf(item), turn = turn)[ref.name] else null)
        val mimeType = type?.mimeType?.takeIf { it != ref.mimeType } ?: return null
        return ref.copy(kind = RemoteMediaTypes.kindOf(mimeType), mimeType = mimeType)
    }

    private companion object {
        /** With one connection for each file, there is one left for the person. */
        const val FewAtOnce = 2
        const val MostOneByOne = RemoteAlbumSettings.MostConnections
        const val CoverAgeMillis = 60 * 60 * 1000L
        const val CoverChecks = 8

        /** How many times one file or folder may be cut while the server answers to everything else. */
        const val Alone = 3

        /** What fits in the first screens. */
        /** How often the person's reading looks at the one of somebody else. */
        const val LookMillis = 50L

        /** From this many files on, asking the server for a fingerprint is shorter than listing them. */
        const val WorthAsking = 1_000

        /** How long the date of a folder is enough. */
        const val FullEveryMillis = 60 * 60 * 1000L

        /** The same for the open folder in a server that makes the fingerprint. */
        const val HashEveryMillis = 5 * 60 * 1000L
        const val SameMomentMillis = 2_000L

        /** One after another, or going round in circles. */
        const val MaxLinks = 8

        /** As deep as the thumbnails go: what is below was not read. */
        const val MaxEmptyDepth = 40
    }
}
