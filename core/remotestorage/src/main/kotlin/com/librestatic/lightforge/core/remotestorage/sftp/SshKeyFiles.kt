package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.StringReader
import java.security.KeyFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.keyprovider.KeyPairWrapper
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.bouncycastle.asn1.ASN1OctetString
import org.bouncycastle.asn1.pkcs.PBES2Parameters
import org.bouncycastle.asn1.pkcs.PBKDF2Params
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.pkcs.RSAPrivateKey
import org.bouncycastle.asn1.sec.ECPrivateKey
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.crypto.Digest
import org.bouncycastle.crypto.PBEParametersGenerator
import org.bouncycastle.crypto.digests.SHA1Digest
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.digests.SHA384Digest
import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.modes.CBCBlockCipher
import org.bouncycastle.crypto.paddings.PaddedBufferedBlockCipher
import org.bouncycastle.crypto.params.ParametersWithIV
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo

/** Reads the key file someone chose. It is read whole here, so a problem with the file is not taken for the network. */
internal object SshKeyFiles {
    private val Accepted = setOf(KeyType.RSA, KeyType.ECDSA256, KeyType.ECDSA384, KeyType.ECDSA521, KeyType.ED25519)

    fun load(client: SSHClient, content: String, passphrase: CharArray): KeyProvider {
        val provider =
            try {
                // SSHJ takes PEM/OpenSSH content, so SAF keys never need a plaintext disk copy.
                NamedKeyProvider(read(client, content, passphrase))
                    .also { it.private; it.public }
            } catch (_: Exception) {
                // A wrong phrase, a public key or some other file: the screen asks for the key and its phrase again.
                throw RemoteStorageException(RemoteFailure.AUTHENTICATION, refusal = RemoteRefusal.KEY_NOT_OPENED)
            }
        if (provider.type !in Accepted) throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
        return provider
    }

    private fun read(client: SSHClient, content: String, passphrase: CharArray): KeyProvider {
        return openssl(content, passphrase)?.let(::pair)
            ?: client.loadKeys(content, null, PasswordUtils.createOneOff(passphrase))
    }

    /** Both halves with what every Android version has; null for a kind this does not know. */
    private fun pair(info: PrivateKeyInfo): KeyProvider? {
        val whole = PKCS8EncodedKeySpec(info.encoded)
        return when (info.privateKeyAlgorithm.algorithm.id) {
            "1.3.101.112" -> SshEd25519PrivateKey.read(info.encoded).let { KeyPairWrapper(it.publicKey(), it) }
            "1.2.840.113549.1.1.1" -> {
                val numbers = RSAPrivateKey.getInstance(info.parsePrivateKey())
                val rsa = KeyFactory.getInstance("RSA")
                KeyPairWrapper(rsa.generatePublic(RSAPublicKeySpec(numbers.modulus, numbers.publicExponent)), rsa.generatePrivate(whole))
            }
            "1.2.840.10045.2.1" -> {
                val point = ECPrivateKey.getInstance(info.parsePrivateKey()).publicKey ?: return null
                val ec = KeyFactory.getInstance("EC")
                val open = SubjectPublicKeyInfo(info.privateKeyAlgorithm, point.bytes)
                KeyPairWrapper(ec.generatePublic(X509EncodedKeySpec(open.encoded)), ec.generatePrivate(whole))
            }
            else -> null
        }
    }

    /**
     * "BEGIN PRIVATE KEY" with or without a phrase, as OpenSSL writes them. SSHJ does not read Ed25519 kept this way,
     * and for the others it asks Android for things that some or all versions do not have.
     */
    private fun openssl(content: String, passphrase: CharArray): PrivateKeyInfo? {
        if (Kinds.none { "-----BEGIN $it-----" in content }) return null
        return when (val found = PEMParser(StringReader(content)).use { it.readObject() }) {
            is PrivateKeyInfo -> found
            is PKCS8EncryptedPrivateKeyInfo -> unlock(found, passphrase)
            else -> null
        }
    }

    /** The protection OpenSSL uses since 1.1; null for any older one, which is left to SSHJ. */
    private fun unlock(info: PKCS8EncryptedPrivateKeyInfo, passphrase: CharArray): PrivateKeyInfo? {
        val locked = info.toASN1Structure()
        if (locked.encryptionAlgorithm.algorithm.id != "1.2.840.113549.1.5.13") return null
        val scheme = PBES2Parameters.getInstance(locked.encryptionAlgorithm.parameters)
        if (scheme.keyDerivationFunc.algorithm.id != "1.2.840.113549.1.5.12") return null
        val bits = AesCbcBits[scheme.encryptionScheme.algorithm.id] ?: return null
        val derivation = PBKDF2Params.getInstance(scheme.keyDerivationFunc.parameters)
        val digest = Digests[derivation.prf.algorithm.id]?.invoke() ?: return null
        val phrase = PBEParametersGenerator.PKCS5PasswordToUTF8Bytes(passphrase)
        try {
            val generator = PKCS5S2ParametersGenerator(digest)
            generator.init(phrase, derivation.salt, derivation.iterationCount.toInt())
            val iv = ASN1OctetString.getInstance(scheme.encryptionScheme.parameters).octets
            val cipher = PaddedBufferedBlockCipher(CBCBlockCipher.newInstance(AESEngine.newInstance()))
            cipher.init(false, ParametersWithIV(generator.generateDerivedParameters(bits), iv))
            val opened = ByteArray(cipher.getOutputSize(locked.encryptedData.size))
            var size = cipher.processBytes(locked.encryptedData, 0, locked.encryptedData.size, opened, 0)
            size += cipher.doFinal(opened, size)
            return PrivateKeyInfo.getInstance(opened.copyOf(size)).also { opened.fill(0) }
        } finally {
            phrase.fill(0)
        }
    }

    private val Kinds = listOf("PRIVATE KEY", "ENCRYPTED PRIVATE KEY")
    private val AesCbcBits =
        mapOf("2.16.840.1.101.3.4.1.2" to 128, "2.16.840.1.101.3.4.1.22" to 192, "2.16.840.1.101.3.4.1.42" to 256)
    private val Digests =
        mapOf<String, () -> Digest>(
            "1.2.840.113549.2.7" to ::SHA1Digest,
            "1.2.840.113549.2.9" to ::SHA256Digest,
            "1.2.840.113549.2.10" to ::SHA384Digest,
            "1.2.840.113549.2.11" to ::SHA512Digest,
        )
}
