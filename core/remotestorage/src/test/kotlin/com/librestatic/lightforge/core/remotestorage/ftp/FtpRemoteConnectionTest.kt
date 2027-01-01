package com.librestatic.lightforge.core.remotestorage.ftp

import com.librestatic.lightforge.core.remotestorage.OwnStorageConnectionFactory
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteConnection
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteDigest
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteManagedConnection
import com.librestatic.lightforge.core.remotestorage.RemoteManagedMoveState
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.command.AbstractCommand
import org.apache.ftpserver.command.CommandFactoryFactory
import org.apache.ftpserver.ftplet.DefaultFtpReply
import org.apache.ftpserver.ftplet.FtpRequest
import org.apache.ftpserver.impl.FtpIoSession
import org.apache.ftpserver.impl.FtpServerContext
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.ConcurrentLoginPermission
import org.apache.ftpserver.usermanager.impl.WritePermission
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

abstract class FtpBackupContract(private val describesFiles: Boolean) {
    @get:Rule val folder = TemporaryFolder()
    private val files: File
        get() = folder.root

    private var server: FtpServer? = null
    private var port = 0

    @Before fun start() = serve(writable = true)

    private fun serve(writable: Boolean) {
        server?.stop()
        val created = ListenerFactory().apply { port = 0 }.createListener()
        server = FtpServerFactory().apply {
            addListener("default", created)
            if (!describesFiles) {
                // As vsftpd: nothing about one file but its size and its date.
                commandFactory = CommandFactoryFactory().apply { addCommand("FEAT", Unknown); addCommand("MLST", Unknown) }
                    .createCommandFactory()
            }
            userManager.save(
                BaseUser().apply {
                    name = "ana"
                    password = "clave"
                    homeDirectory = files.path
                    authorities = listOfNotNull(WritePermission().takeIf { writable }, ConcurrentLoginPermission(10, 10))
                },
            )
        }.createServer().apply { start() }
        port = created.port
    }

    private object Unknown : AbstractCommand() {
        override fun execute(session: FtpIoSession, context: FtpServerContext, request: FtpRequest) {
            session.resetState()
            session.write(DefaultFtpReply(502, "Not here"))
        }
    }

    @After fun stop() = server!!.stop()

    private fun profile() =
        RemoteProfile(
            name = "NAS", protocol = RemoteProtocol.FTP, host = "127.0.0.1", port = port,
            username = "ana", root = "/", tls = false,
        )

    private fun password() = RemoteCredentials.Password("clave".toCharArray())

    private fun backup() = OwnStorageConnectionFactory().connect(profile(), password(), RemoteCancellation()) as RemoteManagedConnection

