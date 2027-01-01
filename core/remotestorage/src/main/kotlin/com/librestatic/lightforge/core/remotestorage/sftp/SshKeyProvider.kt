package com.librestatic.lightforge.core.remotestorage.sftp

import java.security.InvalidKeyException
import java.security.Key
import java.security.KeyFactory
import java.security.KeyFactorySpi
import java.security.PrivateKey
import java.security.Provider
import java.security.PublicKey
import java.security.Security
import java.security.SignatureException
import java.security.SignatureSpi
import java.security.spec.InvalidKeySpecException
import java.security.spec.KeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import org.bouncycastle.asn1.ASN1OctetString
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

/**
 * The SSH key kinds that SSHJ asks the platform for and that Android does not give it: Ed25519 key files (Android
 * only reads the first version of their format, SSHJ writes the second; Android 12 and earlier have no Ed25519 at
 * all) and the "ECDSA" name for the keys Android calls "EC".
 *
 * It is added after every provider of the system and replaces none, so the platform still answers first and
 * these classes only run for what it refuses.
 */
internal object SshKeyProvider : Provider("LightforgeSsh", 1.0, "SSH keys the platform cannot read") {
    private const val Ed25519 = "Ed25519"
    private const val Ed25519Oid = "1.3.101.112"

    /** What the platform could do by itself; the order in which a server's keys are asked for depends on it. */
    val platformHasEd25519: Boolean
    val platformHasEcdsaName: Boolean

    init {
        platformHasEd25519 = runCatching { KeyFactory.getInstance(Ed25519) }.isSuccess
        platformHasEcdsaName = runCatching { KeyFactory.getInstance("ECDSA") }.isSuccess
        putService(Offer("KeyFactory", Ed25519, listOf(Ed25519Oid)) { Ed25519KeyReader() })
        putService(Offer("Signature", Ed25519, listOf(Ed25519Oid)) { Ed25519Signing() })
        putService(Offer("KeyFactory", "ECDSA", emptyList()) { EcKeyReader() })
    }

    fun install() {
        // Does nothing when it is already there.
        Security.addProvider(this)
    }

    /** Hands out instances directly: a class name would not survive the release build's renaming. */
    private class Offer(type: String, algorithm: String, aliases: List<String>, private val make: () -> Any) :
        Provider.Service(SshKeyProvider, type, algorithm, make.javaClass.name, aliases, null) {
        override fun newInstance(constructorParameter: Any?): Any = make()

        override fun supportsParameter(parameter: Any?): Boolean = true
    }
}

internal class SshEd25519PublicKey(private val key: Ed25519PublicKeyParameters) : PublicKey {
    override fun getAlgorithm() = "Ed25519"

    override fun getFormat() = "X.509"

    override fun getEncoded(): ByteArray = Prefix + key.encoded

    private companion object {
        val Prefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)
    }
}

/** Presents itself in the first version of the format, the one every Android version reads. */
internal class SshEd25519PrivateKey(internal val key: Ed25519PrivateKeyParameters) : PrivateKey {
    override fun getAlgorithm() = "Ed25519"

    override fun getFormat() = "PKCS#8"

    override fun getEncoded(): ByteArray = Prefix + key.encoded

    fun publicKey(): PublicKey = SshEd25519PublicKey(key.generatePublicKey())

    override fun toString() = "SshEd25519PrivateKey([redacted])"

    companion object {
        /** Either version of the format. */
        fun read(encoded: ByteArray) = SshEd25519PrivateKey(privateParameters(encoded))

        private val Prefix =
            byteArrayOf(0x30, 0x2e, 0x02, 0x01, 0x00, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x04, 0x22, 0x04, 0x20)
    }
}

private fun publicParameters(encoded: ByteArray): Ed25519PublicKeyParameters {
    val info = SubjectPublicKeyInfo.getInstance(encoded)
    require(info.algorithm.algorithm.id == "1.3.101.112")
    val point = info.publicKeyData.bytes
    require(point.size == Ed25519PublicKeyParameters.KEY_SIZE)
    return Ed25519PublicKeyParameters(point, 0)
}

