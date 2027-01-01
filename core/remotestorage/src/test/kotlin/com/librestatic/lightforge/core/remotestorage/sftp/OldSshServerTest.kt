package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteConnection
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteDigest
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import org.apache.sshd.common.NamedFactory
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.common.kex.BuiltinDHFactories
import org.apache.sshd.common.kex.KexProposalOption
import org.apache.sshd.common.mac.BuiltinMacs
import org.apache.sshd.common.session.Session
import org.apache.sshd.common.session.SessionListener
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.core.CoreModuleProperties
import org.apache.sshd.server.ServerBuilder
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.SftpModuleProperties
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Servers from before 2016 work, and that never weakens the connection to a newer one. */
class OldSshServerTest {
    @get:Rule val folder = TemporaryFolder()
    private var server: SshServer? = null
    private val agreed = CopyOnWriteArrayList<Map<KexProposalOption, String>>()

    @After fun stop() { server?.stop(true) }

    private fun serve(version: String = "OpenSSH_9.9", linksFiles: Boolean = true, change: SshServer.() -> Unit = {}): Int =
        SshServer.setUpDefaultServer().run {
            server = this
            host = "127.0.0.1"
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider().apply { algorithm = "RSA"; keySize = 2048 }
            setPasswordAuthenticator { user, password, _ -> user == "ana" && password == "clave" }
            subsystemFactories = listOf(SftpSubsystemFactory())
            fileSystemFactory = VirtualFileSystemFactory(folder.root.toPath())
            CoreModuleProperties.SERVER_IDENTIFICATION.set(this, version)
            if (!linksFiles) SftpModuleProperties.OPENSSH_EXTENSIONS.set(this, "fsync@openssh.com=1")
            addSessionListener(object : SessionListener {
                override fun sessionNegotiationEnd(
                    session: Session, client: Map<KexProposalOption, String>, server: Map<KexProposalOption, String>,
                    negotiated: Map<KexProposalOption, String>, reason: Throwable?,
                ) { if (reason == null) agreed += HashMap(negotiated) }
            })
            change()
            start()
            port
        }

    private fun connect(port: Int): RemoteConnection {
        fun open(key: String?) =
            SftpRemoteConnectionFactory().connect(
                RemoteProfile(
                    name = "NAS", protocol = RemoteProtocol.SFTP, host = "127.0.0.1", port = port,
                    username = "ana", root = "/", authKind = RemoteAuthKind.PASSWORD, trustedHostKey = key,
                ),
                RemoteCredentials.Password("clave".toCharArray()),
                RemoteCancellation(),
            )
        val shown = assertThrows(RemoteStorageException::class.java) { open(null) }
        assertEquals("The key of an old server is confirmed too", RemoteFailure.IDENTITY_REQUIRED, shown.failure)
        return open(shown.observedHostKey)
    }

    private fun SshServer.onlyWhatWasKnownIn2010() {
        keyExchangeFactories = NamedFactory.setUpTransformedFactories(true, listOf(BuiltinDHFactories.dhg14), ServerBuilder.DH2KEX)
        macFactories = listOf(BuiltinMacs.hmacsha1)
        signatureFactories = listOf(BuiltinSignatures.rsa)
    }

    @Test
    fun aServerThatOnlyKnowsTheOldAlgorithmsWorks() {
        connect(serve { onlyWhatWasKnownIn2010() }).use { assertTrue(it.capabilities.atomicPublish) }
        val last = agreed.last()
        assertEquals("ssh-rsa", last[KexProposalOption.SERVERKEYS])
        assertEquals("diffie-hellman-group14-sha1", last[KexProposalOption.ALGORITHMS])
        assertEquals("hmac-sha1", last[KexProposalOption.C2SMAC])
    }

    @Test
    fun aServerThatKnowsBothUsesTheNewOnes() {
        connect(serve {
            // The old ones first, as a badly set up server would have them.
            keyExchangeFactories = NamedFactory.setUpTransformedFactories(
                true, listOf(BuiltinDHFactories.dhg14, BuiltinDHFactories.dhg14_256), ServerBuilder.DH2KEX,
            )
            macFactories = listOf(BuiltinMacs.hmacsha1, BuiltinMacs.hmacsha256)
            signatureFactories = listOf(BuiltinSignatures.rsa, BuiltinSignatures.rsaSHA256)
        }).close()
        for (session in agreed) {
            assertEquals("rsa-sha2-256", session[KexProposalOption.SERVERKEYS])
            assertEquals("diffie-hellman-group14-sha256", session[KexProposalOption.ALGORITHMS])
            assertEquals("hmac-sha2-256", session[KexProposalOption.C2SMAC])
            assertEquals("hmac-sha2-256", session[KexProposalOption.S2CMAC])
        }
    }

    @Test
    fun nothingWeakerIsEverOffered() {
        val offered = mutableListOf<String>()
        val port = serve {
            addSessionListener(object : SessionListener {
                override fun sessionNegotiationStart(
                    session: Session, client: Map<KexProposalOption, String>, server: Map<KexProposalOption, String>,
                ) { offered += client.values.flatMap { it.split(',') } }
            })
        }
        connect(port).close()
        val known = setOf("ssh-rsa", "diffie-hellman-group14-sha1", "hmac-sha1")
        val weak = offered.filter { name ->
            listOf("sha1", "ssh-rsa", "ssh-dss", "md5", "cbc", "group1-", "arcfour", "3des", "blowfish", "none@", "ripemd").any { it in name }
        }.toSet()
        assertEquals(known, weak)
    }

    private fun digest(bytes: ByteArray): RemoteDigest = SftpRemoteConnection.digest(bytes)

    @Test
    fun anOldOpenSshWithoutHardLinksKeepsCopiesAndNeverReplacesOne() {
        connect(serve(version = "OpenSSH_5.5p1 Debian-6", linksFiles = false)).use { connection ->
            assertTrue(connection.capabilities.atomicPublish)
            assertEquals(emptyList<String>(), connection.residualNames)
            val photo = ByteArray(100_000) { (it * 7).toByte() }
            connection.createExclusive("a.partial").use { it.write(photo) }
            connection.publishNoReplace("a.partial", "foto.jpg", digest(photo))
            connection.createExclusive("b.partial").use { it.write(1) }
            val taken = assertThrows(RemoteStorageException::class.java) {
                connection.publishNoReplace("b.partial", "foto.jpg", digest(byteArrayOf(1)))
            }
            assertEquals(RemoteFailure.ALREADY_EXISTS, taken.failure)
            assertArrayEquals(photo, File(folder.root, "foto.jpg").readBytes())
        }
        assertEquals(setOf("foto.jpg", "b.partial"), folder.root.list()!!.toSet())
    }

    @Test
    fun anotherServerWithoutHardLinksIsOnlyRead() {
        connect(serve(version = "OtherSSH_1.0", linksFiles = false)).use { assertFalse(it.capabilities.atomicPublish) }
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }
}
