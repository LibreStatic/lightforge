package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.*
import net.schmizz.sshj.DefaultSecurityProviderConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.sftp.*
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.UserAuthException
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Base64
import java.util.EnumSet
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** An isolated SSH/SFTP session; never replaces a JVM/Android security provider, only adds [SshKeyProvider] after them. */
class SftpRemoteConnectionFactory(
    private val connectTimeoutMillis: Int = 15_000,
    private val operationTimeoutMillis: Int = 30_000,
) : RemoteConnectionFactory {
    init { require(connectTimeoutMillis > 0 && operationTimeoutMillis > 0) }

    override fun connect(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
    ): RemoteConnection =
        session(profile, credentials, cancellation) { client, sftp, sockets, identity ->
            SftpRemoteConnection(client, sftp, sockets, cancellation, SftpPaths.root(profile.root), identity).also {
                it.verifyRoot()
                it.probePublication()
            }
        }

    /** Verified and signed-in session; [use] owns the client and the sockets once it returns. */
    internal fun <T> session(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
        use: (SSHClient, SFTPClient, SftpSocketFactory, String) -> T,
    ): T {
        var ssh: SSHClient? = null
        val sockets = SftpSocketFactory(cancellation)
        val verifier = SftpHostKeyVerifier(profile.trustedHostKey)
        try {
            profile.validate()
            require(profile.protocol == RemoteProtocol.SFTP)
            SftpPaths.root(profile.root)
            cancellation.check()
            SshKeyProvider.install()
            val config = DefaultSecurityProviderConfig().apply {
                // SSH uses the first of these the server also has, so the ones for servers from before 2016, which only
                // know SHA-1, go last and are never used with a newer one. The person still confirms the server's key.
                // Anything weaker (DSA keys, 1024-bit groups, CBC, MD5) and certificates are not offered at all.
                keyAlgorithms = keyAlgorithms.filter {
                    it.name in setOf("ssh-ed25519", "rsa-sha2-256", "rsa-sha2-512", "ecdsa-sha2-nistp256",
                        "ecdsa-sha2-nistp384", "ecdsa-sha2-nistp521", "ssh-rsa")
                }.sortedBy {
                    // Servers show the first of these that they have. The kinds the platform cannot read by itself
                    // go last, so a server confirmed before the app could read them keeps showing the same key.
                    when {
                        it.name == "ssh-rsa" -> 3
                        it.name.startsWith("ecdsa-") && !SshKeyProvider.platformHasEcdsaName -> 2
                        it.name == "ssh-ed25519" && !SshKeyProvider.platformHasEd25519 -> 1
                        else -> 0
                    }
                }.map { if (it.name == "ssh-ed25519") NamedKeyAlgorithmFactory(it) else it }
                keyExchangeFactories = keyExchangeFactories.filter {
                    it.name in setOf("ecdh-sha2-nistp256", "ecdh-sha2-nistp384", "ecdh-sha2-nistp521",
                        "diffie-hellman-group14-sha256", "diffie-hellman-group-exchange-sha256", "ext-info-c",
                        "diffie-hellman-group14-sha1")
                }.sortedBy { it.name.endsWith("-sha1") }
                cipherFactories = cipherFactories.filter { it.name in setOf("aes128-ctr", "aes256-ctr",
                    "aes128-gcm@openssh.com", "aes256-gcm@openssh.com") }
                macFactories = macFactories.filter { it.name in setOf("hmac-sha2-256", "hmac-sha2-512",
                    "hmac-sha2-256-etm@openssh.com", "hmac-sha2-512-etm@openssh.com", "hmac-sha1") }
                    .sortedBy { it.name == "hmac-sha1" }
            }
            val client = SSHClient(config).also { ssh = it }
            client.socketFactory = sockets
            client.connectTimeout = connectTimeoutMillis
            client.timeout = operationTimeoutMillis
            client.addHostKeyVerifier(verifier)
            client.connect(profile.host, profile.port)
            cancellation.check()
            // SSHClient.connect performs verified KEX before either authentication method is invoked.
            if (cancellation.identityOnly) throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
            when (credentials) {
                is RemoteCredentials.Password -> {
                    require(profile.authKind == RemoteAuthKind.PASSWORD)
                    client.authPassword(profile.username, credentials.value)
                }
                is RemoteCredentials.PrivateKey -> {
                    require(profile.authKind == RemoteAuthKind.PRIVATE_KEY)
                    require(credentials.bytes.size in 1..1_048_576)
                    client.authPublickey(profile.username,
                        SshKeyFiles.load(client, credentials.bytes.toString(Charsets.UTF_8), credentials.passphrase))
                }
            }
            cancellation.check()
            val sftp = client.newSFTPClient()
            sftp.sftpEngine.timeoutMs = operationTimeoutMillis
            return use(client, sftp, sockets,
                verifier.observed ?: throw RemoteStorageException(RemoteFailure.CONNECTION))
        } catch (error: Exception) {
            runCatching { ssh?.close() }
            sockets.close()
            if (runCatching { cancellation.check() }.isFailure) {
                throw RemoteStorageException(RemoteFailure.CANCELLED,
                    residualNames = (error as? RemoteStorageException)?.residualNames.orEmpty())
            }
            if (verifier.rejected) {
                throw RemoteStorageException(if (profile.trustedHostKey == null)
                    RemoteFailure.IDENTITY_REQUIRED else RemoteFailure.IDENTITY_CHANGED, verifier.observed)
            }
            throw sftpFailure(error)
        } finally {
            credentials.close()
        }
    }
}