private fun privateParameters(encoded: ByteArray): Ed25519PrivateKeyParameters {
    val info = PrivateKeyInfo.getInstance(encoded)
    require(info.privateKeyAlgorithm.algorithm.id == "1.3.101.112")
    val seed = ASN1OctetString.getInstance(info.parsePrivateKey()).octets
    require(seed.size == Ed25519PrivateKeyParameters.KEY_SIZE)
    return Ed25519PrivateKeyParameters(seed, 0)
}

private class Ed25519KeyReader : KeyFactorySpi() {
    override fun engineGeneratePublic(spec: KeySpec?): PublicKey = read {
        SshEd25519PublicKey(publicParameters((spec as X509EncodedKeySpec).encoded))
    }

    override fun engineGeneratePrivate(spec: KeySpec?): PrivateKey = read {
        SshEd25519PrivateKey.read((spec as PKCS8EncodedKeySpec).encoded)
    }

    override fun <T : KeySpec?> engineGetKeySpec(key: Key?, spec: Class<T>): T {
        val encoded = key?.encoded ?: throw InvalidKeySpecException()
        return when {
            key is PublicKey && spec.isAssignableFrom(X509EncodedKeySpec::class.java) -> spec.cast(X509EncodedKeySpec(encoded))!!
            key is PrivateKey && spec.isAssignableFrom(PKCS8EncodedKeySpec::class.java) -> spec.cast(PKCS8EncodedKeySpec(encoded))!!
            else -> throw InvalidKeySpecException()
        }
    }

    override fun engineTranslateKey(key: Key?): Key =
        try {
            when (key) {
                is PublicKey -> SshEd25519PublicKey(publicParameters(key.encoded))
                is PrivateKey -> SshEd25519PrivateKey(privateParameters(key.encoded))
                else -> throw InvalidKeyException()
            }
        } catch (error: RuntimeException) {
            throw InvalidKeyException(error)
        }

    /** The parser reports damaged data with several unchecked exceptions; callers expect this one. */
    private inline fun <T> read(block: () -> T): T =
        try {
            block()
        } catch (error: Exception) {
            throw InvalidKeySpecException(error)
        }
}

private class Ed25519Signing : SignatureSpi() {
    private val signer = Ed25519Signer()

    override fun engineInitVerify(key: PublicKey?) = init { signer.init(false, publicParameters(key!!.encoded)) }

    override fun engineInitSign(key: PrivateKey?) = init {
        signer.init(true, (key as? SshEd25519PrivateKey)?.key ?: privateParameters(key!!.encoded))
    }

    private inline fun init(block: () -> Unit) =
        try {
            block()
        } catch (error: Exception) {
            throw InvalidKeyException(error)
        }

    override fun engineUpdate(value: Byte) = signer.update(value)

    override fun engineUpdate(bytes: ByteArray, start: Int, length: Int) = signer.update(bytes, start, length)

    override fun engineSign(): ByteArray =
        try {
            signer.generateSignature()
        } catch (error: RuntimeException) {
            throw SignatureException(error)
        }

    override fun engineVerify(signature: ByteArray): Boolean = signer.verifySignature(signature)

    @Deprecated("Required by the platform class; there are no parameters")
    override fun engineSetParameter(name: String?, value: Any?) = throw UnsupportedOperationException()

    @Deprecated("Required by the platform class; there are no parameters")
    override fun engineGetParameter(name: String?): Any = throw UnsupportedOperationException()
}

/** The platform's own reader under the name SSHJ uses. */
private class EcKeyReader : KeyFactorySpi() {
    private val platform = KeyFactory.getInstance("EC")

    override fun engineGeneratePublic(spec: KeySpec?): PublicKey = platform.generatePublic(spec)

    override fun engineGeneratePrivate(spec: KeySpec?): PrivateKey = platform.generatePrivate(spec)

    override fun <T : KeySpec?> engineGetKeySpec(key: Key?, spec: Class<T>): T = platform.getKeySpec(key, spec)

    override fun engineTranslateKey(key: Key?): Key = platform.translateKey(key)
}
