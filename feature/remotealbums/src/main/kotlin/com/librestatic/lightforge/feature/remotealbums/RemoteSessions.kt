package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/** Who gets the next free connection when several wait. */
enum class RemoteTurn {
    /** The person is waiting for it. */
    First,
    /** It is on screen. */
    Normal,
    /** It comes by itself, before anybody asks. */
    Last,
}

/** Which orders the server of an account over SFTP can give by itself, by the `ls` that it has. */
enum class RemoteServerSort {
    /** Nothing was listed in it yet since the app started. */
    Unknown,
    /** It takes no commands, or it is not over SFTP. */
    None,
    Ls,
    /** The one of a Mac, or a small one: names only letter by letter. */
    LsNoNatural,
}

/**
 * Keeps the connections to each server open while they are in use. A protocol that can do several things at
 * once shares up to [maxShared] connections, one of them for whole files, so that a large one never holds back the
 * thumbnails; the others get up to [maxExclusive]. A server that refuses more than one gets everything through that
 * one, and nobody is told. Blocking: call it off the main thread.
 */
class RemoteSessions(
    private val maxExclusive: Int = 3,
    private val maxShared: Int = 2,
    private val idleMillis: Long = 60_000,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    /** The same, but it goes on while the phone sleeps, which is when connections die without a word. */
    private val awake: () -> Long = now,
    /** How long what the app does by itself leaves a server alone after it did not answer, each time longer. */
    private val waits: List<Long> = listOf(1_000, 3_000, 10_000, 30_000),
    /** How long the person's own request waits before each new try. */
    private val patience: List<Long> = listOf(1_000, 3_000),
    private val hasNetwork: () -> Boolean = { true },
    /** What really failed, for the log. No addresses, names or folders. */
    private val log: (String) -> Unit = {},
    /** When it is not, what the app does by itself loses its connections and waits. */
    val inUse: RemoteInUse = RemoteInUse(),
    private val traffic: RemoteTrafficBook? = null,
    /** The most connections for thumbnails that the person chose for a server, 0 for automatic. */
    private val limit: (connectionId: String) -> Int = { 0 },
    private val connect: (connectionId: String, cancellation: RemoteCancellation) -> RemoteBrowser,
) : Closeable {
    private class Slot(
        val browser: RemoteBrowser, val cancellation: RemoteCancellation, val openedAt: Long, val meter: RemoteTrafficBook.Meter? = null,
    ) {
        var users = 0

        /** Something was done with it from beginning to end. */
        var served = false

        /** The network it was on is gone: what fails on it is not the fault of the server. */
        var replaced = false

        /** When it was last let go, also counting while the phone slept. */
        var freeSince = 0L

        /** How many of [users] are reading for later: see [awaitQuiet]. */
        var background = 0

        /** How many of [users] only go on while the app is in use. */
        var ownWork = 0

        /** How many of [users] go through a whole file. */
        var large = 0

        /** How many of [users] are after a thumbnail. */
        var thumbnails = 0
        var idleSince = 0L

        /** Out of its pool but still held by someone: the last holder closes it. */
        var orphan = false

        /** One more than the person now wants: it gets nothing new, and it is closed once what it is doing ends. */
        var surplus = false

        fun close() {
            runCatching { browser.close() }
            cancellation.cancel()
        }
    }

    private class Pool {
        val slots = mutableListOf<Slot>()
        var connecting: RemoteCancellation? = null

        /** Whether [connecting] is only for something that goes on while the app is in use. */
        var connectingOwnWork = false
        var connectingThumbnails = false

        /** How many wait for each [RemoteTurn]. */
        val waiting = IntArray(RemoteTurn.entries.size)

        fun nobodyBefore(turn: RemoteTurn) = (0 until turn.ordinal).all { waiting[it] == 0 }

        /** When something that was not for later last ended. */
        var usedAt: Long? = null

        fun isBusy() = connecting != null || waiting.any { it > 0 } || slots.any { it.users > it.background }

        var failure: RemoteStorageException? = null
        var failedAt = 0L

        /** How many times in a row the server was not there. */
        var failures = 0

        /** How many times it let us in. */
        var entered = 0

        /** Connections in a row that ended before anything could be done with them. */
        var useless = 0

        /** The server did not want another connection. Only the person makes it try again. */
        var single = false
    }

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val pools = mutableMapOf<String, Pool>()
    private var closed = false

    /** Not in their pools any more, but someone still holds them. */
    private val retired = mutableListOf<Slot>()

    /** Attempts to connect over a network that is gone. */
    private val replaced = HashSet<RemoteCancellation>()

    private val mutableReturns = MutableStateFlow(0)

    /** Changes each time a server that did not answer does. */
    val returns: StateFlow<Int> = mutableReturns.asStateFlow()

    /** Changes when a connection becomes free, for who waits without a thread. */
    private val moves = MutableStateFlow(0)
    private val sorts = ConcurrentHashMap<String, RemoteServerSort>()
    private val reaper by lazy {
        ScheduledThreadPoolExecutor(1) { Thread(it, "remote-idle").apply { isDaemon = true } }.apply {
            setKeepAliveTime(10, TimeUnit.SECONDS)
            allowCoreThreadTimeOut(true)
        }
    }

    inner class Lease internal constructor(
        internal val slot: Any,
        val browser: RemoteBrowser,
        internal val reused: Boolean,
        private val large: Boolean,
        private val ownWork: Boolean,
        private val counted: RemoteTrafficBook.Use? = null,
        private val thumbnails: Boolean = false,
    ) : Closeable {
        private var open = true
        private var later = false

        internal fun forLater() =
            lock.withLock {
                later = true
                (slot as Slot).background++
            }

        override fun close() {
            lock.withLock {
                if (!open) return
                open = false
                counted?.end()
                if (large) (slot as Slot).large--
                if (ownWork) (slot as Slot).ownWork--
                if (thumbnails) (slot as Slot).thumbnails--
                if (later) (slot as Slot).background--
                else pools.values.firstOrNull { slot in it.slots }?.usedAt = now()
                release(slot as Slot)
            }
        }
    }

    /**
     * Runs [block] on a connection. One that is cut is replaced at once and [block] is done again, so it must be safe to
     * repeat unless [repeatable] is false. What the person waits for ([RemoteTurn.First]) is also tried again a little
     * later before it fails; the rest fails, and whoever asked can wait with [awaitAnswer]. [turn] says who gets the next connection that
     * is free: a folder that the person opens goes before the thumbnails and covers that were waiting.
     */
    fun <T> use(
        connectionId: String,
        repeatable: Boolean = true,
        turn: RemoteTurn = RemoteTurn.Normal,
        /** For later: it does not count as something that others have to wait for in [awaitQuiet]. */
        background: Boolean = false,
        /**
         * The app does it by itself: it waits while the app is not in use, and if the person leaves halfway it is done
         * again when they are back. [block] has to be safe to repeat.
         */
        ownWork: Boolean = false,
        /** What it is for, where the person can see what goes to and from the servers. */
        task: RemoteTask? = null,
        block: (RemoteBrowser) -> T,
    ): T =
        if (ownWork) inUse.whileInUse { useNow(connectionId, repeatable, turn, background, ownWork = true, task, block) }
        else useNow(connectionId, repeatable, turn, background, ownWork = false, task, block)

    private fun <T> useNow(
        connectionId: String, repeatable: Boolean, turn: RemoteTurn, background: Boolean, ownWork: Boolean, task: RemoteTask?,
        block: (RemoteBrowser) -> T,
    ): T =
        go(connectionId, turn, large = false, ownWork, repeatable, task) {
            if (background) it.forLater()
            block(it.browser)
        }

    /** The same for a whole file. With [ownWork] it fails while the app is not in use: see [lease]. */
    fun <T> useLarge(
        connectionId: String, turn: RemoteTurn, large: Boolean, ownWork: Boolean, task: RemoteTask? = null, block: (RemoteBrowser) -> T,
    ): T =
        go(connectionId, turn, large, ownWork, repeatable = true, task) { block(it.browser) }

    private fun <T> go(
        connectionId: String, turn: RemoteTurn, large: Boolean, ownWork: Boolean, repeatable: Boolean, task: RemoteTask?, block: (Lease) -> T,
    ): T {
        val person = turn == RemoteTurn.First
        val thumbnail = !person && task?.activity == RemoteActivity.Thumbnails
        var cuts = 0
        var waited = 0
        while (true) {
            val lease =
                try {
                    lease(connectionId, turn, large, ownWork, task)
                } catch (error: RemoteStorageException) {
                    if (!error.isLost || !person || waited == patience.size) throw error
                    waitBlocking(connectionId, patience[waited++], ownWork)
                    continue
                }
            lease.use {
                // A thumbnail on a connection that does one thing at a time gives it back for what the person opens,
                // and is done again afterwards.
                val giving = if (thumbnail && !lease.browser.concurrent) Giving(it, connectionId) else null
                try {
                    val made = block(if (giving == null) it else Lease(it.slot, giving, it.reused, false, false))
                    // A reader that swallows the interruption makes an empty picture of it, which does not count.
                    if (giving?.gave != true) {
                        lock.withLock { served(connectionId, lease.slot as Slot) }
                        return made
                    }
                } catch (error: IOException) {
                    if (giving?.gave == true) return@use
                    if (!lost(connectionId, lease, error) || !repeatable || cuts == if (person) PersonCuts else Cuts) throw error
                    cuts++
                }
            }
        }
    }

    /** Stops a thumbnail before its next piece when what the person opens has no other way in. */
    private inner class Giving(private val lease: Lease, private val connectionId: String) : RemoteBrowser by lease.browser {
        @Volatile
        var gave = false
            private set

        private fun check() {
            if (!gave && !personWaits(connectionId)) return
            gave = true
            throw RemoteStorageException(RemoteFailure.CANCELLED)
        }

        override fun open(path: RemotePath): RemoteReadable {
            check()
            val file = lease.browser.open(path)
            return object : RemoteReadable by file {
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    check()
                    return file.read(position, buffer, offset, length)
                }
            }
        }
    }

    /** Whether what the person opens waits for a connection to [connectionId] and no new one will open for it. */
    fun personWaits(connectionId: String): Boolean {
        val most = limit(connectionId)
        return lock.withLock {
            val pool = pools[connectionId] ?: return false
            pool.waiting[RemoteTurn.First.ordinal] > 0 && (pool.single || pool.slots.size >= hardMost(most) + 1)
        }
    }

    /** How many connections thumbnails have at once where each does one thing at a time. */
    private fun oneByOne(most: Int) = if (most > 0) most else RemotePace.Calm

    /** And everything but what the person opens, which gets one more. */
    private fun hardMost(most: Int) = maxOf(maxExclusive, oneByOne(most) + 1)

    /** Whether the server was turned away the last time for who it says it is, so that the person has to look. */
    fun identityInQuestion(connectionId: String): Boolean =
        lock.withLock {
            val failure = pools[connectionId]?.failure?.failure
            failure == RemoteFailure.IDENTITY_CHANGED || failure == RemoteFailure.IDENTITY_REQUIRED
        }

    /** Whether [connectionId] does one thing at a time on each connection, as far as the open ones tell. */
    fun isOneByOne(connectionId: String): Boolean =
        lock.withLock { pools[connectionId]?.slots?.let { it.isNotEmpty() && it.none { slot -> slot.browser.concurrent } } == true }

    fun thumbnailsOneByOne(connectionId: String): Int = oneByOne(limit(connectionId))

    /**
     * The person chose another number: waiting threads look again, and a server that said no may be asked once more.
     * Connections over the new number are closed, at once where nothing goes on and else when it ends.
     */
    fun limitsChanged() {
        lock.withLock {
            pools.forEach { (id, pool) ->
                pool.single = false
                pool.trim(limit(id))
            }
            changed.signalAll()
            moves.update { it + 1 }
        }
    }

    /** With the lock. [most] is what the person chose for thumbnails, 0 for automatic. */
    private fun Pool.trim(most: Int) {
        slots.forEach { it.surplus = false }
        val first = slots.firstOrNull() ?: return
        // Where each does one thing, as many as can be opened; where several share one, the ones for thumbnails and one apart.
        val keep =
            when {
                !first.browser.concurrent -> hardMost(most)
                first.browser.manyConnections -> return
                most > 0 -> most + 1
                else -> maxShared
            }
        if (slots.size <= keep) return
        // The person's own stays, or one that is free for them; then what is busy, so that as little as can be is cut short.
        val theirs = slots.firstOrNull { it.users > it.thumbnails } ?: slots.firstOrNull { it.users == 0 }
        val rest = slots.filter { it !== theirs }.sortedByDescending { it.users > 0 }
        val over = (listOfNotNull(theirs) + rest).drop(keep)
        over.forEach { slot ->
            if (slot.users > 0) slot.surplus = true
            else {
                slots.remove(slot)
                reaper.execute(slot::close)
            }
        }
    }

    /** With the lock. */
    private fun served(connectionId: String, slot: Slot) {
        slot.served = true
        pools[connectionId]?.takeIf { slot in it.slots }?.useless = 0
    }

    /** Whether [error] is of the connection, which nobody else gets then, and not of what was asked for. */
    private fun lost(connectionId: String, lease: Lease, error: IOException): Boolean =
        lock.withLock {
            val slot = lease.slot as Slot
            val remote = error as? RemoteStorageException
            val lost =
                slot.replaced || remote?.isLost == true ||
                    (!lease.browser.connected || lease.browser.lostByAsking) && remote?.failure != RemoteFailure.CANCELLED
            if (!lost) {
                // It said no, but it answered.
                if (remote != null && remote.failure != RemoteFailure.CANCELLED) served(connectionId, slot)
                return false
            }
            log(
                "Connection lost: ${error.told()}; ${slot.users} in it, open for ${now() - slot.openedAt} ms, " +
                    (if (slot.served) "had worked" else "never worked") + (if (lease.browser.connected) ", silent" else "") +
                    (if (slot.replaced) ", other network" else "") + (if (hasNetwork()) "" else ", no network")
            )
            val pool = pools[connectionId]
            if (pool != null && pool.slots.remove(slot)) {
                retire(slot)
                // A server that lets everybody in and then says nothing is not there either.
                if (!slot.served && !slot.replaced && !lease.browser.lostByAsking && ++pool.useless >= Useless) {
                    pool.failed(RemoteStorageException(RemoteFailure.CONNECTION, cause = error))
                }
            }
            true
        }

    private fun IOException.told() = (this as? RemoteStorageException)?.let { it.detail ?: it.failure.name } ?: javaClass.simpleName

    /** With the lock. The last one who holds it closes it. */
    private fun retire(slot: Slot) {
        slot.orphan = true
        if (slot.users > 0) retired += slot else reaper.execute(slot::close)
    }

    /** With the lock. */
    private fun Pool.failed(error: RemoteStorageException) {
        failure = error
        failedAt = now()
        if (!error.isLost) return
        failures++
        useless = 0
    }

    /** With the lock. How much longer the app leaves it alone by itself. */
    private fun Pool.left(): Long = failedAt + waits[(failures - 1).coerceIn(waits.indices)] - now()

    /** Less when the person asks again, the network changes or the app is left. */
    private fun waitBlocking(connectionId: String, millis: Long, ownWork: Boolean, stopped: () -> Boolean = { false }) {
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis)
        lock.withLock {
            while (pools[connectionId]?.failure != null && !closed && !(ownWork && !inUse.now) && !stopped()) {
                val left = until - System.nanoTime()
                if (left <= 0) return
                changed.awaitNanos(left)
            }
        }
    }

    /** For who keeps a [lease] and tries again by itself: the same as [use] does between two tries. [wake] looks at [stopped] again. */
    internal fun awaitRetry(connectionId: String, millis: Long, stopped: () -> Boolean) = waitBlocking(connectionId, millis, ownWork = false, stopped)

    internal fun wake() = lock.withLock { changed.signalAll() }

    /** Whether [error] was of the connection of [lease], which nobody else gets then. */
    internal fun wasCut(connectionId: String, lease: Lease, error: IOException): Boolean = lost(connectionId, lease, error)

    internal fun worked(connectionId: String, lease: Lease) = lock.withLock { served(connectionId, lease.slot as Slot) }

    /** Changes each time the server lets us in. */
    fun entered(connectionId: String): Int = lock.withLock { pools[connectionId]?.entered ?: 0 }

    /** Whether the last thing known of this server is that it does not answer. */
    fun isGone(connectionId: String): Boolean = lock.withLock { pools[connectionId]?.failure?.isLost == true }

    /**
     * Waits until it is worth asking a server that did not answer again: each time longer, at once when it answers to
     * somebody else or the network changes, and without a network a long time. For what the app does by itself, after
     * it failed. It does not connect.
     */
    suspend fun awaitAnswer(connectionId: String, task: RemoteTask? = null) {
        // While it waits it uses no connection, and it is still something that is wanted from the server.
        var waiting: RemoteTrafficBook.Use? = null
        try {
            while (true) {
                inUse.await()
                val seen = moves.value
                val left =
                    lock.withLock {
                        val pool = pools[connectionId]
                        if (pool?.failure?.isLost != true) return
                        if (hasNetwork()) pool.left() else maxOf(pool.left(), pool.failedAt + waits.last() - now())
                    }
                if (left <= 0) return
                if (waiting == null && task != null) waiting = traffic?.begin(connectionId, task)
                withTimeoutOrNull(left) { moves.first { it != seen } }
            }
        } finally {
            waiting?.end()
        }
    }

    /**
     * The phone went over to another network. What was waiting to try again does it now, and the connections over the old
     * one are not given to anybody else. They are closed at once when that network is [gone], and else as soon as what
     * cannot be repeated ends.
     */
    fun networkChanged(gone: Boolean) {
        lock.withLock {
            for (pool in pools.values) {
                if (pool.failure?.isLost == true) pool.failure = null
                pool.failures = 0
                pool.useless = 0
                pool.single = false
                pool.connecting?.let {
                    pool.connecting = null
                    replaced += it
                    reaper.execute(it::cancel)
                }
                pool.slots.forEach { slot ->
                    slot.replaced = true
                    slot.orphan = true
                    if (slot.users > 0) retired += slot
                    if (gone || slot.users == slot.ownWork) reaper.execute(slot::close)
                }
                pool.slots.clear()
            }
            changed.signalAll()
            moves.update { it + 1 }
        }
    }

    /**
     * Waits until nothing on screen, no open folder and none of what is loaded ahead of it has used this server for a
     * moment. For what is read for later, before each piece of it and without holding anything meanwhile.
     */
    suspend fun awaitQuiet(connectionId: String) {
        while (true) {
            inUse.await()
            val seen = moves.value
            // Null when something uses it, and else how long it has been free.
            val free =
                lock.withLock {
                    val pool = pools[connectionId] ?: return
                    if (pool.isBusy()) null else pool.usedAt?.let { now() - it } ?: return
                }
            if (free == null) moves.first { it != seen } else if (free >= QuietMillis) return else delay(QuietMillis - free)
        }
    }

    /**
     * [large] for going through a whole file, which can take long. With [ownWork] it fails while the app is not in use,
     * and the connection may be closed when the person leaves: see [use] for the ones that go on by themselves.
     */
    fun lease(
        connectionId: String, turn: RemoteTurn = RemoteTurn.Normal, large: Boolean = false, ownWork: Boolean = false, task: RemoteTask? = null,
    ): Lease {
        val counted = traffic?.begin(connectionId, task)
        try {
            return leaseNow(connectionId, turn, large, ownWork, turn != RemoteTurn.First && task?.activity == RemoteActivity.Thumbnails, counted)
        } catch (error: Throwable) {
            counted?.end()
            throw error
        }
    }

    private fun leaseNow(
        connectionId: String, turn: RemoteTurn, large: Boolean, ownWork: Boolean, thumbnails: Boolean, counted: RemoteTrafficBook.Use?,
    ): Lease {
        val meter = traffic?.meter(connectionId)
        val cancellation = RemoteCancellation(meter?.count)
        val most = limit(connectionId)
        reserve(connectionId, turn, large, ownWork, thumbnails, most, cancellation, counted)?.let { return it }
        // Opening the connection is part of what it takes.
        if (meter != null) counted?.attach(meter)
        val result = runCatching { connect(connectionId, cancellation) }
        lock.withLock {
            val pool = pools.getOrPut(connectionId, ::Pool)
            val current = pool.connecting === cancellation
            if (current) pool.connecting = null
            changed.signalAll()
            if (replaced.remove(cancellation)) {
                result.getOrNull()?.let { reaper.execute(Slot(it, cancellation, 0)::close) }
                return@withLock null
            }
            val browser =
                result.getOrElse { error ->
                    val failure =
                        error as? RemoteStorageException
                            ?: RemoteStorageException(RemoteFailure.CONNECTION, cause = error)
                    if (current && failure.failure != RemoteFailure.CANCELLED && pool.slots.any { it.browser.connected }) {
                        // What there is goes on, and it is not tried again by itself, whatever the server said.
                        pool.single = true
                        return@getOrElse null
                    }
                    if (current && failure.failure != RemoteFailure.CANCELLED) {
                        pool.failed(failure)
                        log("No connection: ${failure.told()}; try ${pool.failures}" + if (hasNetwork()) "" else ", no network")
                        moves.update { it + 1 }
                    }
                    throw failure
                }
            if (browser == null) return@withLock null
            val slot = Slot(browser, cancellation, now(), meter)
            if (!current || closed) {
                slot.close()
                throw RemoteStorageException(RemoteFailure.CANCELLED)
            }
            if (pool.failure?.isLost == true) mutableReturns.update { it + 1 }
            pool.failure = null
            pool.failures = 0
            pool.entered++
            moves.update { it + 1 }
            slot.users = 1
            if (large) slot.large = 1
            if (ownWork) slot.ownWork = 1
            if (thumbnails) slot.thumbnails = 1
            pool.slots += slot
            if (limit(connectionId) != most) pool.trim(limit(connectionId))
            return Lease(slot, counted?.around(browser) ?: browser, reused = false, large, ownWork, counted, thumbnails)
        }
        return leaseNow(connectionId, turn, large, ownWork, thumbnails, counted)
    }

    /**
     * The shared connection for this, or null when it is better to open another one. Whole files have the last one for
     * them, and nothing else goes there while it is in use.
     */
    private fun Pool.shared(large: Boolean): Slot? {
        val open = slots.filter { it.browser.concurrent && !it.surplus }
        val best = open.minWithOrNull(compareBy({ if (large) it.users - it.large else it.large }, { it.users })) ?: return null
        val more = !single && connecting == null && slots.size < maxShared && !best.browser.manyConnections
        val crowded = if (large) best.users > best.large || open.size == 1 && maxShared > 1 else best.large > 0 || best.users >= CrowdedUsers && open.size < maxShared - 1
        return best.takeUnless { more && crowded }
    }

    /** What to do for one more: use [slot], or else [open] a connection, or else wait. */
    private class Pick(val slot: Slot? = null, val open: Boolean = false)

    /** With the lock. [most] is what the person chose for thumbnails, 0 for automatic. */
    private fun Pool.pick(turn: RemoteTurn, large: Boolean, thumbnails: Boolean, most: Int): Pick {
        val shared = slots.filter { it.browser.concurrent && !it.surplus }
        if (shared.isEmpty()) {
            val taken = slots.sumOf { it.thumbnails } + if (connecting != null && connectingThumbnails) 1 else 0
            if (thumbnails && slots.isNotEmpty() && taken >= oneByOne(most)) return Pick()
            slots.firstOrNull { it.users == 0 && nobodyBefore(turn) }?.let { return Pick(it) }
            // One is free but someone waits who goes first, as a tile on screen before what is saved ahead.
            if (thumbnails && slots.any { it.users == 0 }) return Pick()
            // One more than that only for the person, when thumbnails hold some of them.
            val room = if (turn == RemoteTurn.First && slots.any { it.thumbnails > 0 }) hardMost(most) + 1 else hardMost(most)
            return Pick(open = connecting == null && (slots.isEmpty() || !single && slots.size < room))
        }
        // One client that opens as many as it is asked for: what is counted is what asks at once.
        if (most > 0 && shared.first().browser.manyConnections) {
            return if (thumbnails && shared.sumOf { it.thumbnails } >= most) Pick() else Pick(shared.minBy { it.users })
        }
        // Automatic.
        if (most == 0) return shared(large)?.let(::Pick) ?: Pick(open = connecting == null)
        // [most] connections for thumbnails, and one apart for the rest, so that what the person opens does not queue.
        val mayGrow = !single && connecting == null && slots.size < most + 1
        val (theirs, spare) = shared.partition { it.thumbnails > 0 }
        if (thumbnails) {
            val least = theirs.minByOrNull { it.users }
            if (theirs.size < most && theirs.all { it.users > 0 }) {
                if (spare.size >= 2) return Pick(spare.minBy { it.users })
                if (mayGrow) return Pick(open = true)
            }
            return Pick(least ?: spare.minByOrNull { it.users })
        }
        spare.minWithOrNull(compareBy({ it.large }, { it.users }))?.let { return Pick(it) }
        return if (mayGrow) Pick(open = true) else Pick(shared.minBy { it.users })
    }

    /** One that is open, or null when it is this thread that has to connect, with [cancellation]. */
    private fun reserve(
        connectionId: String, turn: RemoteTurn, large: Boolean, ownWork: Boolean, thumbnails: Boolean, most: Int,
        cancellation: RemoteCancellation, counted: RemoteTrafficBook.Use?,
    ): Lease? {
        lock.withLock {
            var queued: Pool? = null
            fun Pool.connect() {
                connecting = cancellation
                connectingOwnWork = ownWork
                connectingThumbnails = thumbnails
            }
            try {
                while (true) {
                    if (closed || ownWork && !inUse.now) throw RemoteStorageException(RemoteFailure.CANCELLED)
                    val pool = pools.getOrPut(connectionId, ::Pool)
                    pool.dropDead()
                    pool.dropForgotten()
                    val pick = pool.pick(turn, large, thumbnails, most)
                    pick.slot?.let {
                        it.users++
                        if (large) it.large++
                        if (ownWork) it.ownWork++
                        if (thumbnails) it.thumbnails++
                        it.meter?.let { meter -> counted?.attach(meter) }
                        return Lease(it, counted?.around(it.browser) ?: it.browser, reused = true, large, ownWork, counted, thumbnails)
                    }
                    val hasShared = pool.slots.any { it.browser.concurrent }
                    if (pick.open && hasShared) {
                        pool.connect()
                        return null
                    }
                    pool.failure?.let { failure ->
                        // A wrong password is not tried again by itself: servers block whoever insists.
                        if (!hasShared && (!failure.isLost || turn != RemoteTurn.First && pool.left() > 0)) {
                            throw RemoteStorageException(failure.failure, failure.observedHostKey, failure)
                        }
                    }
                    if (pick.open) {
                        pool.connect()
                        return null
                    }
                    if (queued !== pool) {
                        queued?.let { it.waiting[turn.ordinal]-- }
                        pool.waiting[turn.ordinal]++
                        queued = pool
                        // Who holds a connection that the person could have has to hear of it.
                        if (turn == RemoteTurn.First) changed.signalAll()
                    }
                    changed.await()
                }
            } finally {
                queued?.let {
                    it.waiting[turn.ordinal]--
                    changed.signalAll()
                }
            }
        }
    }

    /** Whether this server takes several requests at once over one connection. Connects if needed. */
    fun concurrent(connectionId: String): Boolean = use(connectionId, ownWork = true) { it.concurrent }

    /**
     * The person left: what nobody needs is closed at once, also under what the app was doing by itself. A connection
     * that something of the person uses too stays until that ends.
     */
    private fun leave() {
        lock.withLock {
            for (pool in pools.values) {
                if (pool.connecting != null && pool.connectingOwnWork) {
                    val connecting = pool.connecting!!
                    pool.connecting = null
                    reaper.execute(connecting::cancel)
                }
                val done = pool.slots.filter { it.users == it.ownWork }
                pool.slots.removeAll(done)
                done.forEach { reaper.execute(it::close) }
            }
            retired.filter { it.users == it.ownWork }.forEach { reaper.execute(it::close) }
            changed.signalAll()
            moves.update { it + 1 }
        }
    }

    init {
        inUse.onLeave(::leave)
    }

    /** Whether there is a connection open now, without making one. */
    fun connected(connectionId: String): Boolean =
        lock.withLock { pools[connectionId]?.slots?.any { it.browser.connected } == true }

    /** How many are open, to one server or to all of them. */
    fun open(connectionId: String?): Int =
        lock.withLock { pools.entries.sumOf { (id, pool) -> if (connectionId == null || id == connectionId) pool.slots.count { it.browser.connected } else 0 } }

    /** Which orders this server can give. It never connects: it is what was seen the last time a folder was listed. */
    fun serverSort(connectionId: String): RemoteServerSort = sorts[connectionId] ?: RemoteServerSort.Unknown

    internal fun sortsBy(connectionId: String, orders: Set<RemoteOrder.By>) {
        sorts[connectionId] =
            when {
                orders.isEmpty() -> RemoteServerSort.None
                RemoteOrder.By.Name in orders -> RemoteServerSort.Ls
                else -> RemoteServerSort.LsNoNatural
            }
    }

    /** Forgets a failed attempt, for "Try again" and after the connection was edited. */
    fun retry(connectionId: String) =
        lock.withLock {
            pools[connectionId]?.failure = null
            pools[connectionId]?.failures = 0
            pools[connectionId]?.useless = 0
            pools[connectionId]?.single = false
            changed.signalAll()
            moves.update { it + 1 }
        }

    /** Ends everything that is using this server. */
    fun disconnect(connectionId: String) {
        val pool = lock.withLock { pools.remove(connectionId).also { changed.signalAll() } } ?: return
        pool.connecting?.cancel()
        pool.slots.forEach(Slot::close)
    }

    override fun close() {
        val all =
            lock.withLock {
                closed = true
                pools.values.toList().also {
                    pools.clear()
                    changed.signalAll()
                }
            }
        all.forEach { pool ->
            pool.connecting?.cancel()
            pool.slots.forEach(Slot::close)
        }
        reaper.shutdownNow()
    }

    private fun release(slot: Slot) {
        slot.users--
        slot.idleSince = now()
        slot.freeSince = awake()
        if (slot.users == 0) retired -= slot
        changed.signalAll()
        moves.update { it + 1 }
        if (slot.users > 0 || closed) return
        if (slot.surplus) {
            pools.values.forEach { it.slots.remove(slot) }
            reaper.execute(slot::close)
            return
        }
        if (slot.orphan) reaper.execute(slot::close)
        else reaper.schedule(::closeIdle, idleMillis + 50, TimeUnit.MILLISECONDS)
    }

    internal fun closeIdle() {
        val idle =
            lock.withLock {
                pools.values.flatMap { pool ->
                    pool.slots
                        .filter { it.users == 0 && now() - it.idleSince >= idleMillis }
                        .also(pool.slots::removeAll)
                        .also { if (pool.slots.isEmpty()) pool.single = false }
                }
            }
        idle.forEach(Slot::close)
    }

    private companion object {
        /** Longer than what passes between one thumbnail and the next. */
        const val QuietMillis = 300L

        /** From this many at once on, small things are shared out among more connections. */
        const val CrowdedUsers = 2

        /** How many times something is done again at once when its connection is cut. */
        const val Cuts = 2
        const val PersonCuts = 4

        /** This many connections in a row that did not work are a server that is not there. */
        const val Useless = 3

        /** A connection that is to be closed is a little late. */
        const val Late = 5_000L
    }

    private fun Pool.dropDead() {
        val dead = slots.filter { it.users == 0 && !it.browser.connected }
        slots.removeAll(dead)
        dead.forEach { reaper.execute(it::close) }
        // A shared connection that died while others still hold it must not be handed out again.
        slots.removeAll { slot -> (slot.browser.concurrent && !slot.browser.connected).also { if (it) retire(slot) } }
    }

    /**
     * The phone slept with it open, so nobody closed it. The server or a router may have done so, and it would take half
     * a minute without an answer to know.
     */
    private fun Pool.dropForgotten() {
        val old = slots.filter { it.users == 0 && awake() - it.freeSince >= idleMillis + Late }
        slots.removeAll(old)
        old.forEach { reaper.execute(it::close) }
    }
}
