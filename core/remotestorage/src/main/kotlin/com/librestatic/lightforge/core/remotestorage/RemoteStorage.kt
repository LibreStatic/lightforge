package com.librestatic.lightforge.core.remotestorage

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

enum class RemoteProtocol {
    SFTP,
    SMB,
    WEBDAV,
    FTP;

    /**
     * Whether the person can accept a connection that is not protected: WebDAV and FTP without TLS, and SMB with
     * a server from before encryption existed (SMB 2). SFTP always encrypts.
     */
    val hasOptionalTls: Boolean
        get() = this != SFTP

    fun defaultPort(tls: Boolean): Int =
        when (this) {
            SFTP -> 22
            SMB -> 445
            WEBDAV -> if (tls) 443 else 80
            FTP -> 21
        }
}

enum class RemoteAuthKind {
    PASSWORD,
    PRIVATE_KEY,
}

/** Metadata only. A task freezes this value so editing a profile cannot redirect its data. */
data class RemoteProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: RemoteProtocol,
    val host: String,
    val port: Int = protocol.defaultPort(tls = true),
    val username: String,
    val root: String,
    val share: String = "",
    val domain: String = "",
    val authKind: RemoteAuthKind = RemoteAuthKind.PASSWORD,
    /** The SFTP host key or, for WebDAV and FTP over TLS, the certificate the user confirmed. */
    val trustedHostKey: String? = null,
    /** Only read by the protocols where [RemoteProtocol.hasOptionalTls] is true. */
    val tls: Boolean = true,
) {
    /** False only when the password and the files would travel unprotected. */
    val encrypted: Boolean
        get() = !protocol.hasOptionalTls || tls

    fun validate() {
        require(UUID.fromString(id).toString() == id)
        require(name.isNotBlank() && name.length <= 120)
        require(
            host.isNotBlank() &&
                host.length <= 253 &&
                host.none { it.isWhitespace() || it in "/\\@?#" || it.code < 32 }
        )
        require(port in 1..65535)
        require(username.isNotBlank() && username.length <= 256 && username.none { it.code < 32 })
        require(root.length <= 4096 && root.none { it.code < 32 || it == '\u007f' })
        require(root.split('/', '\\').none { it == ".." })
        if (protocol == RemoteProtocol.SMB) {
            RemoteNames.requireChild(share)
            require(authKind == RemoteAuthKind.PASSWORD)
            require(!root.startsWith("\\\\") && ':' !in root)
        }
        if (protocol.hasOptionalTls) require(authKind == RemoteAuthKind.PASSWORD)
        require(domain.length <= 256 && domain.none { it.code < 32 })
        require(
            trustedHostKey == null || Regex("SHA256:[A-Za-z0-9+/]{43}=?").matches(trustedHostKey)
        )
    }
}

/** Secrets have no structural toString/copy and are zeroed after each connection attempt. */
sealed class RemoteCredentials : Closeable {
    class Password(val value: CharArray) : RemoteCredentials() {
        override fun close() {
            value.fill('\u0000')
        }

        override fun toString() = "Password([redacted])"
    }

    class PrivateKey(val bytes: ByteArray, val passphrase: CharArray = charArrayOf()) :
        RemoteCredentials() {
        override fun close() {
            bytes.fill(0)
            passphrase.fill('\u0000')
        }

        override fun toString() = "PrivateKey([redacted])"
    }
}

interface RemoteCredentialVault {
    fun save(profileId: String, credentials: RemoteCredentials)

    fun load(profileId: String): RemoteCredentials?

    fun delete(profileId: String)
}

object RemoteNames {
    /** Operations address ONE child of the configured directory, never an archive member path. */
    fun requireChild(name: String): String {
        require(name.isNotBlank() && name != "." && name != ".." && name.length <= 240)
        require(name.none { it.code < 32 || it.code == 127 || it in "/\\:*?\"<>|" })
        require(!name.endsWith('.') && !name.endsWith(' '))
        return name
    }
}

enum class RemoteFailure {
    AUTHENTICATION,
    IDENTITY_REQUIRED,
    IDENTITY_CHANGED,
    PERMISSION,
    UNSUPPORTED,
    NOT_FOUND,
    ALREADY_EXISTS,
    CONFLICT,
    CONNECTION,
    INVALID_PATH,
    CANCELLED,

    /** The server has no room for what was being written. Said only when the server says so or shows it. */
    NO_SPACE,
}

/** What exactly was wrong, where the screen can say more than the [RemoteFailure]. */
enum class RemoteRefusal {
    /** It cannot protect the connection; it works only if the person accepts that. */
    UNPROTECTED_ONLY,

    /** It only speaks a version that is no longer safe to use. */
    OUTDATED,

