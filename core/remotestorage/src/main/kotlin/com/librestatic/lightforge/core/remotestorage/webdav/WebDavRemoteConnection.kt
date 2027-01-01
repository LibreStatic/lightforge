package com.librestatic.lightforge.core.remotestorage.webdav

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
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Backups over WebDAV. The standard lets a client ask "only if nothing is there", but many servers ignore
 * it, so every connection proves it with throwaway files before a backup may rely on it.
 */
class WebDavRemoteConnectionFactory : RemoteConnectionFactory {
    override fun connect(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
    ): RemoteConnection =
        credentials.use {
            val client = WebDavClient(profile, credentials, cancellation)
            try {
                val root = RemotePath.parse(profile.root)
                WebDavRemoteConnection(client, root, profile.tls).also {
                    it.verifyRoot()
                    it.probePublication()
                }
            } catch (error: Exception) {
                client.close()
                throw error
            }
        }
}

internal class WebDavRemoteConnection(
    private val client: WebDavClient,
    private val root: RemotePath,
    private val encrypted: Boolean,
    private val owner: WebDavRemoteConnection? = null,
) : RemoteManagedConnection {
    private var publicationVerified = false
    override var writeRefused = false
        private set
    private val residuals = linkedSetOf<String>()
    override val identity: String
        get() = client.identity
    override val residualNames: List<String>
        get() = residuals.toList()
    override val capabilities: RemoteCapabilities
        get() = RemoteCapabilities(publicationVerified, encrypted, signed = encrypted)

    private fun child(name: String) = root.child(RemoteNames.requireChild(name))

    private fun entry(item: RemoteItem) = RemoteEntry(item.name, item.size, item.modifiedMillis, !item.directory)

    fun verifyRoot() {
        if (client.stat(root)?.directory != true) throw RemoteStorageException(RemoteFailure.INVALID_PATH)
    }

    override fun list(limit: Int): List<RemoteEntry> {
        require(limit in 1..10_000)
        val listing = client.list(root, limit)
        if (listing.truncated) throw RemoteStorageException(RemoteFailure.CONFLICT)
        return listing.items.map {
            RemoteNames.requireChild(it.name)
            entry(it)
        }
    }

    override fun stat(name: String): RemoteEntry? = client.stat(child(name))?.let(::entry)

    override fun openRead(name: String, offset: Long): InputStream {
        require(offset >= 0)
        val entry = stat(name) ?: throw RemoteStorageException(RemoteFailure.NOT_FOUND)
        if (!entry.regularFile || offset > entry.size) throw RemoteStorageException(RemoteFailure.INVALID_PATH)
        if (offset == entry.size) return InputStream.nullInputStream()
        return client.read(child(name), offset)
    }

    override fun createExclusive(name: String): OutputStream {
        // Also asked beforehand: a server that ignores the condition would replace the file.
        if (stat(name) != null) throw RemoteStorageException(RemoteFailure.ALREADY_EXISTS)
        return client.create(child(name))
    }

    override fun publishNoReplace(staging: String, destination: String, expected: RemoteDigest) {
        if (!publicationVerified) throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
        require(staging != destination)
        verifyDigest(staging, expected)
        client.move(child(staging), child(destination), directory = false)
        verifyDigest(destination, expected)
    }

    private fun verifyDigest(name: String, expected: RemoteDigest) {
        if (RemoteManagedMoves.digest(this, name) != expected) throw RemoteStorageException(RemoteFailure.CONFLICT)
    }

    /** Writes three tiny files of its own and checks that neither an upload nor a move replaces one of them. */
    fun probePublication() {
        val id = UUID.randomUUID().toString()
        val staging = ".lightforge-webdav-probe-$id.part"
        val collision = ".lightforge-webdav-probe-$id.collision"
        val destination = ".lightforge-webdav-probe-$id.published"
        val bytes = ByteArray(64).also { SecureRandom().nextBytes(it) }
        val other = ByteArray(64).also { SecureRandom().nextBytes(it) }
        val owned = linkedSetOf<String>()
        try {
            for ((name, content) in listOf(staging to bytes, collision to other)) {
                residuals += name
                client.create(child(name)).use { it.write(content) }
                owned += name
                verifyDigest(name, digest(content))
            }
            val uploadRefused = refused { client.create(child(collision)).use { it.write(bytes) } }
            val moveRefused = uploadRefused && refused { client.move(child(staging), child(collision), directory = false) }
            if (moveRefused && RemoteManagedMoves.digest(this, collision) == digest(other)) {
                residuals += destination
                owned += destination
                client.move(child(staging), child(destination), directory = false)
                owned -= staging
                residuals -= staging
                verifyDigest(destination, digest(bytes))
                publicationVerified = true
            }
        } catch (error: RemoteStorageException) {
            // Reading still works on a server that does not allow writing here; a backup is refused later.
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
                client.delete(child(name), directory = false)
                residuals -= name
            }
        }
    }

    private inline fun refused(block: () -> Unit): Boolean =
        try {
            block()
            false
        } catch (error: RemoteStorageException) {
            if (error.failure != RemoteFailure.ALREADY_EXISTS) throw error
            true
        }

    private fun digest(bytes: ByteArray) =
        RemoteDigest(
            bytes.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) },
        )

    override fun directory(segments: List<String>, create: Boolean): RemoteManagedConnection {
        require(segments.size <= RemotePath.MaxDepth)
        var path = root
        for (segment in segments) {
            path = path.child(RemoteNames.requireChild(segment))
            val existing = client.stat(path)
            if (existing == null) {
                if (!create) throw RemoteStorageException(RemoteFailure.NOT_FOUND)
                try {
                    client.createFolder(path)
                } catch (error: RemoteStorageException) {
                    if (error.failure != RemoteFailure.ALREADY_EXISTS) throw error
                }
            } else if (!existing.directory) {
                throw RemoteStorageException(RemoteFailure.INVALID_PATH)
            }
        }
        return WebDavRemoteConnection(client, path, encrypted, owner = this)
            .also {
                it.publicationVerified = publicationVerified
                it.writeRefused = writeRefused
            }
    }

    override fun moveManagedNoReplace(source: String, destination: String, expected: RemoteDigest): RemoteManagedMove {
        if (!publicationVerified) throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
        return RemoteManagedMoves.move(this, source, destination, expected) { from, to ->
            client.move(child(from), child(to), directory = false)
        }
    }

    override fun close() {
        // A folder view borrows its owner's connection.
        if (owner == null) client.close()
    }
}
