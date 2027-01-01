package com.librestatic.lightforge.feature.remotealbums

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.librestatic.lightforge.core.remotestorage.RemoteTrafficCount
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** What something wants a server for. */
data class RemoteTask(val activity: RemoteActivity, val folder: RemotePath? = null)

/** What the rest of the app knows of its work with the servers, only asked while somebody looks. */
interface RemoteProgress {
    /** Open now, to one server or to all of them. */
    fun connections(connectionId: String?): Int

    fun isGone(connectionId: String): Boolean

    /** What has a beginning and an end, or waits. */
    fun work(): List<RemoteWork>

    /** How many files of what the person sends, saves or changes are done, and of how many. */
    fun transfer(): RemoteTransferState?

    val slowed: RemoteSlowed?
}

/**
 * Counts what goes to and from the servers, and what for. The bytes are the ones of each connection. When several
 * things share one, each gets what it read or wrote, and what is left goes to the ones that cannot tell how much they
 * used, as reading a folder; so what is counted for each is always, together, what went through.
 *
 * Nothing here wakes up by itself: it counts when something begins, ends or has moved bytes for a second.
 */
class RemoteTrafficBook(
    private val file: File?,
    private val network: () -> RemoteNetworkKind?,
    private val inUse: RemoteInUse = RemoteInUse(),
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val nanos: () -> Long = System::nanoTime,
    /** Writes the file from another thread. */
    private val later: (() -> Unit) -> Unit = { it() },
) : RemoteStatistics {
    /** One connection. */
    inner class Meter internal constructor(internal val connectionId: String, internal val fixed: Boolean = false) {
        val count = RemoteTrafficCount { moved(this) }
        internal val uses = ArrayList<Use>()
        internal var received = 0L
        internal var sent = 0L
        internal var movedAt = nanos()
    }

    /** Something that uses a server, from when it asks for a connection until it gives it back. */
    inner class Use internal constructor(internal val row: Row) {
        internal var meter: Meter? = null
        internal val received = AtomicLong()
        internal val sent = AtomicLong()

        /** From here on what goes through [next] can be for this. */
        fun attach(next: Meter) = synchronized(lock) {
            if (meter === next) return
            leave()
            settle(next)
            // Before it moves anything: a change that nobody told would come too late.
            if (kind == null || nanos() - kindAt > StaleNanos) readNetwork()
            meters += next
            next.uses += this
            meter = next
        }

        internal fun leave() {
            val last = meter ?: return
            settle(last)
            last.uses -= this
            meter = null
            drop(last)
        }

        fun end() = synchronized(lock) {
            leave()
            uses -= this
            if (watching.get() > 0) ended[row] = nanos()
        }

        fun around(browser: RemoteBrowser): RemoteBrowser = Counted(browser, this)
    }

    internal data class Row(val connectionId: String, val albumId: String, val folder: RemotePath?, val activity: RemoteActivity)

    private data class Key(val connectionId: String, val albumId: String, val network: RemoteNetworkKind, val activity: RemoteActivity)

    private data class DayKey(val day: Long, val connectionId: String, val albumId: String, val network: RemoteNetworkKind)

    private class Sum(var received: Long = 0, var sent: Long = 0) {
        fun add(received: Long, sent: Long) {
            this.received += received
            this.sent += sent
        }

        fun toTraffic() = RemoteTraffic(received, sent)
    }

    private val lock = Any()
    private val meters = LinkedHashSet<Meter>()
    private val uses = LinkedHashSet<Use>()

    /** What ended a moment ago, so that short things can be seen. */
    private val ended = HashMap<Row, Long>()
    private val watching = AtomicInteger()

    private var loaded = false
    private val since = HashMap<RemoteNetworkKind, Long>()
    private val totals = HashMap<Key, Sum>()
    private val days = HashMap<DayKey, Sum>()

    /** Since the app started, for the speed. It never goes back. */
    private val passed = HashMap<Pair<String, String>, Sum>()
    private var changes = 0L
    private var savedChanges = 0L
    private var savedAt = nanos()
    private var saving = false
    private var kind: RemoteNetworkKind? = null
    private var kindAt = 0L

    /** The albums there are, or null while it is not known. */
    private var albums: Set<String>? = null
    private val gone = HashSet<String>()

    /** The album that a folder is in: the innermost one. */
    @Volatile var albumOf: (connectionId: String, folder: RemotePath) -> String = { _, _ -> RemoteScope.NoAlbum }

    @Volatile var progress: RemoteProgress? = null

    init {
        inUse.onLeave { later(::save) }
    }

    fun meter(connectionId: String) = Meter(connectionId)

    /** For a connection that only does backups, until it closes. */
    fun backup(connectionId: String): RemoteTrafficCount = only(connectionId, RemoteActivity.Backups)

    /** For the connection that only checks a server while it is added: of no album, and not a backup. */
    fun setup(connectionId: String): RemoteTrafficCount = only(connectionId, RemoteActivity.Other)

    private fun only(connectionId: String, activity: RemoteActivity): RemoteTrafficCount =
        Meter(connectionId, fixed = true).also {
            it.uses += Use(Row(connectionId, RemoteScope.NoAlbum, null, activity))
            synchronized(lock) { meters += it }
        }.count

    fun begin(connectionId: String, task: RemoteTask?): Use {
        val album = task?.folder?.let { albumOf(connectionId, it) } ?: RemoteScope.NoAlbum
        val use = Use(Row(connectionId, album, task?.folder, task?.activity ?: RemoteActivity.Other))
        synchronized(lock) { uses += use }
        return use
    }

    private fun moved(meter: Meter) {
        synchronized(lock) {
            meters += meter
            settle(meter)
            drop(meter)
            // Nobody will say later that the person left.
            if (!meter.count.open && !inUse.now) saveSoon()
        }
    }

    /** With the lock. It comes back if it moves again. */
    private fun drop(meter: Meter) {
        if (!meter.count.open && (meter.uses.isEmpty() || meter.fixed && nanos() - meter.movedAt > ShownNanos)) meters -= meter
    }

    /** What went through until now is of the network of until now. */
    fun networkChanged() = synchronized(lock) {
        meters.forEach(::settle)
        readNetwork()
    }

    /** With the lock. */
    private fun readNetwork() {
        // Without any, what is still on its way is of the last one.
        network()?.let { kind = it }
        kindAt = nanos()
    }

    /** With the lock. */
    private fun settle(meter: Meter) {
        val received = meter.count.receivedBytes - meter.received
        val sent = meter.count.sentBytes - meter.sent
        if (received == 0L && sent == 0L) return
        meter.received += received
        meter.sent += sent
        meter.movedAt = nanos()
        load()
        if (kind == null || nanos() - kindAt > StaleNanos) readNetwork()
        val uses = meter.uses
        if (uses.isEmpty()) add(Row(meter.connectionId, RemoteScope.NoAlbum, null, RemoteActivity.Other), received, sent)
        else {
            val open = BooleanArray(uses.size) { uses[it].row.activity in Untold }
            val receivedEach = share(received, LongArray(uses.size) { uses[it].received.getAndSet(0) }, open)
            val sentEach = share(sent, LongArray(uses.size) { uses[it].sent.getAndSet(0) }, open)
            uses.forEachIndexed { index, use -> add(use.row, receivedEach[index], sentEach[index]) }
        }
        changes++
        if (nanos() - kindAt > FreshNanos) readNetwork()
        if (nanos() - savedAt > SaveNanos) saveSoon()
    }

    /** With the lock. */
    private fun add(row: Row, received: Long, sent: Long) {
        if (received == 0L && sent == 0L) return
        val (connectionId, albumId) = place(row.connectionId, row.albumId)
        val network = kind ?: RemoteNetworkKind.Other
        passed.getOrPut(connectionId to albumId) { Sum() }.add(received, sent)
        totals.getOrPut(Key(connectionId, albumId, network, row.activity)) { Sum() }.add(received, sent)
        days.getOrPut(DayKey(today(), connectionId, albumId, network)) { Sum() }.add(received, sent)
    }

    private fun place(connectionId: String, albumId: String): Pair<String, String> =
        when {
            connectionId in gone -> RemoteScope.Removed to RemoteScope.Removed
            albumId == RemoteScope.NoAlbum || albums?.contains(albumId) != false -> connectionId to albumId
            else -> connectionId to RemoteScope.Removed
        }

    private fun today() = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate().toEpochDay()

    /** These are all the albums there are now: what the others used stays under their server. */
    fun albums(ids: Set<String>) = synchronized(lock) {
        if (albums == ids) return
        albums = ids
        again()
    }

    /** It is not in the app any more. What it used stays in the total. */
    fun forgetServer(connectionId: String) {
        synchronized(lock) {
            meters.forEach(::settle)
            gone += connectionId
            again()
        }
        save()
    }

    /** With the lock. Puts everything where it belongs now. */
    private fun again() {
        load()
        var moved = false
        fun <K> HashMap<K, Sum>.move(to: (K) -> K) {
            for (key in keys.toList()) {
                val next = to(key)
                if (next == key) continue
                val sum = remove(key)!!
                getOrPut(next) { Sum() }.add(sum.received, sum.sent)
                moved = true
            }
        }
        passed.move { place(it.first, it.second) }
        totals.move { key -> place(key.connectionId, key.albumId).let { key.copy(connectionId = it.first, albumId = it.second) } }
        days.move { key -> place(key.connectionId, key.albumId).let { key.copy(connectionId = it.first, albumId = it.second) } }
        if (moved) changes++
    }

    // What is seen

    override fun live(scope: RemoteScope): Flow<RemoteLiveStatistics> =
        flow {
            watching.incrementAndGet()
            try {
                // How much had passed at each moment.
                val moments = ArrayDeque<Pair<Long, RemoteTraffic>>()
                val seconds = ArrayDeque<RemoteTraffic>()
                var second = nanos() to passed(scope)
                while (true) {
                    val at = nanos()
                    val sum = passed(scope)
                    moments += at to sum
                    while (moments.size > 1 && at - moments[1].first >= SmoothNanos) moments.removeFirst()
                    if (at - second.first >= SecondNanos) {
                        seconds += sum - second.second
                        second = at to sum
                        if (seconds.size > Seconds) seconds.removeFirst()
                    }
                    val (from, before) = moments.first()
                    val progress = progress
                    emit(
                        RemoteLiveStatistics(
                            speed = if (at == from) RemoteTraffic() else (sum - before).perSecond(at - from),
                            recent = seconds.toList(),
                            network = network(),
                            connections = progress?.connections(scope.connectionId) ?: 0,
                            work = work(scope),
                            slowed = progress?.slowed,
                            sinceOpened = sum,
                        )
                    )
                    delay(TickMillis)
                }
            } finally {
                if (watching.decrementAndGet() == 0) synchronized(lock) { ended.clear() }
            }
        }.conflate().flowOn(Dispatchers.IO)

    private operator fun RemoteTraffic.minus(other: RemoteTraffic) =
        RemoteTraffic((received - other.received).coerceAtLeast(0), (sent - other.sent).coerceAtLeast(0))

    private fun RemoteTraffic.perSecond(nanos: Long) =
        RemoteTraffic((received.toDouble() * SecondNanos / nanos).toLong(), (sent.toDouble() * SecondNanos / nanos).toLong())

    private fun RemoteScope.has(connectionId: String, albumId: String) =
        (this.connectionId == null || this.connectionId == connectionId) && (this.albumId == null || this.albumId == albumId)

    private fun passed(scope: RemoteScope): RemoteTraffic = synchronized(lock) {
        meters.toList().forEach {
            settle(it)
            drop(it)
        }
        // Something can be moved to "removed" meanwhile, so for one server this can go back once.
        passed.filterKeys { scope.has(it.first, it.second) }.values.map { it.toTraffic() }.sum()
    }

    internal fun work(scope: RemoteScope): List<RemoteWork> {
        val running = LinkedHashMap<Row, Int>()
        synchronized(lock) {
            ended.values.removeAll { nanos() - it > ShownNanos }
            ended.keys.forEach { running[it] = 0 }
            uses.forEach { running.merge(it.row, if (it.meter == null) 0 else 1, Int::plus) }
            meters.filter { it.fixed && nanos() - it.movedAt < ShownNanos }.forEach { meter -> meter.uses.forEach { running.merge(it.row, 1, Int::plus) } }
        }
        val progress = progress
        val rows = LinkedHashMap<Row, RemoteWork>()
        for ((row, now) in running) {
            // Also while another try is under way, and for what failed a moment ago.
            val gone = progress?.isGone(row.connectionId) == true
            rows[row] =
                RemoteWork(
                    row.connectionId, row.albumId, row.folder, row.activity, now, waiting = if (gone) RemoteWaiting.NotAnswering else null,
                )
        }
        for (work in progress?.work().orEmpty()) {
            val row = Row(work.connectionId, work.albumId, work.folder, work.activity)
            val now = rows[row]?.now ?: 0
            rows[row] = work.copy(now = now, waiting = work.waiting?.takeIf { now == 0 } ?: rows[row]?.waiting)
        }
        progress?.transfer()?.takeIf { !it.finished }?.let { transfer ->
            val activity =
                if (transfer.kind == RemoteTransferKind.Download || transfer.kind == RemoteTransferKind.Prepare) RemoteActivity.Downloads
                else RemoteActivity.Changes
            // Of which folder it is, only the connection says.
            rows.values.singleOrNull { it.activity == activity }?.let {
                rows[Row(it.connectionId, it.albumId, it.folder, it.activity)] = it.copy(done = transfer.index, total = transfer.count)
            }
        }
        return rows.values.filter { scope.has(it.connectionId, it.albumId) }
    }

    override fun history(scope: RemoteScope): Flow<RemoteHistory> =
        flow {
            var seen = -1L
            while (true) {
                val next =
                    synchronized(lock) {
                        load()
                        meters.forEach(::settle)
                        if (changes == seen) null else historyNow(scope).also { seen = changes }
                    }
                if (next != null) emit(next)
                delay(SecondMillis)
            }
        }.conflate().flowOn(Dispatchers.IO)

    /** With the lock. */
    private fun historyNow(scope: RemoteScope): RemoteHistory {
        val from = today() - Days
        return RemoteHistory(
            since = since.toMap(),
            totals =
                totals.filterKeys { scope.has(it.connectionId, it.albumId) }.map { (key, sum) ->
                    RemoteTotal(key.connectionId, key.albumId, key.network, key.activity, sum.toTraffic())
                },
            days =
                days.filterKeys { it.day > from && scope.has(it.connectionId, it.albumId) }.entries.groupBy { it.key.day }.toSortedMap()
                    .map { (day, all) ->
                        RemoteDay(
                            LocalDate.ofEpochDay(day),
                            all.groupBy { it.key.network }.mapValues { (_, of) -> of.map { it.value.toTraffic() }.sum() },
                        )
                    },
        )
    }

    override suspend fun reset(network: RemoteNetworkKind?) {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                load()
                meters.forEach(::settle)
                totals.keys.removeAll { network == null || it.network == network }
                days.keys.removeAll { network == null || it.network == network }
                for (kind in RemoteNetworkKind.entries) if (network == null || kind == network) since[kind] = now()
                changes++
            }
            save()
        }
    }

    // On the device

    /** With the lock. */
    private fun saveSoon() {
        if (saving || changes == savedChanges) return
        saving = true
        later(::save)
    }

    private val writing = Any()

    /** Writes what changed. Blocking. */
    fun save() {
        val file = file ?: return
        synchronized(writing) {
            val (bytes, version) =
                synchronized(lock) {
                    saving = false
                    savedAt = nanos()
                    meters.toList().forEach {
                        settle(it)
                        drop(it)
                    }
                    if (!loaded || changes == savedChanges) return
                    written() to changes
                }
            val next = File(file.parentFile, "${file.name}.new")
            try {
                file.parentFile!!.mkdirs()
                FileOutputStream(next).use {
                    it.write(bytes)
                    // The new name must not be there before what it holds.
                    it.fd.sync()
                }
                if (!next.renameTo(file)) throw IOException("Could not save the statistics")
                synchronized(lock) { savedChanges = version }
            } catch (_: IOException) {
                // Without room, it is tried again with the next ones.
                next.delete()
            }
        }
    }

    /** With the lock. */
    private fun written(): ByteArray {
        val from = today() - Days
        days.keys.removeAll { it.day <= from }
        val body = ByteArrayOutputStream()
        DataOutputStream(body).use { output ->
            output.writeInt(Version)
            output.writeInt(since.size)
            since.forEach { (network, at) ->
                output.writeUTF(network.name)
                output.writeLong(at)
            }
            output.writeInt(totals.size)
            totals.forEach { (key, sum) ->
                output.writeUTF(key.connectionId)
                output.writeUTF(key.albumId)
                output.writeUTF(key.network.name)
                output.writeUTF(key.activity.name)
                output.writeLong(sum.received)
                output.writeLong(sum.sent)
            }
            output.writeInt(days.size)
            days.forEach { (key, sum) ->
                output.writeLong(key.day)
                output.writeUTF(key.connectionId)
                output.writeUTF(key.albumId)
                output.writeUTF(key.network.name)
                output.writeLong(sum.received)
                output.writeLong(sum.sent)
            }
            output.writeLong(CRC32().apply { update(body.toByteArray()) }.value)
        }
        return body.toByteArray()
    }

    /** With the lock. */
    private fun load() {
        if (loaded) return
        loaded = true
        val bytes = runCatching { file?.takeIf { it.isFile }?.readBytes() }.getOrNull()
        if (bytes == null || !read(bytes)) {
            totals.clear()
            days.clear()
            since.clear()
        }
        for (kind in RemoteNetworkKind.entries) since.getOrPut(kind) { now() }
    }

    private fun read(bytes: ByteArray): Boolean =
        try {
            val end = bytes.size - Long.SIZE_BYTES
            val check = CRC32().apply { update(bytes, 0, maxOf(0, end)) }.value
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                if (end < 0 || DataInputStream(ByteArrayInputStream(bytes, end, Long.SIZE_BYTES)).readLong() != check || input.readInt() != Version) return false
                fun network() = input.readUTF().let { name -> RemoteNetworkKind.entries.firstOrNull { it.name == name } ?: RemoteNetworkKind.Other }
                repeat(input.readInt()) { since[network()] = input.readLong() }
                repeat(input.readInt()) {
                    val connectionId = input.readUTF()
                    val albumId = input.readUTF()
                    val network = network()
                    val activity = input.readUTF().let { name -> RemoteActivity.entries.firstOrNull { it.name == name } ?: RemoteActivity.Other }
                    totals.getOrPut(Key(connectionId, albumId, network, activity)) { Sum() }.add(input.readLong(), input.readLong())
                }
                repeat(input.readInt()) {
                    days.getOrPut(DayKey(input.readLong(), input.readUTF(), input.readUTF(), network())) { Sum() }.add(input.readLong(), input.readLong())
                }
            }
            true
        } catch (_: IOException) {
            false
        }

    /** Tells [use] how much of each file was read or written. */
    private class Counted(private val browser: RemoteBrowser, private val use: Use) : RemoteBrowser by browser {
        override fun open(path: RemotePath): RemoteReadable {
            val file = browser.open(path)
            return object : RemoteReadable by file {
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
                    file.read(position, buffer, offset, length).also { if (it > 0) use.received.addAndGet(it.toLong()) }
            }
        }

        override fun create(path: RemotePath): OutputStream =
            object : FilterOutputStream(browser.create(path)) {
                override fun write(byte: Int) {
                    out.write(byte)
                    use.sent.incrementAndGet()
                }

                override fun write(buffer: ByteArray, offset: Int, length: Int) {
                    out.write(buffer, offset, length)
                    use.sent.addAndGet(length.toLong())
                }

                // The one of the library hides what fails when the file is finished.
                override fun close() = out.close()
            }
    }

    companion object {
        private const val Version = 1
        private const val Days = 90
        private const val Seconds = 60
        private const val TickMillis = 500L
        private const val SecondMillis = 1_000L
        private const val SecondNanos = 1_000_000_000L
        private const val SmoothNanos = 3 * SecondNanos
        private const val SaveNanos = 30 * SecondNanos
        private const val ShownNanos = 1_500_000_000L

        /** The network is looked at again after this, and before counting if it was longer ago than [StaleNanos]. */
        private const val FreshNanos = 900_000_000L
        private const val StaleNanos = 1_500_000_000L

        /** They do not know how many bytes they take. */
        private val Untold = setOf(RemoteActivity.Folders, RemoteActivity.Search, RemoteActivity.Changes)

        /** Shares out [bytes] among who said that they used [claims] of them. The result adds up to [bytes]. */
        internal fun share(bytes: Long, claims: LongArray, untold: BooleanArray): LongArray {
            val claimed = claims.sum()
            val result = LongArray(claims.size)
            fun byClaims(all: Long) {
                var left = all
                for (index in claims.indices) result[index] += (all.toDouble() * claims[index] / claimed).toLong().coerceAtMost(left).also { left -= it }
                result[claims.indices.maxBy { claims[it] }] += left
            }
            fun evenly(all: Long, among: List<Int>) =
                among.forEachIndexed { place, index -> result[index] += all / among.size + if (place < all % among.size) 1 else 0 }
            if (claimed >= bytes && claimed > 0) {
                byClaims(bytes)
                return result
            }
            val silent = claims.indices.filter { untold[it] && claims[it] == 0L }
            claims.copyInto(result)
            when {
                silent.isNotEmpty() -> evenly(bytes - claimed, silent)
                claimed > 0 -> byClaims(bytes - claimed)
                else -> evenly(bytes, claims.indices.toList())
            }
            return result
        }

        @Volatile private var app: RemoteTrafficBook? = null

        /** The one of the app: also the backups count here, which can go on without any screen. */
        fun of(context: Context): RemoteTrafficBook =
            app ?: synchronized(this) {
                app ?: run {
                    val application = context.applicationContext
                    val writer =
                        ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { Thread(it, "remote-statistics").apply { isDaemon = true } }
                            .apply { allowCoreThreadTimeOut(true) }
                    RemoteTrafficBook(
                        File(application.noBackupFilesDir, "remote-statistics"), { networkOf(application) }, RemoteInUse.App, later = { writer.execute(it) },
                    ).also { app = it }
                }
            }

        /** With a VPN, the network under it: Android says it together. */
        private fun networkOf(context: Context): RemoteNetworkKind? {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val now = manager.activeNetwork?.let(manager::getNetworkCapabilities) ?: return null
            return kindOf(now::hasTransport, now.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING))
        }

        internal fun kindOf(has: (transport: Int) -> Boolean, home: Boolean): RemoteNetworkKind =
            when {
                has(NetworkCapabilities.TRANSPORT_ETHERNET) -> RemoteNetworkKind.Ethernet
                has(NetworkCapabilities.TRANSPORT_WIFI) -> RemoteNetworkKind.Wifi
                has(NetworkCapabilities.TRANSPORT_CELLULAR) -> if (home) RemoteNetworkKind.Mobile else RemoteNetworkKind.Roaming
                else -> RemoteNetworkKind.Other
            }
    }
}
