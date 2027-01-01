package com.librestatic.lightforge.core.remotestorage.browse

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The same contract against servers people run, not test doubles. They have to be installed on this
 * computer, so it only runs when asked for: LIGHTFORGE_REAL_SERVERS=1 with rclone and smbd in the path.
 */
abstract class InstalledServerContract(private val protocol: RemoteProtocol, private val program: String) :
    RemoteBrowserContract() {
    private lateinit var work: File
    private lateinit var server: Process
    protected val port = ServerSocket(0).use { it.localPort }
    private var trusted: String? = null

    /** The account and password exist only for this run. */
    protected open val user = "ana"
    protected val password = "p-" + java.util.UUID.randomUUID()

    protected abstract fun command(work: File): List<String>

    @Before
    fun start() {
        assumeTrue(System.getenv("LIGHTFORGE_REAL_SERVERS") == "1")
        assumeTrue(System.getenv("PATH").split(':').any { File(it, program).canExecute() })
        work = Files.createTempDirectory("lightforge-server").toFile()
        server = ProcessBuilder(command(work)).redirectErrorStream(true).redirectOutput(File(work, "log")).start()
        val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (runCatching { Socket("127.0.0.1", port).close() }.isFailure) {
            check(server.isAlive && System.nanoTime() < limit) { File(work, "log").readText() }
            Thread.sleep(50)
        }
        if (protocol == RemoteProtocol.SFTP || protocol == RemoteProtocol.WEBDAV) {
            trusted = assertFailure(RemoteFailure.IDENTITY_REQUIRED) { browse() }.observedHostKey
        }
    }

    @After
    fun stop() {
        if (::server.isInitialized) server.destroy()
        if (::work.isInitialized) work.deleteRecursively()
    }

    override fun browse() =
        OwnStorageBrowserFactory().connect(
            RemoteProfile(
                name = "NAS", protocol = protocol, host = "127.0.0.1", port = port, username = user, root = "/",
                share = if (protocol == RemoteProtocol.SMB) "fotos" else "", trustedHostKey = trusted,
                // This FTP server only speaks the old form of TLS; FtpRemoteBrowserTest covers the current one.
                tls = protocol != RemoteProtocol.FTP,
            ),
            RemoteCredentials.Password(password.toCharArray()),
            RemoteCancellation(),
        )

    /** A date that did not move would hide what came: such a server must not tell it at all. */
    @Test
    fun theDateOfAFolderMovesWithWhatIsInside() {
        val folder = File(files, "viaje").apply { mkdir() }
        File(folder, "a.jpg").writeBytes(ByteArray(3))
        val old = 1_600_000_000_000
        browse().use { browser ->
            val path = RemotePath.parse("/viaje")
            fun afterwards(what: String, change: () -> Unit) {
                folder.setLastModified(old)
                val before = browser.folderTime(path) ?: return
                assertEquals(what, before, browser.folderTime(path))
                change()
                assertNotEquals(what, before, browser.folderTime(path))
            }
            afterwards("a new file") { File(folder, "b.jpg").writeBytes(ByteArray(3)) }
            afterwards("another name") { File(folder, "b.jpg").renameTo(File(folder, "c.jpg")) }
            afterwards("one less") { File(folder, "c.jpg").delete() }
            folder.setLastModified(old)
            println("DATE $protocol " + browser.folderTime(path))
        }
    }

    protected fun certificate(work: File): List<String> {
        val held = HeldCertificate.Builder().commonName("nas.casa").addSubjectAlternativeName("nas.casa").rsa2048().build()
        val certificate = File(work, "cert.pem").apply { writeText(held.certificatePem()) }
        val key = File(work, "key.pem").apply { writeText(held.privateKeyPkcs8Pem()) }
        return listOf("--cert", certificate.path, "--key", key.path)
    }

    protected fun rclone(kind: String, vararg more: String) =
        listOf("rclone", "serve", kind, files.path, "--config", "/dev/null", "--addr", "127.0.0.1:$port", "--user", user, "--pass", password, "--vfs-cache-mode", "off", "--dir-cache-time", "0s") + more
}

class InstalledSftpTest : InstalledServerContract(RemoteProtocol.SFTP, "rclone") {
    override fun command(work: File) = rclone("sftp", "--cache-dir", work.path)
}

class InstalledWebDavTest : InstalledServerContract(RemoteProtocol.WEBDAV, "rclone") {
    override fun command(work: File) = rclone("webdav", "--cache-dir", work.path) + certificate(work)
}

class InstalledFtpTest : InstalledServerContract(RemoteProtocol.FTP, "rclone") {
    override fun command(work: File) = rclone("ftp", "--cache-dir", work.path)
}

class InstalledSmbTest : InstalledServerContract(RemoteProtocol.SMB, "smbd") {
    // Samba shows a name Windows would refuse, such as one with "?", in a short form.
    override val oddName = "50% + más #1.jpg"

    // Without root, Samba can only act as whoever starts it.
    override val user: String = System.getProperty("user.name")

    /** As the "Hidden" box of Windows leaves them; Samba also marks the names that start with a dot. */
    @Test
    fun saysWhatIsMarkedAsHidden() {
        listOf("viaje", "privadas", ".punto").forEach { File(files, it).mkdir() }
        listOf("a.jpg", "b.jpg").forEach { File(files, it).writeBytes(ByteArray(3)) }
        assumeTrue(System.getenv("PATH").split(':').any { File(it, "smbclient").canExecute() })
        val account = File.createTempFile("smb", ".account").apply { writeText("username=$user\npassword=$password\n") }
        try {
            val said =
                ProcessBuilder(
                    "smbclient", "//127.0.0.1/fotos", "-p", "$port", "-A", account.path, "-s", "/dev/null",
                    "-c", "setmode privadas +h; setmode b.jpg +h",
                ).redirectErrorStream(true).start().run { inputStream.bufferedReader().readText().also { waitFor() } }
            browse().use { browser ->
                val items = browser.list(RemotePath.Root).items
                assertEquals(said, setOf("privadas", ".punto", "b.jpg"), items.filter { it.hidden }.map { it.name }.toSet())
                assertEquals(setOf("viaje", "a.jpg"), items.filterNot { it.hidden }.map { it.name }.toSet())
                assertEquals(true, browser.stat(RemotePath.parse("/privadas"))?.hidden)
                assertEquals(false, browser.stat(RemotePath.parse("/viaje"))?.hidden)
            }
        } finally {
            account.delete()
        }
    }

    override fun command(work: File): List<String> {
        val config = File(work, "smb.conf")
        config.writeText(
            """
            [global]
            server role = standalone server
            server min protocol = SMB3_00
            server smb encrypt = required
            smb ports = $port
            interfaces = 127.0.0.1
            bind interfaces only = yes
            passdb backend = tdbsam:$work/passdb.tdb
            private dir = $work
            state directory = $work
            cache directory = $work
            lock directory = $work
            pid directory = $work
            ncalrpc dir = $work/rpc
            load printers = no
            disable spoolss = yes
            [fotos]
            path = $files
            read only = no
            """.trimIndent(),
        )
        val add = ProcessBuilder("pdbedit", "-s", config.path, "-a", "-t", "-u", user).redirectErrorStream(true).start()
        add.outputStream.bufferedWriter().use { it.write("$password\n$password\n") }
        val said = add.inputStream.bufferedReader().readText()
        check(add.waitFor() == 0) { said }
        // In a session of its own: when it ends it signals its whole process group.
        return listOf("setsid", "smbd", "-F", "--no-process-group", "--debug-stdout", "-s", config.path)
    }
}
