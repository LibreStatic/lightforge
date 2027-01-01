package com.librestatic.lightforge.core.remotestorage

import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * Certificates the phone already trusts work as in a browser. Home servers usually sign their own, so
 * any other certificate is accepted only if it is the exact one the user confirmed, like an SFTP host key.
 */
internal class PinnedTls(
    private val trusted: String?,
    private val platform: X509TrustManager = platformTrust(),
    private val platformHostnames: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier(),
) {
    /** Certificate the server showed, in the same form as an SFTP host key. */
    @Volatile var observed: String? = null
        private set

    @Volatile var rejected = false
        private set

    val trustManager: X509TrustManager =
        object : X509ExtendedTrustManager() {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String): Unit =
                throw CertificateException()

            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket?): Unit =
                throw CertificateException()

            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine?): Unit =
                throw CertificateException()

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
                check(chain) { platform.checkServerTrusted(chain, authType) }

            // The app has a rule for one name (network_security_config.xml), and with any rule by name Android
            // refuses every certificate unless it is told which server showed it.
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket?) =
                check(chain) {
                    (platform as? X509ExtendedTrustManager)?.checkServerTrusted(chain, authType, socket)
                        ?: platform.checkServerTrusted(chain, authType)
                }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine?) =
                check(chain) {
                    (platform as? X509ExtendedTrustManager)?.checkServerTrusted(chain, authType, engine)
                        ?: platform.checkServerTrusted(chain, authType)
                }

            private inline fun check(chain: Array<X509Certificate>, usual: () -> Unit) {
                val leaf = chain.firstOrNull() ?: throw CertificateException()
                observed = fingerprint(leaf)
                if (matches(leaf)) return
                try {
                    usual()
                } catch (error: CertificateException) {
                    rejected = true
                    throw error
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = platform.acceptedIssuers
        }

    val hostnameVerifier = HostnameVerifier { hostname, session ->
        val leaf = try {
            session.peerCertificates.firstOrNull() as? X509Certificate
        } catch (_: SSLPeerUnverifiedException) {
            null
        }
        val accepted = leaf != null && (matches(leaf) || platformHostnames.verify(hostname, session))
        // The same question to the user: is this certificate, issued for another name, your server's?
        if (!accepted) {
            rejected = true
            observed = leaf?.let(::fingerprint) ?: observed
        }
        accepted
    }

    fun context(): SSLContext =
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }

    /** The identity question or warning for a certificate that was turned down; null when TLS was not the problem. */
    fun failure(): RemoteStorageException? =
        if (!rejected) null
        else RemoteStorageException(
            if (trusted == null) RemoteFailure.IDENTITY_REQUIRED else RemoteFailure.IDENTITY_CHANGED,
            observed,
        )

    private fun matches(certificate: X509Certificate): Boolean =
        trusted != null && MessageDigest.isEqual(
            trusted.trimEnd('=').toByteArray(Charsets.US_ASCII),
            fingerprint(certificate).toByteArray(Charsets.US_ASCII),
        )

    companion object {
        fun fingerprint(certificate: X509Certificate): String =
            "SHA256:" + Base64.getEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(certificate.encoded))

        private fun platformTrust(): X509TrustManager =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(null as KeyStore?) }
                .trustManagers.filterIsInstance<X509TrustManager>().first()
    }
}
