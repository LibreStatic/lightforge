package com.librestatic.lightforge.core.remotestorage

import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.webdav.FakeWebDavServer
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.WritePermission
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteTrafficTest {
    @get:Rule val folder = TemporaryFolder()
    private val closing = mutableListOf<Closeable>()

    @After
    fun stop() {
        RemoteTraffic.backups = null
        closing.asReversed().forEach { runCatching { it.close() } }
    }

    /** Between the app and the server, it counts by itself what goes by. */
    private inner class Relay(private val to: Int) {
        val up = AtomicLong()
        val down = AtomicLong()
        private val listener = ServerSocket(0, 20, InetAddress.getLoopbackAddress()).also(closing::add)
        val port = listener.localPort

        init {
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val near = listener.accept()
                        val far = Socket(InetAddress.getLoopbackAddress(), to)
                        pass(near, far, up)
                        pass(far, near, down)
                    }
                }
            }
        }

        private fun pass(from: Socket, into: Socket, count: AtomicLong) =
            thread(isDaemon = true) {
                runCatching {
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = from.getInputStream().read(buffer)
                        if (read < 0) break
                        count.addAndGet(read.toLong())
                        into.getOutputStream().write(buffer, 0, read)
                    }
                }
                runCatching { into.close() }
                runCatching { from.close() }
            }
    }

    private fun profile(protocol: RemoteProtocol, port: Int, tls: Boolean = false, key: String? = null) =
        RemoteProfile(
            name = "NAS", protocol = protocol, host = "127.0.0.1", port = port, username = "ana", root = "/", tls = tls, trustedHostKey = key,
        )

    private fun connect(profile: RemoteProfile, count: RemoteTrafficCount, password: String = "clave"): RemoteBrowser =
        OwnStorageBrowserFactory().connect(profile, RemoteCredentials.Password(password.toCharArray()), RemoteCancellation(count))

    private fun identity(profile: RemoteProfile, password: String = "clave") =
        assertThrows(RemoteStorageException::class.java) { connect(profile, RemoteTrafficCount(), password) }.observedHostKey

    /** Sends one file and reads another one, both of [Bytes]. */
    private fun use(browser: RemoteBrowser) =
        browser.use {
            assertEquals(1, it.list(RemotePath.Root).items.size)
            it.open(RemotePath.parse("/a.jpg")).use { file ->
                val buffer = ByteArray(32 * 1024)
                var at = 0L
                while (at < file.size) at += file.read(at, buffer, 0, buffer.size)
            }
            it.create(RemotePath.parse("/b.jpg")).use { output -> output.write(ByteArray(Bytes)) }
        }

    private fun files(): File = folder.newFolder().also { File(it, "a.jpg").writeBytes(ByteArray(Bytes) { place -> (place * 31).toByte() }) }

    private fun assertSame(relay: Relay, count: RemoteTrafficCount) {
        // The last goodbye can still be on its way.
        val until = System.nanoTime() + 3_000_000_000
        while ((relay.up.get() != count.sentBytes || relay.down.get() != count.receivedBytes) && System.nanoTime() < until) Thread.sleep(10)
        assertEquals(relay.up.get(), count.sentBytes)
        // What the server says after the app hung up is not read by anybody.
        assertTrue("${relay.down} and ${count.receivedBytes}", relay.down.get() - count.receivedBytes in 0..200)
        assertTrue(count.sentBytes > Bytes && count.receivedBytes > Bytes)
    }

    @Test
    fun overSftpItIsWhatGoesThroughTheSocket() {
        val files = files()
        val server =
            SshServer.setUpDefaultServer().apply {
                host = "127.0.0.1"
                keyPairProvider = SimpleGeneratorHostKeyProvider().apply { algorithm = "RSA" }
                setPasswordAuthenticator { _, password, _ -> password == "clave" }
                subsystemFactories = listOf(SftpSubsystemFactory())
                fileSystemFactory = VirtualFileSystemFactory(files.toPath())
                start()
            }
        closing += Closeable { server.stop(true) }
        val relay = Relay(server.port)
        val key = identity(profile(RemoteProtocol.SFTP, server.port))
        val told = AtomicInteger()
        val count = RemoteTrafficCount { told.incrementAndGet() }
        use(connect(profile(RemoteProtocol.SFTP, relay.port, key = key), count))
        assertSame(relay, count)
        assertFalse(count.open)
        assertTrue("it says that it ended", told.get() > 0)
    }

    @Test
    fun overWebDavItIsWhatGoesThroughTheSocketAndUnderTlsAlmost() {
        for (tls in listOf(false, true)) {
            val server = FakeWebDavServer(files())
            closing += Closeable { server.web.shutdown() }
            if (tls) {
                val held = HeldCertificate.Builder().commonName("nas").build()
                server.web.useHttps(HandshakeCertificates.Builder().heldCertificate(held).build().sslSocketFactory(), false)
            }
            val relay = Relay(server.web.port)
            val key = if (tls) identity(profile(RemoteProtocol.WEBDAV, server.web.port, tls = true), "contraseña") else null
            val count = RemoteTrafficCount()
            use(connect(profile(RemoteProtocol.WEBDAV, relay.port, tls, key), count, "contraseña"))
            if (!tls) assertSame(relay, count)
            else {
                Thread.sleep(300)
                for ((real, counted) in listOf(relay.up.get() to count.sentBytes, relay.down.get() to count.receivedBytes))
                    assertTrue("$real and $counted", counted.toDouble() / real in 0.98..1.02)
            }
        }
    }

    @Test
    fun overFtpTheFilesCountTooAndNotOnlyTheOrders() {
        val listener = ListenerFactory().apply { port = 0 }.createListener()
        val files = files()
        val server =
            FtpServerFactory().apply {
                addListener("default", listener)
                userManager.save(
                    BaseUser().apply {
                        name = "ana"
                        password = "clave"
                        homeDirectory = files.path
                        authorities = listOf(WritePermission())
                    }
                )
            }.createServer().apply { start() }
        closing += Closeable { server.stop() }
        val count = RemoteTrafficCount()
        use(connect(profile(RemoteProtocol.FTP, listener.port), count))
        for (bytes in listOf(count.sentBytes, count.receivedBytes)) assertTrue("$bytes", bytes in Bytes + 50L..Bytes + 5_000L)
        assertFalse(count.open)
    }

    /** There is no server of this kind for tests: one that hangs up is enough to see that its sockets are counted. */
    @Test
    fun overSmbItIsWhatGoesThroughTheSocket() {
        val received = AtomicLong()
        val listener = ServerSocket(0, 5, InetAddress.getLoopbackAddress()).also(closing::add)
        thread(isDaemon = true) {
            runCatching {
                while (true) listener.accept().use { socket ->
                    val input = java.io.DataInputStream(socket.getInputStream())
                    val length = input.readInt()
                    input.readFully(ByteArray(length))
                    received.addAndGet(length + 4L)
                }
            }
        }
        val count = RemoteTrafficCount()
        assertThrows(RemoteStorageException::class.java) {
            connect(profile(RemoteProtocol.SMB, listener.localPort, tls = true).copy(root = "", share = "fotos"), count)
        }
        assertTrue(received.get() > 0)
        assertEquals(received.get(), count.sentBytes)
        assertFalse(count.open)
    }

    @Test
    fun theBackupsCountByThemselves() {
        val server = FakeWebDavServer(files())
        closing += Closeable { server.web.shutdown() }
        val counts = mutableMapOf<String, RemoteTrafficCount>()
        RemoteTraffic.backups = { id -> counts.getOrPut(id) { RemoteTrafficCount() } }
        val profile = profile(RemoteProtocol.WEBDAV, server.web.port)
        fun password() = RemoteCredentials.Password("contraseña".toCharArray())
        OwnStorageConnectionFactory().connect(profile, password(), RemoteCancellation()).use { it.list() }
        assertTrue(counts.getValue(profile.id).receivedBytes > 0)
        val album = RemoteTrafficCount()
        val before = counts.getValue(profile.id).receivedBytes
        connect(profile, album, "contraseña").use { it.list(RemotePath.Root) }
        assertTrue(album.receivedBytes > 0)
        assertEquals("nothing counts twice", before, counts.getValue(profile.id).receivedBytes)
    }

    private companion object {
        const val Bytes = 1_000_000
    }
}
