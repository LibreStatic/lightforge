package com.librestatic.lightforge.core.remotestorage

import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A server with a certificate every phone trusts is not asked about, and does not turn into another server when that
 * certificate is renewed. The rule for one name in network_security_config.xml makes Android refuse any certificate
 * whose server it was not told, which only shows on a device. Needs the internet; nothing is sent but the greeting.
 */
class PublicCertificateDeviceTest {
    private val host = "example.com"

    @Test
    fun aCertificateThePhoneTrustsNeedsNoQuestion() {
        val plain = Socket()
        assumeTrue("No internet", runCatching { plain.connect(InetSocketAddress(host, 443), 10_000) }.isSuccess)
        val tls = PinnedTls(null)
        val chain: Array<X509Certificate>
        (tls.context().socketFactory.createSocket(plain, host, 443, true) as SSLSocket).use { socket ->
            socket.startHandshake()
            assertTrue(tls.hostnameVerifier.verify(host, socket.session))
            chain = socket.session.peerCertificates.map { it as X509Certificate }.toTypedArray()
        }
        assertFalse(tls.rejected)

        // Why the server has to be named: the same certificate without it.
        val platform =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
                .trustManagers.filterIsInstance<X509TrustManager>().first()
        assertThrows(CertificateException::class.java) { platform.checkServerTrusted(chain, "ECDHE_RSA") }
    }

    @Test
    fun aTrustedCertificateOfAnotherServerIsStillAskedAbout() {
        val plain = Socket()
        assumeTrue("No internet", runCatching { plain.connect(InetSocketAddress(host, 443), 10_000) }.isSuccess)
        val tls = PinnedTls(null)
        (tls.context().socketFactory.createSocket(plain, host, 443, true) as SSLSocket).use { socket ->
            socket.startHandshake()
            assertFalse(tls.hostnameVerifier.verify("nas.example.org", socket.session))
        }
        assertTrue(tls.rejected)
    }
}
