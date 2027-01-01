package com.librestatic.lightforge.core.remotestorage.ftp

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCapabilities
import com.librestatic.lightforge.core.remotestorage.RemoteConnection
import com.librestatic.lightforge.core.remotestorage.RemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteDigest
import com.librestatic.lightforge.core.remotestorage.RemoteEntry
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteManagedConnection
import com.librestatic.lightforge.core.remotestorage.RemoteManagedMove
import com.librestatic.lightforge.core.remotestorage.RemoteManagedMoves
import com.librestatic.lightforge.core.remotestorage.RemoteNames
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.listFollowingLinks
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Backups over FTP. The protocol has no "only if nothing is there": an upload or a rename replaces what it finds
 * on most servers. Creating a folder is the one step every server refuses when the name is taken, so a small
 * folder reserves each final name while the app looks whether it is free and moves the finished copy there. Two
 * phones that copy to the same folder can therefore never replace each other's files. A different program that
 * writes the very same name between that look and the move is the only case left, and FTP cannot rule it out.
 */
class FtpRemoteConnectionFactory : RemoteConnectionFactory {
    override fun connect(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
    ): RemoteConnection {
        val browser = FtpRemoteBrowserFactory().connect(profile, credentials, cancellation) as FtpRemoteBrowser
        try {
            val root = RemotePath.parse(profile.root)
            return FtpRemoteConnection(browser, root, profile.trustedHostKey.orEmpty(), profile.tls, cancellation).also {
                it.verifyRoot()
                it.probePublication()
            }
        } catch (error: Exception) {
            browser.close()
            throw error
        }
    }
}

