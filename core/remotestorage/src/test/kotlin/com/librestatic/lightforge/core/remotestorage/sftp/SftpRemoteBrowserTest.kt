package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowserContract
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.listFollowingLinks
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.server.session.ServerSession
import org.apache.sshd.sftp.SftpModuleProperties
import org.apache.sshd.sftp.server.FileHandle
import org.apache.sshd.sftp.server.SftpEventListener
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SftpRemoteBrowserTest : RemoteBrowserContract() {
    private lateinit var server: SshServer
    private lateinit var hostKey: String
    private val sent = AtomicLong()

    @Before
    fun start() {
        server = SshServer.setUpDefaultServer().apply {
            host = "127.0.0.1"
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider().apply { algorithm = "RSA" }
            setPasswordAuthenticator { user, password, _ -> user == "ana" && password == "clave" }
            subsystemFactories = listOf(
                SftpSubsystemFactory().apply {
                    addSftpEventListener(object : SftpEventListener {
                        override fun read(
                            session: ServerSession, remoteHandle: String, localHandle: FileHandle, offset: Long,
                            data: ByteArray, dataOffset: Int, dataLen: Int, readLen: Int, thrown: Throwable?,
                        ) { sent.addAndGet(readLen.coerceAtLeast(0).toLong()) }
                    })
                },
            )
            fileSystemFactory = VirtualFileSystemFactory(files.toPath())
            start()
        }
        hostKey = assertFailure(RemoteFailure.IDENTITY_REQUIRED) { connect(profile(null)) }.observedHostKey!!
    }

    @After
    fun stop() = server.stop(true)

    private fun profile(key: String?) =
        RemoteProfile(
            name = "NAS", protocol = RemoteProtocol.SFTP, host = "127.0.0.1", port = server.port,
            username = "ana", root = "/", trustedHostKey = key,
        )

    private fun connect(profile: RemoteProfile, password: String = "clave"): RemoteBrowser =
        OwnStorageBrowserFactory().connect(profile, RemoteCredentials.Password(password.toCharArray()), RemoteCancellation())

    override fun browse() = connect(profile(hostKey))

    /** Passes on what goes to and comes from [to], each piece [oneWayMillis] later, as a server far away would. */
    private class DelayingRelay(private val to: Int, private val oneWayMillis: Long) : java.io.Closeable {
        private val server = java.net.ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        private val sockets = java.util.Collections.synchronizedList(mutableListOf<java.net.Socket>())
        val port = server.localPort

        init {
            daemon {
                while (true) {
                    val near = server.accept()
                    val far = java.net.Socket("127.0.0.1", to)
                    sockets += near
                    sockets += far
                    pass(near, far)
                    pass(far, near)
                }
            }
        }

        private fun daemon(work: () -> Unit) = kotlin.concurrent.thread(isDaemon = true) { runCatching(work) }

        private fun pass(from: java.net.Socket, into: java.net.Socket) {
            val queue = java.util.concurrent.LinkedBlockingQueue<Pair<Long, ByteArray>>()
            daemon {
                val buffer = ByteArray(65_536)
                while (true) {
                    val read = from.getInputStream().read(buffer)
                    if (read < 0) break
                    queue.put(System.nanoTime() + oneWayMillis * 1_000_000 to buffer.copyOf(read))
                }
            }
            daemon {
                while (true) {
                    val (due, data) = queue.take()
                    Thread.sleep(maxOf(0, (due - System.nanoTime()) / 1_000_000))
                    into.getOutputStream().write(data)
                }
            }
        }

        override fun close() {
            server.close()
            synchronized(sockets) { sockets.forEach { it.close() } }
        }
    }

    /** A server with other keys, as a reinstalled one or an impostor, never hears the user name or the password. */
    @Test
    fun aServerWithAnotherIdentityIsNeverSignedInTo() {
        var asked = 0
        server.setPasswordAuthenticator { _, _, _ -> asked++; true }
        val failure = assertFailure(RemoteFailure.IDENTITY_CHANGED) { connect(profile("SHA256:" + "A".repeat(43)), "clave") }
        assertEquals(hostKey, failure.observedHostKey)
        assertEquals(0, asked)
    }

    /** Asking who it is leaves no failed sign-in behind, even when it is the confirmed server. */
    @Test
    fun askingWhoItIsTriesNoSignIn() {
        var asked = 0
        server.setPasswordAuthenticator { _, _, _ -> asked++; false }
        assertFailure(RemoteFailure.AUTHENTICATION) {
            OwnStorageBrowserFactory().connect(
                profile(hostKey), RemoteCredentials.Password(charArrayOf('-')), RemoteCancellation(identityOnly = true),
            )
        }
        assertEquals(0, asked)
    }

    @Test
    fun connectingWritesNothing() {
        browse().close()
        assertEquals(emptyList<File>(), files.listFiles()!!.toList())
    }

    @Test
    fun aWrongPasswordIsNamedAsSuch() {
        assertFailure(RemoteFailure.AUTHENTICATION) { connect(profile(hostKey), "otra") }
    }

    @Test
    fun followsLinksAndSkipsBrokenOnesWhereNoLimitWasSet() {
        File(files, "real").mkdir()
        Files.createSymbolicLink(File(files, "enlace").toPath(), File("real").toPath())
        Files.createSymbolicLink(File(files, "roto").toPath(), File("nada").toPath())
        browse().use { browser ->
            val names = browser.listFollowingLinks(RemotePath.Root).items.associate { it.name to it.directory }
            assertEquals(mapOf("real" to true, "enlace" to true), names)
        }
    }

    @Test
    fun saysWhatIsALink() {
        File(files, "album/dentro").mkdirs()
        File(files, "album/foto.jpg").writeText("1")
        File(files, "fuera").mkdir()
        Files.createSymbolicLink(File(files, "album/afuera").toPath(), File("../fuera").toPath())
        Files.createSymbolicLink(File(files, "album/otra.jpg").toPath(), File("foto.jpg").toPath())
        browse().use { browser ->
            // Without its size or whether it is a folder, which would take asking about what is out of the album.
            val links = browser.list(RemotePath.parse("/album")).items.map { listOf(it.name, it.directory, if (it.directory) 0L else it.size, it.link, it.target) }.toSet()
            assertEquals(
                setOf(
                    listOf("dentro", true, 0L, false, null),
                    listOf("foto.jpg", false, 1L, false, null),
                    listOf("afuera", false, 0L, true, "../fuera"),
                    listOf("otra.jpg", false, 0L, true, "foto.jpg"),
                ),
                links,
            )
        }
    }

    @Test
    fun keepsTheDateOfAnUpload() {
        browse().use { browser ->
            val path = RemotePath.parse("/foto.jpg")
            browser.create(path).use { it.write(1) }
            browser.setModified(path, 1_500_000_000_000)
            assertEquals(1_500_000_000_000, browser.stat(path)!!.modifiedMillis)
        }
    }

    @Test
    fun eachByteIsSentOnlyOnceWhateverTheServerGivesAtATime() {
        val content = ByteArray(1_000_003) { (it * 31 + it / 7).toByte() }
        File(files, "foto.jpg").writeBytes(content)
        for (most in listOf(32_768, 40_000, 65_536)) {
            SftpModuleProperties.MAX_READDATA_PACKET_LENGTH.set(server, most)
            sent.set(0)
            browse().use { browser ->
                browser.open(RemotePath.parse("/foto.jpg")).use { file ->
                    val buffer = ByteArray(256 * 1024 + 5)
                    val got = java.io.ByteArrayOutputStream()
                    while (true) {
                        val count = file.read(got.size().toLong(), buffer, 5, buffer.size - 5)
                        if (count <= 0) break
                        got.write(buffer, 5, count)
                    }
                    assertTrue("$most", content.contentEquals(got.toByteArray()))
                }
            }
            assertEquals("$most", content.size.toLong(), sent.get())
        }
    }

    @Test
    fun aServerThatGivesLessThanAskedIsAskedOnlyForTheRest() {
        val content = ByteArray(700_001) { (it * 31 + it / 7).toByte() }
        File(files, "foto.jpg").writeBytes(content)
        SftpModuleProperties.MAX_READDATA_PACKET_LENGTH.set(server, 32_768)
        SSHClient().use { ssh ->
            ssh.addHostKeyVerifier(PromiscuousVerifier())
            ssh.connect("127.0.0.1", server.port)
            ssh.authPassword("ana", "clave")
            ssh.newSFTPClient().use { sftp ->
                SftpPieces.open(sftp.sftpEngine, "/foto.jpg", pieceBytes = 100_000).use { file ->
                    val buffer = ByteArray(content.size + 10)
                    assertEquals(content.size, file.read(0, buffer, 0, buffer.size) {})
                    assertTrue(content.contentEquals(buffer.copyOf(content.size)))
                }
            }
        }
        assertEquals(content.size.toLong(), sent.get())
    }

    /** On a far server every wait counts: one to open and look at the file, one for what is in it, none to close. */
    @Test
    fun aSmallFileIsReadWithTwoWaits() {
        val content = ByteArray(150_000) { it.toByte() }
        File(files, "foto.jpg").writeBytes(content)
        DelayingRelay(server.port, oneWayMillis = 150).use { relay ->
            connect(profile(hostKey).copy(port = relay.port)).use { browser ->
                val buffer = ByteArray(content.size)
                // The first request of a channel can carry more than the file itself.
                browser.open(RemotePath.parse("/foto.jpg")).use { it.read(0, buffer, 0, buffer.size) }
                val from = System.nanoTime()
                browser.open(RemotePath.parse("/foto.jpg")).use { assertEquals(content.size, it.read(0, buffer, 0, buffer.size)) }
                val millis = (System.nanoTime() - from) / 1_000_000
                // Two waits of 300 ms. It was four of them, which is 1 200 ms.
                assertTrue("$millis ms", millis < 900)
                assertTrue(content.contentEquals(buffer))
            }
        }
    }

    @Test
    fun aFileThatGotShorterEndsWhereItEnds() {
        val file = File(files, "foto.jpg").apply { writeBytes(ByteArray(300_000) { 7 }) }
        browse().use { browser ->
            browser.open(RemotePath.parse("/foto.jpg")).use { open ->
                java.io.RandomAccessFile(file, "rw").use { it.setLength(100_001) }
                val buffer = ByteArray(256 * 1024)
                assertEquals(100_001, open.read(0, buffer, 0, buffer.size))
                assertEquals(-1, open.read(100_001, buffer, 0, buffer.size))
            }
        }
    }

    @Test
    fun severalReadersShareOneConnection() {
        val content = ByteArray(400_000) { it.toByte() }
        repeat(4) { File(files, "$it.jpg").writeBytes(content) }
        browse().use { browser ->
            assertTrue(browser.concurrent)
            val failures = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
            (0 until 4).map { index ->
                Thread {
                    runCatching {
                        browser.open(RemotePath.parse("/$index.jpg")).use { file ->
                            val buffer = ByteArray(content.size)
                            assertEquals(content.size, file.read(0, buffer, 0, buffer.size))
                            assertTrue(content.contentEquals(buffer))
                        }
                    }.onFailure(failures::add)
                }.also(Thread::start)
            }.forEach(Thread::join)
            assertEquals(emptyList<Throwable>(), failures.toList())
        }
    }
}
