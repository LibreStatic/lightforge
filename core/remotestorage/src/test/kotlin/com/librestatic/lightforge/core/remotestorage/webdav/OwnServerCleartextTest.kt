package com.librestatic.lightforge.core.remotestorage.webdav

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.concurrent.thread
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Speaking without TLS is allowed for one invented name and for nothing else in the app. */
class OwnServerCleartextTest {
    private val app = File("../../app")

    private fun elements(file: File): List<Element> {
        val all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("*")
        return (0 until all.length).map { all.item(it) as Element }
    }

    private fun assertOnlyTheInventedName(file: File) {
        val all = elements(file)
        assertEquals(listOf("network-security-config", "base-config", "domain-config", "domain"), all.map { it.tagName })
        val (_, base, exception, domain) = all
        assertEquals("false", base.getAttribute("cleartextTrafficPermitted"))
        assertEquals("true", exception.getAttribute("cleartextTrafficPermitted"))
        assertEquals("false", domain.getAttribute("includeSubdomains"))
        // ".invalid" is reserved: no server can ever have this name.
        assertEquals("own-server.invalid", domain.textContent.trim())
    }

    @Test
    fun theAppAllowsItForOneNameThatCannotExist() {
        assertOnlyTheInventedName(File(app, "src/main/res/xml/network_security_config.xml"))
        // The one these device tests run with, or they would prove nothing about the app.
        assertOnlyTheInventedName(File("src/androidTest/res/xml/network_security_config.xml"))
    }

    @Test
    fun noBuildVariantReplacesThatRule() {
        val sources = File(app, "src").listFiles()!!.filter { it.isDirectory }
        val rules = sources.flatMap { it.walkTopDown().filter { file -> file.name == "network_security_config.xml" } }
        assertEquals(listOf(File(app, "src/main/res/xml/network_security_config.xml")), rules)
        val manifests = sources.map { File(it, "AndroidManifest.xml") }.filter(File::isFile)
        for (manifest in manifests) {
            val application = elements(manifest).firstOrNull { it.tagName == "application" } ?: continue
            assertEquals(manifest.path, "", application.getAttribute("android:usesCleartextTraffic"))
            val rule = application.getAttribute("android:networkSecurityConfig")
            assertTrue(manifest.path, rule == "@xml/network_security_config" || rule.isEmpty() && "main" !in manifest.path)
        }
    }

    private fun client(port: Int, tls: Boolean, trusted: String? = null) =
        WebDavClient(
            RemoteProfile(
                name = "Nube", protocol = RemoteProtocol.WEBDAV, host = "127.0.0.1", port = port,
                username = "ana", root = "/", tls = tls, trustedHostKey = trusted,
            ),
            RemoteCredentials.Password("clave".toCharArray()),
            RemoteCancellation(),
        )

    @Test
    fun theServerSeesItsOwnAddressAndNotTheInventedOne() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(201))
            client(server.port, tls = false).use { it.move(RemotePath.parse("/a"), RemotePath.parse("/b"), directory = false) }
            val seen = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("127.0.0.1:${server.port}", seen.getHeader("Host"))
            assertEquals("http://127.0.0.1:${server.port}/b", seen.getHeader("Destination"))
        }
    }

    @Test
    fun aServerCannotSendTheConnectionElsewhere() {
        MockWebServer().use { other ->
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://127.0.0.1:${other.port}/a"))
                client(server.port, tls = false).use {
                    val error = assertThrows(RemoteStorageException::class.java) { it.read(RemotePath.parse("/a"), 0) }
                    assertEquals(RemoteFailure.INVALID_PATH, error.failure)
                }
                assertNull(other.takeRequest(200, TimeUnit.MILLISECONDS))
            }
        }
    }

    @Test
    fun aProtectedServerIsNeverAskedWithoutProtection() {
        // Answers in plain text whatever arrives, as Apache does, and keeps what it was told.
        ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).use { server ->
            val heard = LinkedBlockingQueue<String>()
            thread(isDaemon = true) {
                runCatching {
                    while (true) server.accept().use { socket ->
                        val bytes = ByteArray(8192)
                        val count = socket.getInputStream().read(bytes)
                        heard += String(bytes, 0, maxOf(count, 0), Charsets.ISO_8859_1)
                        socket.getOutputStream().write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    }
                }
            }
            client(server.localPort, tls = true).use {
                val error = assertThrows(RemoteStorageException::class.java) { it.list(RemotePath.Root, 10) }
                // It answered, so it is not said to be missing.
                assertEquals(RemoteFailure.UNSUPPORTED, error.failure)
                assertEquals(RemoteRefusal.UNPROTECTED_ONLY, error.refusal)
            }
            client(server.localPort, tls = true, trusted = "SHA256:" + "A".repeat(43)).use {
                val error = assertThrows(RemoteStorageException::class.java) { it.list(RemotePath.Root, 10) }
                assertNull("It had protection when it was confirmed", error.refusal)
            }
            assertTrue(heard.isNotEmpty())
            for (said in heard) assertFalse("The password was sent without protection", "Authorization" in said || "HTTP/1.1" in said)
        }
    }
}
