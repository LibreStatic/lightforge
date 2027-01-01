package com.librestatic.lightforge.core.security

import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A 128-bit random secret that a person can keep outside the phone. It opens the second wrapper of the
 * private album keys, so the album survives when Android erases the key bound to the screen lock.
 * The text form carries a checksum: a typing mistake is told apart from the code of another album.
 */
class PrivateRecoveryCode private constructor(private val seed: ByteArray) {
    /** Eight groups of four letters and digits, without I, L, O and U. */
    val text: String
        get() {
            val bytes = seed + checksum(seed)
            val output = StringBuilder()
            var buffer = 0
            var bits = 0
            for (byte in bytes) {
                buffer = (buffer shl 8) or (byte.toInt() and 255)
                bits += 8
                while (bits >= 5) {
                    bits -= 5
                    output.append(ALPHABET[(buffer ushr bits) and 31])
                }
                buffer = buffer and ((1 shl bits) - 1)
            }
            return output.chunked(GROUP).joinToString("-")
        }

    /** For wrapping with the device key. Never store it unprotected. */
    fun toSecretKey(): SecretKey = SecretKeySpec(seed, "AES")

    /** Encrypts [secret] so that only this code opens it, and only for the same [context]. */
    fun wrap(secret: ByteArray, context: String): PrivateAlbumCrypto.EncryptedDataKey {
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, iv, context)
        return PrivateAlbumCrypto.EncryptedDataKey(cipher.doFinal(secret), iv)
    }

    @Throws(GeneralSecurityException::class)
    fun unwrap(wrapped: PrivateAlbumCrypto.EncryptedDataKey, context: String): ByteArray =
        cipher(Cipher.DECRYPT_MODE, wrapped.iv, context).doFinal(wrapped.encryptedKey)

    private fun cipher(mode: Int, iv: ByteArray, context: String): Cipher {
        require(iv.size == 12)
        // The seed is uniformly random, so one HMAC call is a sound key derivation.
        val key = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(seed, "HmacSHA256"))
            doFinal("Lightforge private recovery wrapping v1".toByteArray(Charsets.UTF_8))
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                updateAAD(context.toByteArray(Charsets.UTF_8))
            }
        } finally { key.fill(0) }
    }

    override fun toString() = "PrivateRecoveryCode"

    companion object {
        private const val SEED_SIZE = 16
        private const val CHECKSUM_SIZE = 4
        private const val GROUP = 4
        private const val LENGTH = 32
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private val written = Regex("(?<![0-9A-Za-z])[0-9A-Za-z]{4}(?:[ \\t]*[-\u2010-\u2015 ][ \\t]*[0-9A-Za-z]{4}){7}(?![0-9A-Za-z])")

        fun generate() = PrivateRecoveryCode(ByteArray(SEED_SIZE).also(SecureRandom()::nextBytes))

        fun fromSecretKey(key: SecretKey): PrivateRecoveryCode {
            val seed = requireNotNull(key.encoded)
            require(seed.size == SEED_SIZE) { "Invalid private recovery seed" }
            return PrivateRecoveryCode(seed)
        }

        /** Null when the text is not a complete, correctly copied code. */
        fun parse(text: String): PrivateRecoveryCode? {
            val symbols = text.filter { it.isLetterOrDigit() }.uppercase(java.util.Locale.ROOT)
                .replace('O', '0').replace('I', '1').replace('L', '1')
            if (symbols.length != LENGTH) return null
            val bytes = ByteArray(SEED_SIZE + CHECKSUM_SIZE)
            var buffer = 0
            var bits = 0
            var index = 0
            for (symbol in symbols) {
                val value = ALPHABET.indexOf(symbol)
                if (value < 0) return null
                buffer = (buffer shl 5) or value
                bits += 5
                if (bits >= 8) {
                    bits -= 8
                    bytes[index++] = (buffer ushr bits).toByte()
                    buffer = buffer and ((1 shl bits) - 1)
                }
            }
            val seed = bytes.copyOf(SEED_SIZE)
            return if (MessageDigest.isEqual(checksum(seed), bytes.copyOfRange(SEED_SIZE, bytes.size))) PrivateRecoveryCode(seed) else null
        }

        /** Finds the code inside a saved note, which also holds an explanation in the person's language. */
        fun find(document: String): PrivateRecoveryCode? =
            parse(document) ?: written.findAll(document).firstNotNullOfOrNull { parse(it.value) }

        private fun checksum(seed: ByteArray) =
            MessageDigest.getInstance("SHA-256").digest(seed).copyOf(CHECKSUM_SIZE)
    }
}
