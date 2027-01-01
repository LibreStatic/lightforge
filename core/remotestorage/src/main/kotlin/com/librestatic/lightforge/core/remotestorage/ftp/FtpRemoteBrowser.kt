package com.librestatic.lightforge.core.remotestorage.ftp

import android.net.ssl.SSLEngines
import com.librestatic.lightforge.core.remotestorage.CountedSockets
import com.librestatic.lightforge.core.remotestorage.PinnedTls
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.Socket
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPCmd
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient

internal class FtpRemoteBrowserFactory(private val timeoutMillis: Int = 30_000) : RemoteBrowserFactory {
    override fun connect(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
    ): RemoteBrowser =
        credentials.use {
            profile.validate()
            require(profile.protocol == RemoteProtocol.FTP)
            val password = credentials as? RemoteCredentials.Password
                ?: throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
            if (!profile.tls) return open(profile, password, cancellation, null)
            val tls = PinnedTls(profile.trustedHostKey)
            try {
                open(profile, password, cancellation, tls)
            } catch (error: RemoteStorageException) {
                // It agreed to protect the connection and gave up before showing who it is: it may only take the newest TLS.
                if (error.failure != RemoteFailure.UNSUPPORTED || error.refusal != null || tls.observed != null) throw error
                open(profile, password, cancellation, PinnedTls(profile.trustedHostKey), newest = true)
            }
        }

    private fun open(
        profile: RemoteProfile,
        password: RemoteCredentials.Password,
        cancellation: RemoteCancellation,
        tls: PinnedTls?,
        newest: Boolean = false,
    ): RemoteBrowser {
        val sockets = cancellation.traffic?.let(::CountedSockets) ?: SocketFactory.getDefault()
        val client = if (tls == null) FTPClient() else ProtectedFtpClient(tls, newest, sockets)
        client.setSocketFactory(sockets)
        val canceller = Closeable { runCatching { client.disconnect() } }
        cancellation.register(canceller)
        return try {
            client.connectTimeout = 15_000
            client.defaultTimeout = timeoutMillis
            client.dataTimeout = Duration.ofMillis(timeoutMillis.toLong())
            client.controlEncoding = "UTF-8"
            // A user name with a line break would be read as another command.
            val secret = String(password.value)
            require(secret.none { it == '\r' || it == '\n' })
            val signIn = {
                cancellation.check()
                client.connect(profile.host, profile.port)
                client.soTimeout = timeoutMillis
                if (!FTPReply.isPositiveCompletion(client.replyCode)) throw RemoteStorageException(RemoteFailure.CONNECTION)
                // The certificate was shown and accepted by now: not even the user name is needed.
                if (cancellation.identityOnly) throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
                if (!client.login(profile.username, secret)) throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
                if (client is ProtectedFtpClient) client.protectData()
                client.enterLocalPassiveMode()
                if (!client.setFileType(FTP.BINARY_FILE_TYPE)) throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
                val features = if (client.features()) ftpFeatures(client.replyString) else emptySet()
                if ("UTF8" in features) client.sendCommand("OPTS", "UTF8 ON")
                features
            }
            val features = signIn()
            if (newest) (client as ProtectedFtpClient).signInAgain = { signIn() }
            FtpRemoteBrowser(client, "MLST" in features, cancellation, canceller)
        } catch (error: Exception) {
            runCatching { client.disconnect() }
            cancellation.unregister(canceller)
            cancellation.check()
            // It answered, and said that it does not know how to protect the connection.
            if (tls != null && error is javax.net.ssl.SSLException && client.replyCode in 500..599)
                throw RemoteStorageException(
                    RemoteFailure.UNSUPPORTED,
                    // A server that was confirmed with a certificate had protection: nobody is told to go on without it.
                    refusal = RemoteRefusal.UNPROTECTED_ONLY.takeIf { profile.trustedHostKey == null },
                )
            throw tls?.failure() ?: ftpFailure(error)
        }
    }
}

