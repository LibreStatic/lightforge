package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Makes one thumbnail from the server. */
interface RemoteThumbnailMaker {
    /** The preview stored inside the photo, reading only its first part; null when it has none. */
    fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail?

    /** Reads as much of the file as it takes. An empty result means the file cannot be shown. */
    fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail

    /** From the complete photo, which is already on the device. */
    fun fromFile(file: File, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail
}

/** How much may be read from the server to get a thumbnail. */
data class RemoteThumbnailEffort(val embedded: Boolean, val full: Boolean) {
    companion object {
        val None = RemoteThumbnailEffort(embedded = false, full = false)
    }
}

/** Thumbnails from the saved ones or, when allowed, from the server. Blocking. */
class RemoteThumbnails(
    private val sessions: RemoteSessions,
    val store: RemoteThumbnailStore,
    private val maker: RemoteThumbnailMaker,
    private val originals: RemoteOriginals? = null,
    /** How the complete photo is wanted too, so that reading it for its thumbnail does not throw it away. */
    private val wanted: (RemoteMediaRef, RemoteTurn) -> RemoteWish? = { _, _ -> null },
    /** Gets each one that is made, with what it told about the file. */
    private val made: (RemoteMediaRef, RemoteThumbnail) -> Unit = { _, _ -> },
    /** Does what nobody is waiting for without taking the processor from the screen. */
    private val quietly: (work: () -> RemoteThumbnail?) -> RemoteThumbnail? = { it() },
    /** The same file with the type that its contents say, when that is not the one of [RemoteMediaRef]; null otherwise. */
    private val retyped: (RemoteMediaRef, mayRead: Boolean) -> RemoteMediaRef? = { _, _ -> null },
) {
    private val locks = Array(256) { Any() }
    private val manners = ReentrantLock()
    private val nobody = manners.newCondition()

    /** How many are being made that the person waits for. */
    private var awaited = 0

    /** The key of the file that the person tapped and is being brought, or null. */
    @Volatile private var personsFile: String? = null
    private var personUntil = 0L

    /**
     * While the viewer brings the file of [key], what is read for thumbnails lets it go first, so that it does not
     * share the connection with all of them. Null when it is here or nobody waits any more.
     */
    fun personWaits(key: String?) =
        manners.withLock {
            personsFile = key
            personUntil = Long.MAX_VALUE
            nobody.signalAll()
        }

    /**
     * A piece of [key] is being read for who plays it. It is brought bit by bit for as long as it plays: from the
     * first piece on, the rest only waits while pieces are coming.
     */
    fun personReads(key: String, reading: Boolean) =
        manners.withLock {
            if (personsFile != key) return@withLock
            personUntil = if (reading) Long.MAX_VALUE else System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ReadingMillis)
        }

    /** Whether the complete photo is on the device. */
    fun isHere(ref: RemoteMediaRef): Boolean = originals?.has(ref) == true

    /**
     * Returns the best thumbnail within [effort], or null when nothing may or can be read now. With
     * [needFull] false, a preview from inside the photo is enough.
     */
    fun obtain(
        ref: RemoteMediaRef, needFull: Boolean, effort: RemoteThumbnailEffort, turn: RemoteTurn = RemoteTurn.Normal,
        /** Throws once nobody wants the picture, so that a tile that is gone asks the server for nothing. */
        stillWanted: () -> Unit = {},
    ): RemoteThumbnail? {
        val found = obtainAsIs(ref, needFull, effort, turn, stillWanted)
        if (found?.isEmpty != true) return found
        // No picture: maybe the file is not what it was taken for, as a photo with the ending of a video.
        val real = retyped(ref, effort != RemoteThumbnailEffort.None) ?: return found
        // Saved as what it is, so that neither this nor the wrong way is tried again.
        return obtainAsIs(real, needFull, effort, turn, stillWanted)
    }

    private fun obtainAsIs(
        ref: RemoteMediaRef, needFull: Boolean, effort: RemoteThumbnailEffort, turn: RemoteTurn, stillWanted: () -> Unit,
    ): RemoteThumbnail? {
        store.read(ref)?.let { if (it.full || !needFull || !effort.full) return it }
        return if (turn == RemoteTurn.Last) quietly { make(ref, needFull, effort, turn, stillWanted) } else make(ref, needFull, effort, turn, stillWanted)
    }