internal class FtpRemoteConnection(
    private val browser: FtpRemoteBrowser,
    private val root: RemotePath,
    override val identity: String,
    private val encrypted: Boolean,
    private val cancellation: RemoteCancellation,
    private val owner: FtpRemoteConnection? = null,
    /** Longer than any move takes, so only a reservation left by an interrupted copy lasts this long. */
    private val abandonedAfterMillis: Long = 45_000,
) : RemoteManagedConnection {
    private var publicationVerified = false
    override var writeRefused = false
        private set
    private val residuals = linkedSetOf<String>()
    override val residualNames: List<String>
        get() = residuals.toList()
    override val capabilities: RemoteCapabilities
        get() = RemoteCapabilities(publicationVerified, encrypted, signed = encrypted)

    private fun child(name: String) = root.child(RemoteNames.requireChild(name))

    private fun entry(item: RemoteItem) = RemoteEntry(item.name, item.size, item.modifiedMillis, !item.directory)

    fun verifyRoot() {
        if (browser.stat(root)?.directory != true) throw RemoteStorageException(RemoteFailure.INVALID_PATH)
    }

    override fun list(limit: Int): List<RemoteEntry> {
        require(limit in 1..10_000)
        val listing = browser.listFollowingLinks(root, limit)
        if (listing.truncated) throw RemoteStorageException(RemoteFailure.CONFLICT)
        return listing.items.filterNot { it.directory && it.name.startsWith(Reservation) }.map {
            RemoteNames.requireChild(it.name)
            entry(it)
        }
    }

    override fun stat(name: String): RemoteEntry? = browser.stat(child(name))?.let(::entry)

    override fun openRead(name: String, offset: Long): InputStream {
        require(offset >= 0)
        val entry = stat(name) ?: throw RemoteStorageException(RemoteFailure.NOT_FOUND)
        if (!entry.regularFile || offset > entry.size) throw RemoteStorageException(RemoteFailure.INVALID_PATH)
        if (offset == entry.size) return InputStream.nullInputStream()
        val file = browser.open(child(name))
        return object : InputStream() {
            private var at = offset

            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
            }

            override fun read(buffer: ByteArray, start: Int, length: Int): Int {
                if (length == 0) return 0
                val count = file.read(at, buffer, start, length)
                if (count > 0) at += count
                return count
            }

            override fun close() = file.close()
        }
    }

    /** Only for names with a random part, which nobody else can be writing at the same time. */
    override fun createExclusive(name: String): OutputStream = browser.create(child(name))

    override fun publishNoReplace(staging: String, destination: String, expected: RemoteDigest) {
        if (!publicationVerified) throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
        require(staging != destination)
        verifyDigest(staging, expected)
        moveReserved(staging, destination)
        verifyDigest(destination, expected)
    }

    private fun verifyDigest(name: String, expected: RemoteDigest) {
        if (RemoteManagedMoves.digest(this, name) != expected) throw RemoteStorageException(RemoteFailure.CONFLICT)
    }

    /** The move itself looks first whether the name is free. */
    private fun moveReserved(from: String, to: String) {
        val source = child(from)
        val target = child(to)
        val reservation = root.child(reservationName(to))
        reserve(reservation)
        try {
            browser.move(source, target)
        } finally {
            runCatching { browser.delete(reservation, directory = true) }
        }
    }

    private fun reserve(reservation: RemotePath) {
        val until = System.nanoTime() + abandonedAfterMillis * 1_000_000
        while (!tryReserve(reservation)) {
            cancellation.check()
            if (System.nanoTime() > until) {
                // Whoever made it is gone; the name is still checked before the move.
                runCatching { browser.delete(reservation, directory = true) }
                if (!tryReserve(reservation)) throw RemoteStorageException(RemoteFailure.CONFLICT)
                return
            }
            Thread.sleep(250)
        }
    }

    private fun tryReserve(reservation: RemotePath): Boolean = refusedAsTaken { browser.makeFolder(reservation) }.not()

    /**
     * Two tiny files and a folder of its own: checks that a reserved name is refused the second time, and that a
     * file can be moved. Where that does not hold, reading still works and a backup is refused.
     */
    fun probePublication() {
        val id = UUID.randomUUID().toString()
        val staging = ".lightforge-ftp-probe-$id.part"
        val destination = ".lightforge-ftp-probe-$id.published"
        val reservation = root.child(reservationName(destination))
        val bytes = ByteArray(64).also { SecureRandom().nextBytes(it) }
        val owned = linkedSetOf<String>()
        try {
            residuals += staging
            owned += staging
            createExclusive(staging).use { it.write(bytes) }
            verifyDigest(staging, digest(bytes))
            if (!tryReserve(reservation)) throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
            val exclusive =
                try {
                    !tryReserve(reservation)
                } finally {
                    browser.delete(reservation, directory = true)
                }
            if (exclusive) {
                residuals += destination
                owned += destination
                moveReserved(staging, destination)
                verifyDigest(destination, digest(bytes))
                owned -= staging
                residuals -= staging
                publicationVerified = true
            }
        } catch (error: RemoteStorageException) {
            if (error.failure != RemoteFailure.PERMISSION && error.failure != RemoteFailure.UNSUPPORTED) {
                removeOwned(owned)
                throw RemoteStorageException(error.failure, error.observedHostKey, residualNames = residualNames)
            }
            writeRefused = error.failure == RemoteFailure.PERMISSION
        }
        removeOwned(owned)
    }

    /** These names carry a random id made a moment ago, so nothing of the user's can be behind them. */
    private fun removeOwned(names: Collection<String>) {
        for (name in names) {
            runCatching {
                browser.delete(child(name), directory = false)
                residuals -= name
            }
        }
    }

    /** Servers answer a taken name with the same number as a missing permission, so what is there decides. */
    private inline fun refusedAsTaken(block: () -> Unit): Boolean =
        try {
            block()
            false
        } catch (error: RemoteStorageException) {
            if (error.failure != RemoteFailure.ALREADY_EXISTS) throw error
            true
        }

    private fun digest(bytes: ByteArray) = RemoteDigest(bytes.size.toLong(), sha256(bytes))

    override fun directory(segments: List<String>, create: Boolean): RemoteManagedConnection {
        require(segments.size <= RemotePath.MaxDepth)
        var path = root
        for (segment in segments) {
            path = path.child(RemoteNames.requireChild(segment))
            val existing = browser.stat(path)
            if (existing == null) {
                if (!create) throw RemoteStorageException(RemoteFailure.NOT_FOUND)
                refusedAsTaken { browser.makeFolder(path) }
            } else if (!existing.directory) {
                throw RemoteStorageException(RemoteFailure.INVALID_PATH)
            }
        }
        return FtpRemoteConnection(browser, path, identity, encrypted, cancellation, owner = this, abandonedAfterMillis)
            .also {
                it.publicationVerified = publicationVerified
                it.writeRefused = writeRefused
            }
    }

    override fun moveManagedNoReplace(source: String, destination: String, expected: RemoteDigest): RemoteManagedMove {
        if (!publicationVerified) throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
        return RemoteManagedMoves.move(this, source, destination, expected, ::moveReserved)
    }

    override fun close() {
        // A folder view borrows its owner's connection.
        if (owner == null) browser.close()
    }

    internal companion object {
        const val Reservation = ".lightforge-reserved-"

        /** Case is ignored because many of these servers do too. */
        fun reservationName(name: String): String = Reservation + sha256(name.lowercase().toByteArray()).take(24)

        private fun sha256(bytes: ByteArray) =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