/**
 * Encrypts the files as well as the password. Most servers only accept a file transfer that continues the
 * session of the main connection, so transfers present themselves with that connection's name and port.
 *
 * TLS 1.2 is asked for first. In 1.3 Android continues a session only once with each ticket, and servers such as
 * ProFTPD give a couple of them when the main connection opens and none for an upload. With a server that only takes
 * 1.3, a new main connection brings new tickets when they run out.
 */
private class ProtectedFtpClient(
    private val tls: PinnedTls,
    private val newest: Boolean,
    private val sockets: SocketFactory,
    private var context: SSLContext = tls.context(),
) : FTPSClient(false, context) {
    private val verifier = tls.hostnameVerifier
    private var host = ""
    private var givesTickets = true
    private var tickets = 0
    private var folder: String? = null

    /** Opens the main connection once more, as the first time. */
    var signInAgain: (() -> Unit)? = null

    init {
        hostnameVerifier = verifier
    }

    override fun connect(hostname: String, port: Int) {
        host = hostname
        super.connect(hostname, port)
    }

    /** As the library does it, but through [secure], so both connections are opened the same way. */
    override fun sslNegotiation() {
        val socket = secure(_socket_)
        _socket_ = socket
        _controlInput_ = BufferedReader(InputStreamReader(socket.inputStream, controlEncoding))
        _controlOutput_ = BufferedWriter(OutputStreamWriter(socket.outputStream, controlEncoding))
    }

    private fun secure(plain: Socket): TlsSocket {
        // The name and port are what the session is remembered by, so they are those of the main connection.
        val engine = context.createSSLEngine(host, remotePort)
        // Without this Android starts every connection anew and servers that ask to continue the first one, which
        // is what vsftpd and ProFTPD do unless told otherwise, refuse every file. Only Android has the class.
        runCatching { if (SSLEngines.isSupportedEngine(engine)) SSLEngines.setUseSessionTickets(engine, true) }
        if (!newest) engine.enabledProtocols = arrayOf("TLSv1.2")
        val socket = TlsSocket(plain, engine, givesTickets, onTicket = { tickets++ }, onNoTicket = { givesTickets = false })
        try {
            socket.startHandshake()
        } catch (error: IOException) {
            // Also for the connections that carry the files: another computer there is not a network problem.
            throw tls.failure() ?: error
        }
        if (!verifier.verify(host, socket.session)) throw tls.failure() ?: IOException("Unexpected certificate")
        return socket
    }

    fun protectData() {
        execPBSZ(0)
        execPROT("P")
        // Plain sockets underneath; _openDataConnection_ adds the encryption.
        setSocketFactory(sockets)
    }

    @Deprecated("Overrides the numeric variant the library still offers")
    override fun _openDataConnection_(command: Int, arg: String?): Socket? =
        _openDataConnection_(FTPCommandName(command), arg)

    override fun cwd(directory: String): Int = super.cwd(directory).also { if (FTPReply.isPositiveCompletion(it)) folder = directory }

    /** Everything a new main connection forgets and the next command counts on. */
    private fun renewTickets() {
        val signIn = signInAgain ?: return
        if (tickets > 0) return
        val from = restartOffset
        val at = folder
        runCatching { sendCommand(FTPCmd.QUIT) }
        disconnect()
        // Without what the old connection left: a server compares every session with the one of its main connection.
        context = tls.context()
        tickets = 0
        signIn()
        // It gives none, so it does not ask for them either.
        if (tickets == 0) signInAgain = null
        if (at != null && !changeWorkingDirectory(at)) throw IOException("The folder is gone")
        restartOffset = from
    }

    override fun _openDataConnection_(command: String, arg: String?): Socket? {
        renewTickets()
        tickets--
        val plain = super._openDataConnection_(command, arg) ?: return null
        if (plain is TlsSocket) return plain
        try {
            return secure(plain)
        } catch (error: Exception) {
            runCatching { plain.close() }
            throw error
        }
    }

    @Suppress("FunctionName", "DEPRECATION")
    private fun FTPCommandName(command: Int): String = org.apache.commons.net.ftp.FTPCommand.getCommand(command)
}

/**
 * What the server says it can do. FTPClient.hasFeature misses all of it when the lines end without a carriage
 * return, as rclone sends them; without MLST the dates come without a time zone.
 */
