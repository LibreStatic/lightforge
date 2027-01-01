package com.librestatic.lightforge.core.remotestorage.ftp

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowserContract
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import okhttp3.tls.HeldCertificate
import org.apache.ftpserver.DataConnectionConfigurationFactory
import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.ftplet.DefaultFtpReply
import org.apache.ftpserver.ftplet.DefaultFtplet
import org.apache.ftpserver.ftplet.FtpRequest
import org.apache.ftpserver.ftplet.FtpSession
import org.apache.ftpserver.ftplet.Ftplet
import org.apache.ftpserver.ftplet.FtpletResult
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.ssl.SslConfiguration
import org.apache.ftpserver.ssl.SslConfigurationFactory
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.WritePermission
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A real server on this computer; [ownCertificateForFiles] shows another identity on the connections that carry files. */
internal class FtpTestServer(
    files: File,
    tls: Boolean,
    ownCertificateForFiles: Boolean = false,
    private val version: String? = null,
    folderSize: Long? = null,
) : Closeable {
    val signedIn = AtomicInteger()
    /** User names the server was told, whether the sign-in then worked or not. */
    val named = AtomicInteger()
    private val server: FtpServer
    val port: Int

    init {
        val listener = ListenerFactory().apply { port = 0 }
        if (tls) {
            listener.sslConfiguration = certificate()
            if (ownCertificateForFiles)
                listener.dataConnectionConfiguration =
                    DataConnectionConfigurationFactory().apply { sslConfiguration = certificate() }.createDataConnectionConfiguration()
        }
        val created = listener.createListener()
        server = FtpServerFactory().apply {
            addListener("default", created)
            // The server empties this map when it stops.
            ftplets = mutableMapOf<String, Ftplet>(
                "count" to object : DefaultFtplet() {
                    override fun onLogin(session: FtpSession, request: FtpRequest): FtpletResult? {
                        signedIn.incrementAndGet()
                        return null
                    }

                    /** With [folderSize], as the servers that describe nothing and give a size for a folder too. */
                    override fun beforeCommand(session: FtpSession, request: FtpRequest): FtpletResult? {
                        if (request.command.equals("USER", ignoreCase = true)) named.incrementAndGet()
                        val answer =
                            when {
                                folderSize == null -> null
                                request.command.equals("MLST", ignoreCase = true) -> DefaultFtpReply(500, "Not here")
                                request.command.equals("SIZE", ignoreCase = true) && File(files, request.argument).isDirectory ->
                                    DefaultFtpReply(213, "$folderSize")
                                else -> null
                            } ?: return super.beforeCommand(session, request)
                        session.write(answer)
                        return FtpletResult.SKIP
                    }
                },
            )
            userManager.save(
                BaseUser().apply {
                    name = "ana"
                    password = "clave"
                    homeDirectory = files.path
                    authorities = listOf(WritePermission())
                },
            )
        }.createServer().apply { start() }
        port = created.port
    }

    private fun certificate(): SslConfiguration {
        val held = HeldCertificate.Builder().commonName("nas.casa").addSubjectAlternativeName("nas.casa").rsa2048().build()
        val store = File.createTempFile("ftp", ".p12").apply { deleteOnExit() }
        KeyStore.getInstance("PKCS12").apply {
            load(null)
            setKeyEntry("nas", held.keyPair.private, "secreto".toCharArray(), arrayOf(held.certificate))
            store.outputStream().use { store(it, "secreto".toCharArray()) }
        }
        return SslConfigurationFactory().apply {
            keystoreFile = store
            keystoreType = "PKCS12"
            keystorePassword = "secreto"
            keyPassword = "secreto"
            version?.let { setSslProtocol(it) }
        }.createSslConfiguration()
    }

    override fun close() = server.stop()
}

private fun connect(port: Int, tls: Boolean, trusted: String?, password: String = "clave") =
    OwnStorageBrowserFactory().connect(
        RemoteProfile(
            name = "NAS", protocol = RemoteProtocol.FTP, host = "127.0.0.1", port = port,
            username = "ana", root = "/", tls = tls, trustedHostKey = trusted,
        ),
        RemoteCredentials.Password(password.toCharArray()),
        RemoteCancellation(),
    )