    private fun digest(bytes: ByteArray) =
        RemoteDigest(
            bytes.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) },
        )

    private fun RemoteConnection.copy(name: String, bytes: ByteArray, staging: String = ".$name.partial") {
        createExclusive(staging).use { it.write(bytes) }
        publishNoReplace(staging, name, digest(bytes))
    }

    private fun failure(block: () -> Unit): RemoteFailure =
        try {
            block()
            throw AssertionError("It did not fail")
        } catch (error: RemoteStorageException) {
            error.failure
        }

    @Test
    fun copiesAPhotoAndReadsItBack() {
        val photo = ByteArray(300_000) { (it * 31).toByte() }
        backup().use { connection ->
            assertTrue(connection.capabilities.atomicPublish)
            assertFalse(connection.capabilities.encrypted)
            connection.copy("Foto de mamá (1).jpg", photo)
            assertEquals(listOf("Foto de mamá (1).jpg"), connection.list().map { it.name })
            assertArrayEquals(photo, connection.openRead("Foto de mamá (1).jpg").use { it.readBytes() })
            assertArrayEquals(photo.copyOfRange(1000, photo.size), connection.openRead("Foto de mamá (1).jpg", 1000).use { it.readBytes() })
            assertEquals(emptyList<String>(), connection.residualNames)
        }
        // Neither the checks nor the reservations leave anything behind.
        assertEquals(listOf("Foto de mamá (1).jpg"), files.list()!!.toList())
    }

    @Test
    fun neverReplacesWhatIsThere() {
        for (name in listOf("IMG_1.jpg", "IMG [2] {a}.jpg", "-IMG_3.jpg", "IMG 4.jpg")) {
            File(files, name).writeText("de otro programa")
            backup().use { connection ->
                assertEquals(name, RemoteFailure.ALREADY_EXISTS, failure { connection.copy(name, byteArrayOf(1, 2, 3)) })
            }
            assertEquals("de otro programa", File(files, name).readText())
        }
        assertFalse(files.list()!!.any { it.startsWith(FtpRemoteConnection.Reservation) })
    }

    @Test
    fun ofTwoPhonesThatCopyTheSameNameOnlyOneGetsIt() {
        val phones = List(4) { backup() }
        val pool = Executors.newFixedThreadPool(phones.size)
        try {
            repeat(8) { round ->
                val name = "IMG_$round.jpg"
                val start = CountDownLatch(1)
                val results = phones.mapIndexed { index, connection ->
                    pool.submit<RemoteFailure?> {
                        val bytes = ByteArray(2000) { index.toByte() }
                        connection.createExclusive(".$round-$index.partial").use { it.write(bytes) }
                        start.await()
                        try {
                            connection.publishNoReplace(".$round-$index.partial", name, digest(bytes))
                            null
                        } catch (error: RemoteStorageException) {
                            error.failure
                        }
                    }
                }
                start.countDown()
                val ended = results.map { it.get(30, TimeUnit.SECONDS) }
                assertEquals(ended.toString(), 1, ended.count { it == null })
                assertEquals(3, ended.count { it == RemoteFailure.ALREADY_EXISTS })
                // The winner's bytes are the ones there, and nobody lost theirs.
                val winner = ended.indexOf(null)
                assertArrayEquals(ByteArray(2000) { winner.toByte() }, File(files, name).readBytes())
                assertEquals(3, files.list()!!.count { it.startsWith(".$round-") })
            }
        } finally {
            pool.shutdownNow()
            phones.forEach { it.close() }
        }
    }

    @Test
    fun aReservationLeftByAnInterruptedCopyDoesNotBlockTheNameForever() {
        File(files, FtpRemoteConnection.reservationName("IMG_1.jpg")).mkdir()
        val cancellation = RemoteCancellation()
        val browser = FtpRemoteBrowserFactory().connect(profile(), password(), cancellation) as FtpRemoteBrowser
        FtpRemoteConnection(browser, RemotePath.Root, "", false, cancellation, abandonedAfterMillis = 600).use { connection ->
            connection.probePublication()
            connection.copy("IMG_1.jpg", byteArrayOf(1, 2, 3))
        }
        assertEquals(listOf("IMG_1.jpg"), files.list()!!.toList())
    }

    @Test
    fun aServerThatOnlyLetsReadIsRefusedForBackups() {
        File(files, "copia.jpg").writeText("x")
        serve(writable = false)
        backup().use { connection ->
            assertFalse(connection.capabilities.atomicPublish)
            // Said as the server not letting this user write, not as a server that cannot keep copies safe.
            assertEquals(RemoteFailure.PERMISSION, connection.publishingProblem)
            assertEquals(listOf("copia.jpg"), connection.list().map { it.name })
            assertEquals(RemoteFailure.UNSUPPORTED, failure { connection.publishNoReplace("copia.jpg", "b", digest("x".toByteArray())) })
        }
        assertEquals(listOf("copia.jpg"), files.list()!!.toList())
    }

    @Test
    fun aDamagedCopyIsNotGivenItsFinalName() {
        backup().use { connection ->
            connection.createExclusive(".a.partial").use { it.write(byteArrayOf(1)) }
            assertEquals(RemoteFailure.CONFLICT, failure { connection.publishNoReplace(".a.partial", "a.jpg", digest(byteArrayOf(2))) })
            assertNull(connection.stat("a.jpg"))
        }
    }

    @Test
    fun foldersAreMadeOnceAndMovesInsideThemAreVerified() {
        backup().use { connection ->
            connection.directory(listOf("Viaje", "Día 1"), create = true).use { it.copy("a.jpg", byteArrayOf(1, 2)) }
            val again = connection.directory(listOf("Viaje", "Día 1"), create = true)
            val move = again.moveManagedNoReplace("a.jpg", "b.jpg", digest(byteArrayOf(1, 2)))
            assertEquals(RemoteManagedMoveState.VerifiedMoved, move.state)
            File(files, "Viaje/Día 1/c.jpg").writeText("otra")
            assertEquals(
                RemoteManagedMoveState.TargetOccupied,
                again.moveManagedNoReplace("b.jpg", "c.jpg", digest(byteArrayOf(1, 2))).state,
            )
            assertEquals(RemoteFailure.NOT_FOUND, failure { connection.directory(listOf("No está")) })
        }
        assertEquals(setOf("b.jpg", "c.jpg"), File(files, "Viaje/Día 1").list()!!.toSet())
    }
}

class FtpBackupTest : FtpBackupContract(describesFiles = true)

class PlainFtpServerBackupTest : FtpBackupContract(describesFiles = false)
