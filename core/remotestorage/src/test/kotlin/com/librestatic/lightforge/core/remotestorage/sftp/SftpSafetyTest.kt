package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.*
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey

class SftpSafetyTest {
    @Test fun rootAndChildAreLiteralAndConfined() {
        assertEquals("/data/archive", SftpPaths.root("/data//archive/"))
        assertEquals("/data/archive/backup 2026.zip", SftpPaths.child("/data/archive", "backup 2026.zip"))
        for (bad in listOf("relative", "/a/../b", "/a/./b", "/a\\b", "/a\u0000b")) {
            assertThrows(IllegalArgumentException::class.java) { SftpPaths.root(bad) }
        }
        for (bad in listOf("../a", "a/b", "a\\b", "*", "?", ".", "..", "name ")) {
            assertThrows(IllegalArgumentException::class.java) { SftpPaths.child("/data/archive", bad) }
        }
    }

    @Test fun hostPinRequiresAnExplicitExactFingerprint() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val unknown = SftpHostKeyVerifier(null)
        assertFalse(unknown.verify("fixture", 22234, pair.public))
        assertTrue(unknown.rejected)
        assertTrue(unknown.observed!!.startsWith("SHA256:"))
        assertTrue(SftpHostKeyVerifier(unknown.observed).verify("fixture", 22234, pair.public))
        assertFalse(SftpHostKeyVerifier("SHA256:" + "A".repeat(43)).verify("fixture", 22234, pair.public))
    }

    @Test fun ed25519KeysNamedByObjectIdentifierAreRecognised() {
        // Android 17 reports "1.3.101.112" where other platforms say "EdDSA".
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val public = object : PublicKey {
            override fun getAlgorithm() = "1.3.101.112"
            override fun getFormat() = pair.public.format
            override fun getEncoded() = pair.public.encoded
        }
        val private = object : PrivateKey {
            override fun getAlgorithm() = "1.3.101.112"
            override fun getFormat() = pair.private.format
            override fun getEncoded() = pair.private.encoded
        }
        val expected = SftpHostKeyVerifier(null).also { it.verify("fixture", 22, pair.public) }.observed
        val verifier = SftpHostKeyVerifier(expected)
        assertTrue(verifier.verify("fixture", 22, public))
        assertEquals(expected, verifier.observed)

        val provider = NamedKeyProvider(object : KeyProvider {
            override fun getPublic(): PublicKey = public
            override fun getPrivate(): PrivateKey = private
            override fun getType(): KeyType = KeyType.fromKey(public)
        })
        assertEquals(KeyType.ED25519, provider.type)
        assertEquals(KeyType.ED25519, KeyType.fromKey(provider.private))
        assertSame(private, (provider.private as NamedPrivateKey).key)
    }

    @Test fun aKeyThatCannotBeReadIsNotAMissingServer() {
        val unread = net.schmizz.sshj.transport.TransportException(UnsupportedOperationException("key"))
        assertEquals(RemoteFailure.UNSUPPORTED, sftpFailure(unread).failure)
        val lost = net.schmizz.sshj.transport.TransportException(java.net.SocketException("reset"))
        assertEquals(RemoteFailure.CONNECTION, sftpFailure(lost).failure)
        val keyFile = net.schmizz.sshj.common.SSHRuntimeException(java.security.spec.InvalidKeySpecException())
        assertEquals(RemoteFailure.UNSUPPORTED, sftpFailure(keyFile).failure)
    }

    @Test fun cancellationClosesSocketBeforeConnectAndRejectsNewSockets() {
        val cancellation = RemoteCancellation()
        val factory = SftpSocketFactory(cancellation)
        val socket = factory.createSocket()
        assertFalse(socket.isConnected)
        cancellation.cancel()
        assertTrue(socket.isClosed)
        val error = assertThrows(RemoteStorageException::class.java) { factory.createSocket() }
        assertEquals(RemoteFailure.CANCELLED, error.failure)
        factory.close()
    }

    @Test fun credentialsAreErasedEvenWhenValidationRejectsTheProfile() {
        val secret = RemoteCredentials.Password("discard-me".toCharArray())
        val profile = RemoteProfile(name = "fixture", protocol = RemoteProtocol.SFTP, host = "", username = "u", root = "/")
        assertThrows(RemoteStorageException::class.java) {
            SftpRemoteConnectionFactory().connect(profile, secret, RemoteCancellation())
        }
        assertTrue(secret.value.all { it == '\u0000' })
    }

    @Test fun digestHasExpectedSizeAndSha256() {
        assertEquals(RemoteDigest(3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),
            SftpRemoteConnection.digest("abc".toByteArray()))
    }
}