abstract class FtpContract(private val tls: Boolean) : RemoteBrowserContract() {
    internal var server: FtpTestServer? = null
    protected var trusted: String? = null

    protected fun identityOnly() =
        OwnStorageBrowserFactory().connect(
            RemoteProfile(
                name = "NAS", protocol = RemoteProtocol.FTP, host = "127.0.0.1", port = server!!.port,
                username = "ana", root = "/", tls = tls, trustedHostKey = trusted,
            ),
            RemoteCredentials.Password(charArrayOf('-')),
            RemoteCancellation(identityOnly = true),
        )

    @Before
    fun start() {
        server = FtpTestServer(files, tls)
        if (tls) trusted = assertFailure(RemoteFailure.IDENTITY_REQUIRED) { connect("clave") }.observedHostKey
    }

    @After
    fun stop() = server!!.close()

    protected fun connect(password: String) = connect(server!!.port, tls, trusted, password)

    override fun browse() = connect("clave")

    @Test
    fun aWrongPasswordIsNamedAsSuch() {
        assertFailure(RemoteFailure.AUTHENTICATION) { connect("otra") }
    }
}

class FtpRemoteBrowserTest : FtpContract(tls = false) {
    @Test
    fun aConnectionThatBreaksHalfWayIsTriedAgain() {
        assertEquals(RemoteFailure.CONNECTION, ftpFailure(javax.net.ssl.SSLException("Connection reset")).failure)
        assertEquals(RemoteFailure.UNSUPPORTED, ftpFailure(javax.net.ssl.SSLHandshakeException("no common version")).failure)
    }

    @Test
    fun understandsTheAbilitiesOfAServerThatEndsLinesItsOwnWay() {
        val expected = setOf("UTF8", "MLST", "SIZE")
        for (end in listOf("\r\n", "\n"))
            assertEquals(expected, ftpFeatures(listOf("211-Extensions supported:", " UTF8", " MLST type*;size*;", " size", "211 END", "").joinToString(end)))
    }
}

class FtpWithSizesForFoldersTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun aFolderIsNeverTakenForAFile() {
        for (size in listOf(0L, 4_096L)) {
            val top = folder.newFolder()
            val inside = File(top, "Viaje a Córdoba").apply { mkdir() }
            File(inside, "mamá.jpg").writeBytes(ByteArray(7))
            File(inside, "vacía.jpg").createNewFile()
            FtpTestServer(top, tls = false, folderSize = size).use { server ->
                connect(server.port, tls = false, trusted = null).use { browser ->
                    val path = RemotePath.parse("/Viaje a Córdoba")
                    assertEquals(true, browser.stat(path)?.directory)
                    assertEquals(false, browser.stat(path.child("mamá.jpg"))?.directory)
                    assertEquals(7L, browser.stat(path.child("mamá.jpg"))?.size)
                    assertEquals(null, browser.stat(path.child("otra.jpg")))
                    browser.open(path.child("vacía.jpg")).use { assertEquals(-1, it.read(0, ByteArray(4), 0, 4)) }
                    assertThrows(RemoteStorageException::class.java) {
                        browser.open(path).use { it.read(0, ByteArray(4), 0, 4) }
                    }
                    // Both start right after looking at the folder.
                    val other = RemotePath.parse("/Otro año")
                    browser.stat(path)
                    browser.move(path, other)
                    assertEquals(null, browser.stat(path))
                    assertEquals(true, browser.stat(other)?.directory)
                    val refused = assertThrows(RemoteStorageException::class.java) { browser.createFolder(other) }
                    assertEquals(RemoteFailure.ALREADY_EXISTS, refused.failure)
                    browser.delete(other.child("mamá.jpg"), directory = false)
                    browser.delete(other.child("vacía.jpg"), directory = false)
                    browser.stat(other)
                    browser.delete(other, directory = true)
                    assertEquals(emptyList<String>(), top.list()!!.toList())
                }
            }
        }
    }
}

