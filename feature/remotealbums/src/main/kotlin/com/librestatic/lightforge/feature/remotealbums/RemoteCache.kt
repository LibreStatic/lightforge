package com.librestatic.lightforge.feature.remotealbums

import java.io.Closeable
import java.io.File
import java.util.EnumMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Photos smaller than this are cheap enough to be kept complete before anybody opens them. */
const val SmallPhotoBytes = 100 * 1024L

/** What is kept on the device from the servers. */
enum class RemoteSaved { Thumbnails, Originals, VideoStarts }

data class RemoteCacheUse(val bytes: Map<RemoteSaved, Long> = emptyMap(), val smallPhotos: Int = 0) {
    val total: Long
        get() = bytes.values.sum()
}

/**
 * The one limit for everything kept from the servers. When it is reached, what was not seen for longest leaves
 * first, whatever it is. Without a limit nothing is ever removed by itself: saving is [paused] when the storage is almost
 * full.
 *
 * It only knows files of the app, named after [RemoteMediaRef.key]; nothing here can reach a server. What is held is
 * never removed. Blocking.
 */
class RemoteCache(
    limitBytes: Long?,
    /** What is free on the storage that holds the files. */
    private val freeBytes: () -> Long = { Long.MAX_VALUE },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Saved(val kind: RemoteSaved, val file: File, val length: Long, val seenAt: Long) {
        val key = file.name.substringBefore('.')
    }

    private val lock = Any()
    private val folders = EnumMap<RemoteSaved, File>(RemoteSaved::class.java)
    private val holders = HashMap<String, Set<String>>()
    private val temporary = HashMap<String, File>()
    private var reserved = 0L
    private val startedAt = System.currentTimeMillis()
    private val mutableUse = MutableStateFlow<RemoteCacheUse?>(null)
    private val mutablePaused = MutableStateFlow(false)

    /** Null until measured. */
    val use: StateFlow<RemoteCacheUse?> = mutableUse.asStateFlow()

    /** Nothing new is saved: the storage is almost full, with or without a limit. As of the last [check]. */
    val paused: StateFlow<Boolean> = mutablePaused.asStateFlow()

    private val limit = MutableStateFlow(limitBytes)

    /** Null for no limit. */
    val limitBytes: Long?
        get() = limit.value

    /** Changes when there may be room again: with another limit, or after much of what was saved left. */
    val room: Flow<Any?> = combine(limit, use) { limit, use -> limit to (limit != null && use != null && use.total < limit / 2) }.distinctUntilChanged()

    fun keep(kind: RemoteSaved, folder: File) {
        synchronized(lock) { folders[kind] = folder }
    }

    /**
     * Looks at the storage again, before saving [bytes] more. False when that would leave less than [FloorBytes]:
     * saving is paused from then on, until there is clearly more than that.
     */
    fun check(bytes: Long = 0): Boolean =
        synchronized(lock) {
            val free = freeBytes()
            val stop = free - reserved - bytes < FloorBytes || mutablePaused.value && free < ResumeBytes
            mutablePaused.value = stop
            !stop
        }

    /** While saving is [paused] nobody else looks at the storage, so this does, as long as the app is in use. */
    suspend fun watch(inUse: RemoteInUse, everyMillis: Long = WatchMillis) =
        combine(paused, inUse.flow) { stopped, used -> stopped && used }.distinctUntilChanged().collectLatest { look ->
            while (look) {
                check()
                delay(everyMillis)
            }
        }

    /** The same for one file that the person asked for: when it does not fit, smaller ones may still. */
    fun keeps(bytes: Long): Boolean = check() && freeBytes() - bytes >= FloorBytes

    /** Also removes what a process that ended left halfway or was only for looking at. */
    fun measure() {
        synchronized(lock) {
            // A download that did not end goes on from there the next time, unless nobody wanted the rest for days.
            fun isLeft(file: File) = file.lastModified() < if (file.extension == Part) startedAt - PartMillis else startedAt
            folders.values.forEach { folder ->
                folder.walk().filter { it.isFile && it.extension in Unfinished && isLeft(it) }.forEach { it.delete() }
            }
            publish(saved())
            trim(null)
        }
        check()
    }

    fun setLimit(bytes: Long?) {
        limit.value = bytes
        synchronized(lock) { trim(null) }
        check()
    }

    /** Whether [bytes] more can be saved without removing anything. */
    fun hasRoom(bytes: Long): Boolean {
        val limit = limitBytes ?: return check(bytes)
        return check(bytes) && synchronized(lock) { (mutableUse.value ?: return false).total + reserved + bytes <= limit }
    }

    /** Whether a file of this size can be saved, also if others have to leave. */
    fun takes(bytes: Long): Boolean = limitBytes.let { (it == null || bytes <= it) && check(bytes) }

    /**
     * Makes room for [bytes] before they are written, so the limit is passed at most by what is being written. Close
     * it when they are on the disk, or when they will not be.
     */
    fun reserve(bytes: Long): Closeable {
        synchronized(lock) {
            reserved += bytes
            trim(null)
        }
        var open = true
        return Closeable {
            synchronized(lock) {
                if (open) reserved -= bytes
                open = false
            }
        }
    }

    /** After a file came or changed. [key] stays also when there is no room for it, until the next one comes. */
    fun saved(kind: RemoteSaved, key: String, addedBytes: Long, smallPhotos: Int = 0) {
        synchronized(lock) {
            val before = mutableUse.value ?: return
            mutableUse.value =
                RemoteCacheUse(
                    before.bytes + (kind to ((before.bytes[kind] ?: 0) + addedBytes).coerceAtLeast(0)),
                    (before.smallPhotos + smallPhotos).coerceAtLeast(0),
                )
            trim(key)
        }
    }

    /**
     * What [holder] needs from now on, instead of what it needed before: on screen, being played or handed over. A
     * file that was only for looking at goes when nobody needs it.
     */
    fun hold(holder: String, keys: Set<String>) {
        synchronized(lock) {
            if (keys.isEmpty()) holders -= holder else holders[holder] = keys
            if (temporary.isEmpty()) return
            val held = held()
            temporary.entries.removeAll { (key, file) -> key !in held && (file.delete() || !file.exists()) }
        }
    }

    /** [file] is not saved: it goes as soon as nobody holds [key]. */
    fun temporary(key: String, file: File) {
        synchronized(lock) { temporary[key] = file }
    }

    /** These were seen now. */
    fun seen(files: List<File>) =
        files.forEach { if (it.isFile && now() - it.lastModified() > SeenMillis) it.setLastModified(now()) }

    /** For a file that nobody looked at yet: it leaves before any other. */
    fun unseen(file: File) {
        file.setLastModified(now() - UnseenMillis)
    }

    /** Removes everything that is not held. */
    fun clear() {
        synchronized(lock) {
            val held = held()
            publish(saved().filterNot { it.key !in held && it.file.delete() })
        }
        check()
    }

    fun remove(folder: File) {
        synchronized(lock) {
            folder.deleteRecursively()
            publish(saved())
        }
        check()
    }

    private fun held(): Set<String> = holders.values.flatMapTo(HashSet()) { it }

    private fun saved(): List<Saved> =
        folders.flatMap { (kind, folder) ->
            folder.walk()
                .filter { it.isFile && it.extension != Writing && it.extension != Viewing }
                .map { Saved(kind, it, it.length(), it.lastModified()) }
        }

    private fun publish(files: List<Saved>) {
        mutableUse.value =
            RemoteCacheUse(
                files.groupingBy { it.kind }.fold(0L) { sum, file -> sum + file.length },
                files.count { it.kind == RemoteSaved.Originals && it.length < SmallPhotoBytes && it.file.extension != Part },
            )
    }

    /** With the lock. Without a limit nothing leaves. */
    private fun trim(newest: String?) {
        val limit = limitBytes ?: return
        // Something larger than the limit does not fit in any case: the rest would leave for nothing.
        val coming = if (reserved > limit) 0 else reserved
        if ((mutableUse.value ?: return).total + coming <= limit) return
        val files = saved()
        val held = held()
        val giants = files.filter { it.length > limit && (it.key in held || it.key == newest) }.sumOf { it.length }
        val over = files.sumOf { it.length } - giants + coming - limit
        // Goes a bit below the limit so that not every new file has to look through all of them.
        var missing = if (over > 0) over + minOf(limit / 10, MaxSlackBytes) else 0
        val gone = HashSet<Saved>()
        for (file in files.filter { it.key !in held && it.key != newest }.sortedWith(compareByDescending<Saved> { it.length > limit }.thenBy { it.seenAt })) {
            if (missing <= 0) break
            if (file.file.delete()) {
                missing -= file.length
                gone += file
            }
        }
        publish(files.filterNot { it in gone })
    }

    internal companion object {
        /** Without a limit, saving stops before less than this is free... */
        const val FloorBytes = 1_000_000_000L
        /** ...and goes on when there is this much again, so that it does not stop and start all the time. */
        const val ResumeBytes = 1_500_000_000L

        /** A download that did not end. It counts, and it is never taken for the file. */
        const val Part = "part"
        /** Complete, but only until it is not looked at. */
        const val Viewing = "view"
        const val Writing = "new"
        private val Unfinished = setOf(Part, Viewing, Writing)
        private const val PartMillis = 7 * 86_400_000L
        private const val SeenMillis = 60_000L
        private const val WatchMillis = 30_000L
        private const val UnseenMillis = 20 * 365 * 86_400_000L
        private const val MaxSlackBytes = 256L * 1024 * 1024
    }
}
