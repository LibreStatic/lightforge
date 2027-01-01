package com.librestatic.lightforge.core.remotestorage.webdav

import com.librestatic.lightforge.core.remotestorage.OwnStorageConnectionFactory
import com.librestatic.lightforge.core.remotestorage.PinnedTls
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteDigest
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteManagedConnection
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowserContract
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.File
import java.security.MessageDigest
import okhttp3.mockwebserver.MockResponse
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavTest : RemoteBrowserContract() {
    private val server by lazy { FakeWebDavServer(files) }

    @After
    fun stop() = server.web.shutdown()

    private fun profile(tls: Boolean = false, key: String? = null, root: String = "/") =
        RemoteProfile(
            name = "Nube", protocol = RemoteProtocol.WEBDAV, host = "127.0.0.1", port = server.web.port,
            username = "ana", root = root, tls = tls, trustedHostKey = key,
        )

    private fun password(value: String = "contraseña") = RemoteCredentials.Password(value.toCharArray())

    private fun connect(profile: RemoteProfile = profile(), secret: String = "contraseña") =
        OwnStorageBrowserFactory().connect(profile, password(secret), RemoteCancellation())

    private fun backup() =
        OwnStorageConnectionFactory().connect(profile(), password(), RemoteCancellation()) as RemoteManagedConnection

    override fun browse() = connect()

    @Test
    fun aWrongPasswordIsNamedAsSuch() {
        assertFailure(RemoteFailure.AUTHENTICATION) { connect(secret = "otra") }
    }

    @Test
    fun readsTheRightPartFromAServerWithoutRanges() {
        server.honoursRanges = false
        val content = ByteArray(200_000) { (it / 3).toByte() }
        File(files, "a.jpg").writeBytes(content)
        browse().use { browser ->
            browser.open(RemotePath.parse("/a.jpg")).use {
                val buffer = ByteArray(100)
                assertEquals(100, it.read(150_000, buffer, 0, 100))
                assertArrayEquals(content.copyOfRange(150_000, 150_100), buffer)
            }
        }
    }

    @Test
    fun aHomeMadeCertificateHasToBeConfirmed() {
        val held = HeldCertificate.Builder().commonName("nas").build()
        server.web.useHttps(HandshakeCertificates.Builder().heldCertificate(held).build().sslSocketFactory(), false)
        val shown = assertFailure(RemoteFailure.IDENTITY_REQUIRED) { connect(profile(tls = true)) }.observedHostKey
        assertEquals(PinnedTls.fingerprint(held.certificate), shown)
        connect(profile(tls = true, key = shown)).use { assertTrue(it.list(RemotePath.Root).items.isEmpty()) }
        assertFailure(RemoteFailure.IDENTITY_CHANGED) { connect(profile(tls = true, key = "SHA256:" + "A".repeat(43))) }
    }

    @Test
    fun askingWhoItIsSendsNoSignIn() {
        assertFailure(RemoteFailure.AUTHENTICATION) {
            OwnStorageBrowserFactory()
                .connect(profile(), password("-"), RemoteCancellation(identityOnly = true))
                .use { it.stat(RemotePath.Root) }
        }
        val request = server.web.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals(null, request.getHeader("Authorization"))
    }

    @Test
    fun aWebPageIsNotTakenForAServer() {
        server.web.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = MockResponse().setBody("<html/>")
        }
        assertFailure(RemoteFailure.UNSUPPORTED) { connect() }
    }

    @Test
    fun answersWithADoctypeAreRefused() {
        val bomb = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY a "aaaa">]><x>&a;</x>"""
        assertThrows(Exception::class.java) { WebDavXml.parse(bomb.byteInputStream()) }
    }

    /** The form of IIS, and an empty one from a server that does not know what it is asked. */
    @Test
    fun saysWhatIsMarkedAsHidden() {
        fun entry(name: String, property: String) =
            "<D:response><D:href>/f/$name/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype>$property</D:prop></D:propstat></D:response>"
        val answer =
            "<D:multistatus xmlns:D=\"DAV:\" xmlns:o=\"other\">" + entry("a", "<D:ishidden>1</D:ishidden>") +
                entry("b", "<D:ishidden>0</D:ishidden>") + entry("c", "<D:ishidden/>") + entry("d", "") +
                entry("e", "<D:ishidden>true</D:ishidden>") + entry("f", "<o:ishidden>1</o:ishidden>") + "</D:multistatus>"
        assertEquals(
            listOf("a", "e"),
            WebDavXml.parse(answer.byteInputStream()).filter { it.item.hidden }.map { it.path.name },
        )
    }

    @Test
    fun addressesThatClimbAreIgnored() {
        assertNull(WebDavXml.path("/fotos/%2e%2e/secreto"))
        assertNull(WebDavXml.path("/fotos/a%2Fb"))
        assertEquals(listOf("fotos", "a+b c"), WebDavXml.path("https://nube/fotos/a+b%20c")!!.segments)
    }

    @Test
    fun backupPublishesOnceAndLeavesNoProbeBehind() {
        val bytes = ByteArray(100_000) { it.toByte() }
        val digest = RemoteDigest(
            bytes.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) },
        )
        backup().use { connection ->
            assertTrue(connection.capabilities.atomicPublish)
            assertEquals(emptyList<String>(), files.list()!!.toList())
            connection.createExclusive("copia.part").use { it.write(bytes) }
            connection.publishNoReplace("copia.part", "copia.zip", digest)
            assertEquals(listOf("copia.zip"), files.list()!!.toList())
            connection.createExclusive("copia.part").use { it.write(bytes) }
            assertFailure(RemoteFailure.ALREADY_EXISTS) { connection.publishNoReplace("copia.part", "copia.zip", digest) }
            assertArrayEquals(bytes, File(files, "copia.zip").readBytes())
        }
    }

    @Test
    fun backupIsRefusedOnAServerThatReplacesFiles() {
        server.honoursConditions = false
        backup().use { connection ->
            assertFalse(connection.capabilities.atomicPublish)
            assertEquals(emptyList<String>(), files.list()!!.toList())
            assertFailure(RemoteFailure.UNSUPPORTED) {
                connection.publishNoReplace("a", "b", RemoteDigest(0, "0".repeat(64)))
            }
        }
    }

    @Test
    fun aReadOnlyServerCanStillBeRead() {
        server.readOnly = true
        File(files, "copia.zip").writeText("x")
        backup().use { connection ->
            assertFalse(connection.capabilities.atomicPublish)
            assertEquals(RemoteFailure.PERMISSION, connection.publishingProblem)
            assertEquals(listOf("copia.zip"), connection.list().map { it.name })
        }
    }
}