class FtpWithoutProtectionTest {
    /** The person is told what the server lacks; the password is never sent in the open instead. */
    @Test
    fun aServerThatCannotProtectTheConnectionSaysSo() {
        val heard = CopyOnWriteArrayList<String>()
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { listener ->
            thread(isDaemon = true) {
                runCatching {
                    listener.accept().use { socket ->
                        val out = socket.getOutputStream()
                        out.write("220 hola\r\n".toByteArray()); out.flush()
                        socket.getInputStream().bufferedReader().forEachLine {
                            heard += it
                            out.write("500 no\r\n".toByteArray()); out.flush()
                        }
                    }
                }
            }
            val error = org.junit.Assert.assertThrows(RemoteStorageException::class.java) {
                connect(listener.localPort, tls = true, trusted = null)
            }
            assertEquals(RemoteFailure.UNSUPPORTED, error.failure)
            assertEquals(RemoteRefusal.UNPROTECTED_ONLY, error.refusal)
        }
        assertEquals(heard.toString(), emptyList<String>(), heard.filter { it.startsWith("USER") || it.startsWith("PASS") })
    }
}

class FtpsWithAnotherCertificateForFilesTest {
    @get:Rule val folder = TemporaryFolder()

    /** Somebody in the middle could leave the main connection alone and answer the ones that carry the files. */
    @Test
    fun aFileIsNotSentToAServerThatIsNotTheConfirmedOne() {
        FtpTestServer(folder.root, tls = true, ownCertificateForFiles = true).use { server ->
            val shown = org.junit.Assert.assertThrows(RemoteStorageException::class.java) { connect(server.port, true, null) }
            connect(server.port, true, shown.observedHostKey).use { browser ->
                val error = org.junit.Assert.assertThrows(RemoteStorageException::class.java) {
                    browser.create(RemotePath.parse("/foto.jpg")).use { it.write(1) }
                }
                assertEquals(RemoteFailure.IDENTITY_CHANGED, error.failure)
                assertEquals("The next answer could belong to that attempt", false, browser.connected)
            }
            assertEquals(0L, folder.root.listFiles().orEmpty().sumOf { it.length() })
        }
    }
}

class FtpsWithOnlyTheNewestTlsTest {
    @get:Rule val folder = TemporaryFolder()

    /**
     * Each ticket of TLS 1.3 works once and an upload brings none, so the main connection is opened again on the way.
     * Nothing of it is noticed: the files, the folder in use and a read that starts half way are the same.
     */
    @Test
    fun theTicketsNeverRunOut() {
        FtpTestServer(folder.root, tls = true, version = "TLSv1.3").use { server ->
            val shown = org.junit.Assert.assertThrows(RemoteStorageException::class.java) { connect(server.port, true, null) }
            val before = server.signedIn.get()
            connect(server.port, true, shown.observedHostKey).use { browser ->
                val album = RemotePath.parse("/album")
                browser.createFolder(album)
                val files = (1..8).associate { "foto $it.jpg" to ByteArray(30_000 + it) { at -> (at * it).toByte() } }
                for ((name, bytes) in files) browser.create(album.child(name)).use { it.write(bytes) }
                assertEquals(files.keys, browser.list(album).items.map { it.name }.toSet())
                for ((name, bytes) in files) {
                    val part = ByteArray(1000)
                    assertEquals(1000, browser.open(album.child(name)).use { it.read(20_000, part, 0, 1000) })
                    org.junit.Assert.assertArrayEquals(name, bytes.copyOfRange(20_000, 21_000), part)
                }
            }
            assertTrue("It never needed new tickets", server.signedIn.get() - before > 1)
        }
    }
}

class FtpsRemoteBrowserTest : FtpContract(tls = true) {
    @Test
    fun askingWhoItIsNeverSendsTheUserName() {
        val before = server!!.named.get()
        assertFailure(RemoteFailure.AUTHENTICATION) { identityOnly() }
        assertEquals(before, server!!.named.get())
    }

    @Test
    fun anotherCertificateIsReported() {
        val confirmed = trusted
        trusted = "SHA256:" + "A".repeat(43)
        assertNotEquals(confirmed, trusted)
        assertFailure(RemoteFailure.IDENTITY_CHANGED) { connect("clave") }
    }
}
