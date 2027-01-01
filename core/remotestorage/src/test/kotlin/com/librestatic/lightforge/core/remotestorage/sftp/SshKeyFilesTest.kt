package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.ByteArrayOutputStream
import java.io.StringWriter
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import net.schmizz.sshj.DefaultSecurityProviderConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.KeyType
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyEncryptionContext
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PKCS8Generator
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8EncryptorBuilder
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The forms in which ssh-keygen and OpenSSL keep a key. Every key is made here and opens nothing. */
class SshKeyFilesTest {
    private val phrase = "una frase"
    private val ed25519: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    private fun pem(kind: String, content: ByteArray) =
        StringWriter().also { text -> PemWriter(text).use { it.writeObject(PemObject(kind, content)) } }.toString()

    private val openssh = pem("OPENSSH PRIVATE KEY", OpenSSHPrivateKeyUtil.encodePrivateKey(Ed25519PrivateKeyParameters(SecureRandom())))
    private val plain = pem("PRIVATE KEY", ed25519.private.encoded)
    private val plainLocked = locked(ed25519)
    private val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val rsaLocked = locked(rsa)

    /** With the public half inside, as OpenSSL keeps it; the JDK's own form leaves it out. */
    private val ec = KeyPairGenerator.getInstance("EC", BouncyCastleProvider()).apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun locked(pair: KeyPair) =
        StringWriter().also { text ->
            val lock = JceOpenSSLPKCS8EncryptorBuilder(PKCS8Generator.AES_256_CBC)
                .setProvider(BouncyCastleProvider()).setPassword(phrase.toCharArray()).build()
            PemWriter(text).use { it.writeObject(PKCS8Generator(PrivateKeyInfo.getInstance(pair.private.encoded), lock)) }
        }.toString()

    private val opensshLocked =
        ByteArrayOutputStream().also { out ->
            val context = OpenSSHKeyEncryptionContext().apply { password = phrase; cipherType = "256" }
            val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            OpenSSHKeyPairResourceWriter.INSTANCE.writePrivateKey(rsa, "test", context, out)
        }.toString("UTF-8")

    private fun load(content: String, phrase: String = ""): KeyType {
        SshKeyProvider.install()
        return SSHClient(DefaultSecurityProviderConfig()).use { SshKeyFiles.load(it, content, phrase.toCharArray()).type }
    }

    @Test
    fun readsEveryFormInWhichAKeyIsKept() {
        assertEquals(KeyType.ED25519, load(openssh))
        assertEquals(KeyType.ED25519, load(plain))
        assertEquals(KeyType.ED25519, load(plainLocked, phrase))
        assertEquals(KeyType.RSA, load(rsaLocked, phrase))
        assertEquals(KeyType.RSA, load(pem("PRIVATE KEY", rsa.private.encoded)))
        assertEquals(KeyType.ECDSA256, load(locked(ec), phrase))
        assertEquals(KeyType.RSA, load(opensshLocked, phrase))
    }

    @Test
    fun aWrongOrMissingPhraseAsksForTheKeyAgain() {
        for (content in listOf(plainLocked, rsaLocked, opensshLocked)) for (typed in listOf("otra", "")) {
            val error = assertThrows(RemoteStorageException::class.java) { load(content, typed) }
            assertEquals(RemoteFailure.AUTHENTICATION, error.failure)
            assertEquals(RemoteRefusal.KEY_NOT_OPENED, error.refusal)
        }
    }

    @Test
    fun anotherFileIsNotAMissingServer() {
        for (content in listOf("", "hola", "ssh-ed25519 AAAA ana@casa", pem("PRIVATE KEY", ByteArray(48)))) {
            val error = assertThrows(RemoteStorageException::class.java) { load(content) }
            assertEquals(RemoteFailure.AUTHENTICATION, error.failure)
            assertEquals(RemoteRefusal.KEY_NOT_OPENED, error.refusal)
        }
    }
}