internal class SftpHostKeyVerifier(private val trusted: String?) : HostKeyVerifier {
    var observed: String? = null
        private set
    var rejected = false
        private set
    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val encoded = Buffer.PlainBuffer().putPublicKey(key.withSshName()).compactData
        observed = "SHA256:" + Base64.getEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(encoded))
        val accepted = trusted != null && MessageDigest.isEqual(
            trusted.trimEnd('=').toByteArray(Charsets.US_ASCII), observed!!.toByteArray(Charsets.US_ASCII))
        rejected = !accepted
        return accepted
    }
    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
}

/** Socket is registered before SSHJ starts its blocking connect, not after successful authentication. */
internal class SftpSocketFactory(private val cancellation: RemoteCancellation) : SocketFactory(), Closeable {
    private val sockets = mutableListOf<Socket>()
    @Synchronized override fun createSocket(): Socket {
        cancellation.check()
        // Several small requests are sent one after another: none of them waits for the one before to arrive.
        return cancellation.newSocket().also { it.tcpNoDelay = true; cancellation.register(it); sockets.add(it) }
    }
    override fun createSocket(host: String, port: Int): Socket = throw UnsupportedOperationException()
    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = throw UnsupportedOperationException()
    override fun createSocket(host: InetAddress, port: Int): Socket = throw UnsupportedOperationException()
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = throw UnsupportedOperationException()
    @Synchronized override fun close() {
        sockets.forEach { runCatching { it.close() }; cancellation.unregister(it) }
        sockets.clear()
    }
}

internal object SftpPaths {
    fun root(value: String): String {
        require(value.startsWith('/') && value.length <= 4096 && '\\' !in value)
        val components = value.split('/').filter { it.isNotEmpty() }
        require(components.none { it == "." || it == ".." || it.any { c -> c.code < 32 || c.code == 127 } })
        return "/" + components.joinToString("/")
    }
    fun child(root: String, name: String) = root.trimEnd('/') + "/" + RemoteNames.requireChild(name)
}

/**
 * SFTP answers a full disk with the same "it failed" as many other things. Only then is the server asked how much
 * room is left, and it is called full only when it shows that there is none: [full] says false when unsure.
 */
internal fun sftpFailure(error: Exception, full: () -> Boolean): RemoteStorageException {
    val failure = sftpFailure(error)
    if (error !is SFTPException || error.statusCode != Response.StatusCode.FAILURE) return failure
    return if (runCatching(full).getOrDefault(false))
        RemoteStorageException(RemoteFailure.NO_SPACE, answered = true, detail = failure.detail)
    else failure
}

