package com.librestatic.lightforge.feature.privatealbum

import android.content.Context
import android.system.Os
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hands SQLCipher the key it would compute from the index password, so that it does not compute it
 * again. SQLCipher stretches the password on every connection, which takes seconds on a phone. That
 * protects weak passwords, and this one is already 32 random bytes.
 *
 * The database does not change: it still opens with the password alone. The stored copy is encrypted
 * with the password, so it opens nothing that the password does not, and it can be deleted at any time.
 */
internal class PrivateIndexConnectionKey(private val context: Context, private val databaseName: String) {
    private val file = file(context, databaseName)

    /** The caller clears the result. An index without content yet gets its salt here. */
    fun derive(password: ByteArray): ByteArray {
        require(password.size == PASSWORD_SIZE)
        val salt = storedSalt() ?: ByteArray(SALT_SIZE).also { SecureRandom().nextBytes(it) }
        val key = read(password, salt) ?: stretch(password, salt).also { write(password, salt, it) }
        return try { rawKey(key, salt) } finally { key.fill(0) }
    }

    /** SQLCipher keeps its salt in the first bytes of the main file. */
    private fun storedSalt(): ByteArray? {
        val database = context.getDatabasePath(databaseName)
        PrivateIndexStorage.requireRegularOrAbsent(database)
        if (!database.exists() || database.length() == 0L) return null
        val salt = ByteArray(SALT_SIZE)
        FileInputStream(database).use { check(it.read(salt) == SALT_SIZE) { "Private index header is incomplete" } }
        return salt
    }

    private fun read(password: ByteArray, salt: ByteArray): ByteArray? = try {
        PrivateIndexStorage.requireRegularOrAbsent(file)
        if (file.length() != STORED_SIZE.toLong()) null
        else {
            val stored = file.readBytes()
            cipher(Cipher.DECRYPT_MODE, password, salt, stored.copyOf(IV_SIZE)).doFinal(stored, IV_SIZE, stored.size - IV_SIZE)
        }
    } catch (failure: Exception) {
        // Another password or salt, or a damaged copy: it is computed again.
        Log.i("PrivateAlbum", "The stored index key is not usable: ${failure.javaClass.simpleName}")
        null
    }

    private fun write(password: ByteArray, salt: ByteArray, key: ByteArray) {
        val temporary = File(file.path + ".new")
        try {
            listOf(file, temporary).forEach(PrivateIndexStorage::requireRegularOrAbsent)
            val iv = ByteArray(IV_SIZE).also { SecureRandom().nextBytes(it) }
            val stored = iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(key)
            FileOutputStream(temporary).use { it.write(stored); it.fd.sync() }
            Os.rename(temporary.path, file.path)
        } catch (failure: Exception) {
            // The album opens without it, only slower next time.
            Log.w("PrivateAlbum", "The index key could not be stored: ${failure.javaClass.simpleName}")
            temporary.delete()
        }
    }

    private fun cipher(mode: Int, password: ByteArray, salt: ByteArray, iv: ByteArray): Cipher {
        val wrapping = hmac("HmacSHA256", password).doFinal("Lightforge private index connection key v1".toByteArray(Charsets.UTF_8))
        try {
            return Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(wrapping, "AES"), GCMParameterSpec(128, iv))
                updateAAD(databaseName.toByteArray(Charsets.UTF_8))
                updateAAD(salt)
            }
        } finally { wrapping.fill(0) }
    }

    companion object {
        private const val PASSWORD_SIZE = 32
        private const val SALT_SIZE = 16
        private const val KEY_SIZE = 32
        private const val IV_SIZE = 12
        private const val STORED_SIZE = IV_SIZE + KEY_SIZE + 16

        /** The defaults of SQLCipher 4, which every private index uses. */
        private const val ITERATIONS = 256_000

        fun file(context: Context, databaseName: String) =
            File(PrivateIndexKey(context, databaseName).file.path.removeSuffix(".key") + ".fast")

        /** PBKDF2-HMAC-SHA512, first block. The platform version only takes text passwords. */
        internal fun stretch(password: ByteArray, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
            val mac = hmac("HmacSHA512", password)
            mac.update(salt)
            val step = mac.doFinal(byteArrayOf(0, 0, 0, 1))
            val result = step.copyOf()
            repeat(iterations - 1) {
                mac.update(step)
                mac.doFinal(step, 0)
                for (index in result.indices) result[index] = (result[index].toInt() xor step[index].toInt()).toByte()
            }
            return result.copyOf(KEY_SIZE).also { step.fill(0); result.fill(0) }
        }

        /** SQLCipher's format for a finished key followed by its salt: x'…' in hexadecimal. */
        private fun rawKey(key: ByteArray, salt: ByteArray): ByteArray {
            val digits = "0123456789abcdef"
            val text = ByteArray(3 + 2 * (key.size + salt.size))
            text[0] = 'x'.code.toByte()
            text[1] = '\''.code.toByte()
            text[text.size - 1] = '\''.code.toByte()
            for (index in 0 until key.size + salt.size) {
                val value = (if (index < key.size) key[index] else salt[index - key.size]).toInt() and 0xff
                text[2 + 2 * index] = digits[value shr 4].code.toByte()
                text[3 + 2 * index] = digits[value and 15].code.toByte()
            }
            return text
        }

        @Throws(GeneralSecurityException::class)
        private fun hmac(algorithm: String, key: ByteArray) = Mac.getInstance(algorithm).apply { init(SecretKeySpec(key, algorithm)) }
    }
}