    /** The key file could not be opened: a wrong phrase, or not a private key. The server had no part in it. */
    KEY_NOT_OPENED,
}

class RemoteStorageException(
    val failure: RemoteFailure,
    /** Only for a host-key trust screen; never credentials/server exception strings. */
    val observedHostKey: String? = null,
    cause: Throwable? = null,
    val residualNames: List<String> = emptyList(),
    val refusal: RemoteRefusal? = null,
    /** With [RemoteFailure.CONNECTION]: the server did answer, and only what was asked for could not be done. */
    val answered: Boolean = false,
    /** What failed underneath, for the log. Never what the server wrote, nor addresses, names or folders. */
    val detail: String? = null,
) : IOException(failure.name, cause)

data class RemoteCapabilities(
    val atomicPublish: Boolean,
    val encrypted: Boolean,
    val signed: Boolean,
)

data class RemoteEntry(
    val name: String,
    val size: Long,
    val modifiedMillis: Long,
    val regularFile: Boolean,
)

data class RemoteDigest(val size: Long, val sha256: String) {
    init {
        require(size >= 0 && Regex("[a-f0-9]{64}").matches(sha256))
    }
}

/** Blocking I/O: callers run off Main and explicitly cancel sockets when a worker is stopped. */
fun interface RemoteConnectionFactory {
    fun connect(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
    ): RemoteConnection
}

interface RemoteConnection : Closeable {
    val capabilities: RemoteCapabilities
    /** Verified SFTP key or negotiated SMB encryption/signing description; no secrets. */
    val identity: String
    val residualNames: List<String>
        get() = emptyList()

    /** The server turned down the first tries at writing in the folder; reading it still works. */
    val writeRefused: Boolean
        get() = false

    /** Why copies cannot be sent to this folder; null when they can. */
    val publishingProblem: RemoteFailure?
        get() =
            when {
                capabilities.atomicPublish -> null
                writeRefused -> RemoteFailure.PERMISSION
                else -> RemoteFailure.UNSUPPORTED
            }

    /**
     * Bounded server iteration. Throws rather than silently presenting a truncated archive list.
     */
    fun list(limit: Int = 1000): List<RemoteEntry>

    fun stat(name: String): RemoteEntry?

    fun openRead(name: String, offset: Long = 0): InputStream

    /** Server-enforced exclusive create, NEVER pre-stat followed by overwrite/open-if. */
    fun createExclusive(name: String): OutputStream

    /**
     * Verify staging against expected; publish without replacing an existing destination. SFTP uses
     * negotiated hardlink@openssh.com (same filesystem); SMB uses rename(false). Return only after
     * destination full readback matches; only then is the SFTP staging name removed. On uncertain
     * result keep all bytes. Staging may remain if its removal fails. Callers journal both names.
     */
    fun publishNoReplace(staging: String, destination: String, expected: RemoteDigest)
}

/** Whether both records lead to the same server, whoever signs in there and whichever folder is used. */
fun RemoteProfile.isSameSavedServer(other: RemoteProfile): Boolean =
    id == other.id && protocol == other.protocol && host == other.host && port == other.port

/**
 * This copy of a server after the person was shown [shown] for [server], the record as it was until then, and accepted
 * it. Only a copy of that same server that holds exactly the identity accepted until then takes it; null for any other.
 */
fun RemoteProfile.takingIdentity(server: RemoteProfile, shown: String): RemoteProfile? =
    copy(trustedHostKey = shown).takeIf {
        isSameSavedServer(server) && trustedHostKey == server.trustedHostKey && trustedHostKey != shown
    }

/**
 * Register a socket BEFORE connect. Cancellation closes it even before a library marks connected.
 */
class RemoteCancellation(
    /** Counts what goes through the sockets of this connection. */
    @Volatile var traffic: RemoteTrafficCount? = null,
    /**
     * Only who the server is gets asked: the connection stops once the server has shown that and was accepted as the
     * confirmed one, so no sign-in is tried. It ends as [RemoteFailure.AUTHENTICATION] then. SMB has no identity to ask.
     */
    val identityOnly: Boolean = false,
) {
    private val resources = mutableSetOf<Closeable>()
    @Volatile private var cancelled = false

    fun check() {
        if (cancelled) throw RemoteStorageException(RemoteFailure.CANCELLED)
    }

    @Synchronized
    fun register(resource: Closeable) {
        if (cancelled) {
            runCatching { resource.close() }
            check()
        }
        resources.add(resource)
    }

    @Synchronized
    fun unregister(resource: Closeable) {
        resources.remove(resource)
    }

    fun cancel() {
        val closing =
            synchronized(this) {
                cancelled = true
                resources.toList().also { resources.clear() }
            }
        closing.forEach { runCatching { it.close() } }
    }
}