/** Less room than one photo needs, or no room for another name. */
internal fun noRoom(blockBytes: Long, freeBlocks: Long, files: Long, freeFiles: Long): Boolean =
    blockBytes > 0 && freeBlocks >= 0 && (freeBlocks < LeastRoom / blockBytes || files > 0 && freeFiles == 0L)

private const val LeastRoom = 1L shl 20

/** False when the server has no way to tell, which OpenSSH has. */
internal fun sftpIsFull(sftp: SFTPClient, path: String): Boolean {
    val engine = sftp.sftpEngine
    if (engine.getServerExtensionData("statvfs", "openssh.com") != "2") return false
    val answer =
        engine.request(engine.newExtendedRequest("statvfs@openssh.com").putString(path))
            .retrieve(engine.timeoutMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
    if (answer.type != net.schmizz.sshj.sftp.PacketType.EXTENDED_REPLY) return false
    val blockSize = answer.readUInt64()
    val fragmentSize = answer.readUInt64()
    answer.readUInt64() // blocks
    answer.readUInt64() // free, with what only root may use
    val free = answer.readUInt64()
    val files = answer.readUInt64()
    answer.readUInt64()
    val freeFiles = answer.readUInt64()
    return noRoom(if (fragmentSize > 0) fragmentSize else blockSize, free, files, freeFiles)
}

internal fun sftpFailure(error: Exception): RemoteStorageException {
    if (error is RemoteStorageException) return error
    val failure = when (error) {
        is IllegalArgumentException -> RemoteFailure.INVALID_PATH
        is UserAuthException -> RemoteFailure.AUTHENTICATION
        is net.schmizz.sshj.transport.TransportException ->
            if (error.disconnectReason == net.schmizz.sshj.common.DisconnectReason.KEY_EXCHANGE_FAILED ||
                generateSequence<Throwable>(error) { it.cause }.take(8).any {
                    // The server answered; a key or a cipher that cannot be handled is not a missing server.
                    it is java.security.GeneralSecurityException || it is UnsupportedOperationException
                })
                RemoteFailure.UNSUPPORTED else RemoteFailure.CONNECTION
        is SFTPException -> when (error.statusCode) {
            Response.StatusCode.NO_SUCH_FILE -> RemoteFailure.NOT_FOUND
            Response.StatusCode.PERMISSION_DENIED -> RemoteFailure.PERMISSION
            Response.StatusCode.FILE_ALREADY_EXISTS -> RemoteFailure.ALREADY_EXISTS
            Response.StatusCode.OP_UNSUPPORTED -> RemoteFailure.UNSUPPORTED
            else -> RemoteFailure.CONNECTION
        }
        is java.security.GeneralSecurityException -> RemoteFailure.UNSUPPORTED
        // A key file the platform cannot read: SSHJ wraps the cause in an unchecked exception.
        is net.schmizz.sshj.common.SSHRuntimeException -> RemoteFailure.UNSUPPORTED
        else -> RemoteFailure.CONNECTION
    }
    // Do not propagate arbitrary remote strings (paths, banners, usernames) to UI or logs.
    val answered = error is SFTPException && error.statusCode !in setOf(
        Response.StatusCode.UNKNOWN, Response.StatusCode.NO_CONNECTION, Response.StatusCode.CONNECITON_LOST)
    return RemoteStorageException(failure, answered = answered, detail = sftpDetail(error))
}

/** The kinds of error, one inside another, and the few words that the system itself has for a connection that ended. */
internal fun sftpDetail(error: Throwable): String =
    generateSequence(error) { it.cause }.take(5).joinToString(" < ") {
        val name = it.javaClass.simpleName
        when (it) {
            is SFTPException -> "$name ${it.statusCode}"
            is net.schmizz.sshj.common.SSHException -> "$name ${it.disconnectReason}"
            is java.net.SocketException -> "$name ${it.message.orEmpty().takeIf(SystemWords::matches).orEmpty()}".trim()
            else -> name
        }
    }

private val SystemWords = Regex("(Connection (reset|refused|abort|closed)|Software caused connection abort|Broken pipe|Socket (is )?closed|Network is unreachable)[a-z ]*")
