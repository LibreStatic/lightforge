package com.librestatic.lightforge.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Tells a key that is gone for good from a Keystore that is only failing right now. Android erases
 * authentication-bound keys when the screen lock is removed, and nothing brings them back.
 */
object PrivateKeyLoss {
    private const val KEYSTORE_NAME = "AndroidKeyStore"

    /** True only with proof. Any doubt, such as a busy Keystore or a pending unlock, is false. */
    fun isPermanentlyLost(alias: String): Boolean {
        require(alias.startsWith("lightforge.privatealbum.") && alias.length in 1..200) { "Invalid private key alias" }
        return try {
            val store = KeyStore.getInstance(KEYSTORE_NAME).apply { load(null) }
            if (store.containsAlias(alias)) isInvalidated(store, alias) else isAbsentFromWorkingStore(store, alias)
        } catch (_: Exception) {
            false
        }
    }

    private fun isInvalidated(store: KeyStore, alias: String): Boolean = try {
        val key = store.getKey(alias, null) as? SecretKey
        if (key != null) Cipher.getInstance("AES/GCM/NoPadding").init(Cipher.ENCRYPT_MODE, key)
        false
    } catch (failure: Exception) {
        generateSequence<Throwable>(failure) { it.cause }.take(12).any { it is KeyPermanentlyInvalidatedException } ||
            // Android 11 reports it while loading the key and keeps only the message.
            (failure is UnrecoverableKeyException && failure.message == KeyPermanentlyInvalidatedException().message)
    }

    /**
     * The platform reports a failed lookup as a missing key. A new key that the same listing shows
     * proves that the Keystore answers, so an alias missing from that listing really is gone.
     */
    private fun isAbsentFromWorkingStore(store: KeyStore, alias: String): Boolean {
        val probe = "lightforge.privatealbum.probe.${UUID.randomUUID()}"
        try {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_NAME).run {
                init(
                    KeyGenParameterSpec.Builder(probe, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
                )
                generateKey()
            }
            val listed = store.aliases().toList()
            return probe in listed && alias !in listed && !store.containsAlias(alias)
        } finally {
            runCatching { store.deleteEntry(probe) }
        }
    }
}
