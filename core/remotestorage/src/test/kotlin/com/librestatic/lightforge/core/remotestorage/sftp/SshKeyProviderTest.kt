package com.librestatic.lightforge.core.remotestorage.sftp

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.InvalidKeySpecException
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SshKeyProviderTest {
    private val keys = KeyFactory.getInstance("Ed25519", SshKeyProvider)
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** RFC 8032, 7.1, test 2. */
    private val seed = hex("4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb")
    private val point = hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
    private val signed =
        hex("92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00")

    /** The two versions of the format: the second is the one SSHJ writes and Android refuses. */
    private val first = hex("302e020100300506032b657004220420") + seed
    private val second = hex("302e020101300506032b657004220420") + seed
    private val public = hex("302a300506032b6570032100") + point

    @Test
    fun signsAsTheStandardSaysWithBothVersionsOfAKeyFile() {
        for (encoded in listOf(first, second)) {
            val key = keys.generatePrivate(PKCS8EncodedKeySpec(encoded))
            assertEquals("Ed25519", key.algorithm)
            assertArrayEquals(first, key.encoded)
            val signature = Signature.getInstance("Ed25519", SshKeyProvider).run {
                initSign(key)
                update(0x72)
                sign()
            }
            assertArrayEquals(signed, signature)
        }
    }

    @Test
    fun verifiesTheSameAsThePlatformAndRefusesAnotherMessage() {
        val key = keys.generatePublic(X509EncodedKeySpec(public))
        assertArrayEquals(public, key.encoded)
        fun verifies(message: Byte) = Signature.getInstance("Ed25519", SshKeyProvider).run {
            initVerify(key)
            update(message)
            verify(signed)
        }
        assertTrue(verifies(0x72))
        assertFalse(verifies(0x73))
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val message = "hola".toByteArray()
        val ours = Signature.getInstance("Ed25519", SshKeyProvider)
        val platform = Signature.getInstance("Ed25519", "SunEC")
        platform.initSign(pair.private); platform.update(message)
        ours.initVerify(pair.public); ours.update(message)
        assertTrue(ours.verify(platform.sign()))
        ours.initSign(pair.private); ours.update(message)
        platform.initVerify(pair.public); platform.update(message)
        assertTrue(platform.verify(ours.sign()))
    }

    @Test
    fun damagedKeysAreRefused() {
        for (encoded in listOf(ByteArray(0), ByteArray(48), second.copyOf(47), hex("302e020101300506032b656e04220420") + seed)) {
            assertThrows(InvalidKeySpecException::class.java) { keys.generatePrivate(PKCS8EncodedKeySpec(encoded)) }
        }
        assertThrows(InvalidKeySpecException::class.java) { keys.generatePublic(X509EncodedKeySpec(public.copyOf(40))) }
    }

    @Test
    fun readsEcdsaKeysUnderTheNameSshUses() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val read = KeyFactory.getInstance("ECDSA", SshKeyProvider).generatePublic(X509EncodedKeySpec(pair.public.encoded))
        assertEquals(pair.public, read)
    }

    @Test
    fun comesAfterEveryProviderOfTheSystem() {
        // Another test in this process may have installed it before some library added its own provider.
        java.security.Security.removeProvider(SshKeyProvider.name)
        val before = java.security.Security.getProviders().map { it.name }
        SshKeyProvider.install()
        SshKeyProvider.install()
        assertEquals(before + SshKeyProvider.name, java.security.Security.getProviders().map { it.name })
        assertFalse(KeyFactory.getInstance("Ed25519").provider === SshKeyProvider)
    }
}