internal fun ftpFeatures(reply: String): Set<String> =
    reply.lineSequence().filter { it.startsWith(' ') }.map { it.trim().substringBefore(' ').uppercase() }.toSet()

/** One command at a time, as the protocol works; the caller keeps a few of these to load in parallel. */
internal class FtpRemoteBrowser(
    private val client: FTPClient,
    private val machineListing: Boolean,
    private val cancellation: RemoteCancellation,
    private val canceller: Closeable,
) : RemoteBrowser {
    override val concurrent = false

    /** Null until a folder with something inside shows whether the server understands the request for hidden names. */
    private var listsHidden: Boolean? = null

    @Volatile private var broken = false
    override val connected: Boolean
        get() = !broken && client.isConnected

    private inline fun <T> operation(block: () -> T): T {
        cancellation.check()
        if (broken) throw RemoteStorageException(RemoteFailure.CONNECTION)
        return try {
            block()
        } catch (error: Exception) {
            // After a network error the next answer could belong to the previous command.
            if (error is IOException && (error !is RemoteStorageException || error.failure in Identity)) broken = true
            cancellation.check()
            throw ftpFailure(error)
        }
    }

    private fun refused(): RemoteStorageException =
        RemoteStorageException(ftpRefusal(client.replyCode))

    /** The same number says "not there" and "not allowed"; for something new it can only be the second. */
    private fun notAllowed(): RemoteStorageException =
        refused().let { if (it.failure == RemoteFailure.NOT_FOUND) RemoteStorageException(RemoteFailure.PERMISSION) else it }

    private fun files(folder: RemotePath): List<FTPFile> {
        // Listing from inside the folder avoids servers that split a path with spaces.
        if (!client.changeWorkingDirectory(folder.toString())) throw refused()
        if (listsHidden != false) {
            // Without asking, servers such as vsftpd leave out the names that start with a dot.
            val all = request(hidden = true)
            val answered = FTPReply.isPositiveCompletion(client.replyCode)
            if (answered && all.isNotEmpty()) listsHidden = true
            if (listsHidden == true) return listed(all)
        }
        // Empty, or a server that took the request for the name of a file: a full folder must not look empty.
        val files = listed(request(hidden = false))
        if (files.isNotEmpty()) listsHidden = false
        return files
    }

    private fun request(hidden: Boolean): Array<FTPFile?> {
        if (machineListing) return if (hidden) client.mlistDir("-a") else client.mlistDir()
        client.listHiddenFiles = hidden
        try {
            return client.listFiles()
        } finally {
            client.listHiddenFiles = false
        }
    }

    private fun listed(files: Array<FTPFile?>): List<FTPFile> {
        if (!FTPReply.isPositiveCompletion(client.replyCode)) throw refused()
        // The folder itself and the one above it come in the list too, sometimes with their own names.
        return files.filterNotNull().filterNot { machineListing && AboveOrSame.containsMatchIn(it.rawListing.orEmpty()) }
    }

    private fun item(file: FTPFile): RemoteItem? {
        val name = file.name?.substringAfterLast('/')?.takeIf(RemotePath::isSafeName) ?: return null
        if (!file.isDirectory && !file.isFile) return null
        return RemoteItem(name, file.isDirectory, file.size.coerceAtLeast(0), file.timestampInstant?.toEpochMilli() ?: 0L)
    }

    override fun list(folder: RemotePath, limit: Int): RemoteListing = operation {
        val rows = RemoteRows.Builder()
        var truncated = false
        for (file in files(folder)) {
            val item = if (!file.isSymbolicLink) item(file)
            // Entering it would tell what it is, but it can lead out of the folder the person chose.
            else file.name?.takeIf(RemotePath::isSafeName)?.let {
                RemoteItem(it, false, 0, file.timestampInstant?.toEpochMilli() ?: 0L, link = true, target = file.link?.ifBlank { null })
            }
            if (item == null) continue
            if (rows.size == limit) {
                truncated = true
                break
            }
            rows.add(item)
        }
        RemoteListing(rows.rows(), truncated)
    }

    private fun size(path: RemotePath): Long? = client.getSize(path.toString())?.trim()?.toLongOrNull()

    override fun stat(path: RemotePath): RemoteItem? = operation {
        if (path.segments.isEmpty()) return@operation RemoteItem("", true, 0, 0)
        if (machineListing) {
            val answer = client.mlistFile(path.toString())
            if (answer == null && client.replyCode == 550) return@operation null
            // Some servers answer without the facts for a name with symbols; the listing below has them.
            answer?.let(::item)?.let { return@operation it.copy(name = path.name) }
        }
        lookUp(path)
    }

    /** For servers that cannot describe one file (vsftpd among them): asks for it alone before reading its whole folder. */
    private fun lookUp(path: RemotePath): RemoteItem? {
        // Entering it comes first: some servers also give a size for a folder, 0 or what it takes on the disk.
        if (client.changeWorkingDirectory(path.toString())) return RemoteItem(path.name, true, 0, 0)
        size(path)?.let { return RemoteItem(path.name, false, it, modified(path)) }
        if (!client.changeWorkingDirectory(path.parent!!.toString())) {
            if (client.replyCode == 550) return null
            throw refused()
        }
        // The size can also be refused for a file this account may not read; only a listing tells it from a free name.
        val alone = path.name.none { it in "*?[]{}~\\" } && path.name[0] != '-' && path.name[0] != '.'
        client.listHiddenFiles = true
        val found =
            try {
                if (alone) client.listFiles(path.name) else client.listFiles()
            } finally {
                client.listHiddenFiles = false
            }
        if (!FTPReply.isPositiveCompletion(client.replyCode)) {
            if (alone && client.replyCode in setOf(450, 550)) return null
            throw refused()
        }
        return found.filterNotNull().firstOrNull { it.name?.substringAfterLast('/') == path.name }?.let(::item)
    }

    private fun modified(path: RemotePath): Long =
        client.getModificationTime(path.toString())?.trim()?.take(14)
            ?.let { runCatching { Instant.from(Stamp.parse(it)).toEpochMilli() }.getOrNull() } ?: 0L

    override fun open(path: RemotePath): RemoteReadable = operation {
        // A 0 can also be a folder; for any other size the server refuses to send one.
        val size = size(path)?.takeIf { it > 0 } ?: stat(path)?.takeUnless { it.directory }?.size
            ?: throw RemoteStorageException(RemoteFailure.NOT_FOUND)
        object : RemoteReadable {
            override val size = size
            private var stream: InputStream? = null
            private var at = 0L

            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int = operation {
                if (position >= size) return@operation -1
                val current = stream
                if (current == null || position < at || position - at > SkipAhead) {
                    finish()
                    client.restartOffset = position
                    stream = client.retrieveFileStream(path.toString()) ?: throw refused()
                    at = position
                }
                val input = stream!!
                while (at < position) {
                    val skipped = input.skip(position - at)
                    if (skipped > 0) at += skipped
                    else if (input.read() >= 0) at++
                    else throw IOException("Unexpected end")
                }
                var done = 0
                while (done < length) {
                    cancellation.check()
                    val count = input.read(buffer, offset + done, length - done)
                    if (count < 0) {
                        // A transfer the server gave up on must not pass for a shorter file.
                        if (at < size) throw IOException("Unexpected end")
                        break
                    }
                    done += count
                    at += count
                }
                if (done == 0) -1 else done
            }

            private fun finish() {
                val open = stream ?: return
                stream = null
                runCatching { open.close() }
                // Stopping half way is answered with an error on purpose; only silence is a problem.
                try {
                    client.completePendingCommand()
                } catch (_: IOException) {
                    broken = true
                    throw RemoteStorageException(RemoteFailure.CONNECTION)
                }
            }

            override fun close() {
                runCatching { finish() }
            }
        }
    }

    override fun create(path: RemotePath): OutputStream = operation {
        requireFree(path)
        val output = client.storeFileStream(path.toString()) ?: throw notAllowed()
        object : OutputStream() {
            private var ended = false

            override fun write(value: Int) = operation { sending { output.write(value) } }

            override fun write(bytes: ByteArray, start: Int, length: Int) = operation {
                sending { output.write(bytes, start, length) }
            }

            /** A server that runs out of room closes the transfer, and says why on the other connection. */
            private inline fun sending(write: () -> Unit) {
                try {
                    write()
                } catch (error: java.io.IOException) {
                    ended = true
                    runCatching { output.close() }
                    val said = runCatching { client.completePendingCommand(); client.replyCode }.getOrNull()
                    if (said != null && ftpRefusal(said) == RemoteFailure.NO_SPACE) throw RemoteStorageException(RemoteFailure.NO_SPACE)
                    throw error
                }
            }

            override fun close() {
                if (ended) return
                ended = true
                operation {
                    output.close()
                    if (!client.completePendingCommand()) throw refused()
                }
            }
        }
    }

    override fun createFolder(path: RemotePath) = operation {
        requireFree(path)
        if (!client.makeDirectory(path.toString())) throw notAllowed()
    }

    /** The server alone decides whether the name is free, in one step; ALREADY_EXISTS when a folder is there. */
    fun makeFolder(path: RemotePath) = operation {
        var tries = 0
        while (!client.makeDirectory(path.toString())) {
            val failure = notAllowed()
            if (client.changeWorkingDirectory(path.toString())) throw RemoteStorageException(RemoteFailure.ALREADY_EXISTS)
            // Someone else may have removed it between both questions.
            if (++tries == 2) throw failure
        }
    }

    override fun move(from: RemotePath, to: RemotePath) = operation {
        // FTP has no "only if free", so this is the best that can be done here.
        requireFree(to)
        // Some servers refuse to rename the folder this connection is looking at.
        client.changeWorkingDirectory(from.parent!!.toString())
        if (!client.rename(from.toString(), to.toString())) throw refused()
    }

    override fun delete(path: RemotePath, directory: Boolean) = operation {
        // Some servers refuse to remove the folder this connection is looking at.
        if (directory) client.changeWorkingDirectory(path.parent!!.toString())
        val done = if (directory) client.removeDirectory(path.toString()) else client.deleteFile(path.toString())
        if (!done) throw refused()
    }

    override fun setModified(path: RemotePath, millis: Long) = operation {
        client.setModificationTime(path.toString(), Stamp.format(Instant.ofEpochMilli(millis)))
        Unit
    }

    private fun requireFree(path: RemotePath) {
        if (stat(path) != null) throw RemoteStorageException(RemoteFailure.ALREADY_EXISTS)
    }

    override fun close() {
        if (!broken) runCatching { client.sendCommand(FTPCmd.QUIT) }
        runCatching { client.disconnect() }
        cancellation.unregister(canceller)
    }

    private companion object {
        /** Reading a little further is cheaper than starting another transfer. */
        const val SkipAhead = 512L * 1024
        val Identity = setOf(RemoteFailure.IDENTITY_REQUIRED, RemoteFailure.IDENTITY_CHANGED)
        val AboveOrSame = Regex("^(?:[^ ]*;)?type=[cp]dir;", RegexOption.IGNORE_CASE)
        val Stamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
    }
}

internal fun ftpRefusal(reply: Int): RemoteFailure =
    when (reply) {
        530, 532 -> RemoteFailure.AUTHENTICATION
        550 -> RemoteFailure.NOT_FOUND
        553 -> RemoteFailure.PERMISSION
        452, 552 -> RemoteFailure.NO_SPACE
        in 500..504, 522, 534 -> RemoteFailure.UNSUPPORTED
        else -> RemoteFailure.CONNECTION
    }

internal fun ftpFailure(error: Exception): RemoteStorageException =
    when (error) {
        is RemoteStorageException -> error
        is IllegalArgumentException -> RemoteStorageException(RemoteFailure.INVALID_PATH)
        // Both sides could not agree on how to protect the connection. Any other error of this kind is the network.
        is javax.net.ssl.SSLHandshakeException,
        is javax.net.ssl.SSLProtocolException,
        is javax.net.ssl.SSLPeerUnverifiedException -> RemoteStorageException(RemoteFailure.UNSUPPORTED)
        else -> RemoteStorageException(RemoteFailure.CONNECTION)
    }