    private fun make(
        ref: RemoteMediaRef, needFull: Boolean, effort: RemoteThumbnailEffort, turn: RemoteTurn, stillWanted: () -> Unit,
    ): RemoteThumbnail? {
        val image = ref.kind == MediaKind.Image && !ref.isAudio
        fun here() = if (image) originals?.saved(ref) else null
        // It is on its way already: once it is here the thumbnail comes from it, and is not downloaded twice.
        val coming = image && ref.key == personsFile
        if (effort == RemoteThumbnailEffort.None && here() == null) return null
        return synchronized(locks[Math.floorMod(ref.key.hashCode(), locks.size)]) {
            val saved = store.read(ref)
            if (saved != null && (saved.full || !needFull)) return saved
            stillWanted()
            if (turn != RemoteTurn.Last) manners.withLock { awaited++ }
            try {
                // A small photo takes longer to ask for twice than to read whole.
                val embedded = saved == null && !needFull && effort.embedded && image && !(effort.full && ref.size <= WholeBytes)
                val keep = if (effort.full && !coming && image && originals != null) wanted(ref, turn) else null
                // What a reader of Android makes of a connection that closed under it is an empty picture.
                val new = sessions.inUse.whileInUse(good = { it?.isEmpty != true }) {
                    here()?.let { maker.fromFile(it, ref, turn) }
                        ?: if (effort == RemoteThumbnailEffort.None) null
                        else
                            sessions.use(
                                ref.connectionId, turn = turn, ownWork = true, task = RemoteTask(RemoteActivity.Thumbnails, ref.path.parent),
                            ) { connection ->
                                // The wait for a connection can be long enough to scroll away.
                                stillWanted()
                                val browser = if (turn != RemoteTurn.First) Polite(connection, ref.connectionId, ref.key, turn) else connection
                                (if (embedded) maker.embedded(browser, ref) else null)
                                    ?: if (effort.full && keep == null && !coming) maker.full(browser, ref, turn) else null
                            }
                                // On a connection of its own: this one has to be free by then.
                                ?: if (keep != null) maker.fromFile(originals!!.fetch(ref, keep, resume = true, activity = RemoteActivity.Thumbnails) { giveWay(ref.key, turn) }, ref, turn) else null
                }
                new?.also {
                    made(ref, it)
                    try {
                        if (store.takes(it)) store.write(ref, it)
                    } catch (_: IOException) {
                        // Without space to save it, it is still shown.
                    }
                } ?: saved
            } finally {
                if (turn != RemoteTurn.Last) manners.withLock { if (--awaited == 0) nobody.signalAll() }
            }
        }
    }

    /** Lets what the person waits for go before each piece of a file, on a connection that both share. */
    private inner class Polite(
        private val connection: RemoteBrowser, private val id: String, private val key: String, private val turn: RemoteTurn,
    ) : RemoteBrowser by connection {
        /** A connection that the person waits for is not held while waiting here. */
        private fun pause() = giveWay(key, turn) { !connection.concurrent && sessions.personWaits(id) }

        override fun open(path: RemotePath): RemoteReadable {
            pause()
            val file = connection.open(path)
            return object : RemoteReadable by file {
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    pause()
                    return file.read(position, buffer, offset, length)
                }
            }
        }
    }

    /** Before each piece of what is read for the thumbnail of [key]. */
    private fun giveWay(key: String, turn: RemoteTurn, hurry: () -> Boolean = { false }) =
        manners.withLock {
            // The file that the person waits for is never held back, whoever reads it.
            fun person() = personsFile?.let { it != key } == true && System.nanoTime() < personUntil
            // Only the ones that nobody waits for leave room for the other thumbnails.
            fun others() = turn == RemoteTurn.Last && awaited > 0 && key != personsFile
            var left = TimeUnit.MILLISECONDS.toNanos(GiveWayMillis)
            var longer = TimeUnit.MILLISECONDS.toNanos(PersonMillis)
            while (!hurry()) {
                val now = if (person()) longer else if (others()) left else 0
                if (now <= 0) break
                // In short waits, to notice what nobody signals: a file that stopped coming, or who waits for [hurry].
                val wait = minOf(now, TimeUnit.MILLISECONDS.toNanos(LookMillis))
                val passed = wait - nobody.awaitNanos(wait)
                left -= passed
                longer -= passed
            }
        }

    internal companion object {
        /** Up to here a photo is read whole. */
        const val WholeBytes = 256 * 1024L

        /** So that a server that does not answer to one does not hold all of them. */
        private const val GiveWayMillis = 2_000L

        /** The rest goes on, little by little, also while the person's file keeps coming. */
        private const val PersonMillis = 10_000L

        /** This long after the last piece, a file that plays is not coming any more. */
        private const val ReadingMillis = 1_500L

        private const val LookMillis = 200L
    }
}
