package com.librestatic.lightforge.core.remotestorage.ftp

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The protected connection of FTP against the JDK's own server side, which it shares no code with. */
class TlsSocketTest {
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val certificate: X509Certificate = run {
        val name = X500Name("CN=casa")
        val now = System.currentTimeMillis()
        val built = JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date(now - 1000), Date(now + 3_600_000), name, pair.public)
            .build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private))
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(built.encoded)) as X509Certificate
    }
    private val server = SSLContext.getInstance("TLS").apply {
        val store = KeyStore.getInstance("PKCS12").apply { load(null); setKeyEntry("a", pair.private, CharArray(0), arrayOf(certificate)) }
        init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }.keyManagers, null, null)
    }

    private fun client(trusts: Boolean = true) = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, kind: String) = throw CertificateException()
            override fun checkServerTrusted(chain: Array<X509Certificate>, kind: String) = if (trusts) Unit else throw CertificateException()
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }), null)
    }

    private fun listen(version: String, answer: (SSLSocket) -> Unit): SSLServerSocket =
        (server.serverSocketFactory.createServerSocket(0, 5, InetAddress.getByName("127.0.0.1")) as SSLServerSocket).also { listening ->
            listening.enabledProtocols = arrayOf(version)
            thread(isDaemon = true) {
                while (!listening.isClosed) runCatching { (listening.accept() as SSLSocket).use(answer) }
            }
        }

    private fun connect(listening: SSLServerSocket, context: SSLContext = client()): TlsSocket {
        val plain = Socket(listening.inetAddress, listening.localPort).apply { soTimeout = 5_000 }
        return TlsSocket(plain, context.createSSLEngine("casa", 21))
    }

    private val large = ByteArray(1_500_000).also { SecureRandom().nextBytes(it) }

    @Test
    fun anUploadArrivesWholeAndADownloadEndsWhereItShould() {
        for (version in listOf("TLSv1.2", "TLSv1.3")) {
            val arrived = LinkedBlockingQueue<ByteArray>()
            listen(version) { arrived += it.inputStream.readBytes() }.use { up ->
                val socket = connect(up)
                socket.startHandshake()
                assertEquals(version, socket.session.protocol)
                socket.outputStream.use { it.write(large) }
                assertArrayEquals(version, large, arrived.poll(10, TimeUnit.SECONDS))
            }
            listen(version) { it.outputStream.write(large) }.use { down ->
                val socket = connect(down)
                socket.startHandshake()
                assertArrayEquals(version, large, socket.inputStream.use { it.readBytes() })
            }
        }
    }

    /** Android's client is checked on a device; here, that the session goes with the name and not with the real port. */
    @Test
    fun aConnectionToAnotherPortContinuesTheSession() {
        val sessions = LinkedBlockingQueue<Long>()
        val answer: (SSLSocket) -> Unit = { it.startHandshake(); sessions += it.session.creationTime; it.inputStream.readBytes() }
        val context = client()
        listen("TLSv1.3", answer).use { main ->
            listen("TLSv1.3", answer).use { files ->
                connect(main, context).let { it.startHandshake(); it.outputStream.use { out -> out.write(1) } }
                val first = sessions.poll(5, TimeUnit.SECONDS)
                Thread.sleep(50)
                // Each ticket works once, so the third needs the one that came with the second.
                repeat(3) {
                    connect(files, context).let { socket -> socket.startHandshake(); socket.outputStream.use { out -> out.write(2) } }
                    assertEquals(first, sessions.poll(5, TimeUnit.SECONDS))
                    Thread.sleep(50)
                }
            }
        }
    }

    @Test
    fun aCertificateThatIsNotTrustedStopsTheConnection() {
        listen("TLSv1.3") { it.inputStream.readBytes() }.use { listening ->
            connect(listening, client(trusts = false)).use { socket ->
                assertThrows(SSLException::class.java) { socket.startHandshake() }
            }
        }
    }

    @Test
    fun cancellingFromAnotherThreadEndsAReadThatWaits() {
        listen("TLSv1.3") { Thread.sleep(10_000) }.use { listening ->
            val socket = connect(listening)
            val plainWaits = LinkedBlockingQueue<Throwable>()
            thread(isDaemon = true) { runCatching { socket.startHandshake(); socket.inputStream.read() }.exceptionOrNull()?.let { plainWaits += it } }
            Thread.sleep(500)
            val started = System.nanoTime()
            socket.close()
            assertNotNull(plainWaits.poll(2, TimeUnit.SECONDS))
            assertTrue(System.nanoTime() - started < 2_000_000_000)
            assertThrows(SocketException::class.java) { socket.inputStream.read() }
        }
    }
}
