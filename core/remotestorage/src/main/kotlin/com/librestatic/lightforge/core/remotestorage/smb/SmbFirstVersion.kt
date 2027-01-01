package com.librestatic.lightforge.core.remotestorage.smb

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.newSocket
import java.io.DataInputStream
import java.net.InetSocketAddress


/**
 * Recognises a server that only speaks SMB 1, which Windows and Samba turned off years ago because it is not safe.
 * The app never uses it; it asks this one question so that it can say what is wrong instead of "not found".
 */
internal object SmbFirstVersion {
    fun isAllThereIs(host: String, port: Int, cancellation: RemoteCancellation, timeoutMillis: Int = 5_000): Boolean {
        val socket = cancellation.newSocket()
        cancellation.register(socket)
        return try {
            socket.connect(InetSocketAddress(host, port), timeoutMillis)
            socket.soTimeout = timeoutMillis
            socket.getOutputStream().run { write(question()); flush() }
            val input = DataInputStream(socket.getInputStream())
            val length = input.readInt() and 0xFFFFFF
            if (length !in Header + 3..MaxAnswer) return false
            accepts(ByteArray(length).also(input::readFully))
        } catch (_: java.io.IOException) {
            cancellation.check()
            false
        } finally {
            runCatching { socket.close() }
            cancellation.unregister(socket)
        }
    }

    /** "Do you speak NT LM 0.12?", the only SMB 1 dialect still found. */
    fun question(): ByteArray {
        val dialect = byteArrayOf(2) + "NT LM 0.12".toByteArray(Charsets.US_ASCII) + 0
        val message = ByteArray(Header)
        Mark.copyInto(message)
        message[4] = Negotiate
        message[9] = 0x18
        message[10] = 0x01
        message[11] = 0x48
        val body = message + byteArrayOf(0, dialect.size.toByte(), 0) + dialect
        return byteArrayOf(0, 0, 0, body.size.toByte()) + body
    }

    /** A yes names the first dialect of the list; a server without SMB 1 says 0xFFFF or answers in SMB 2. */
    fun accepts(answer: ByteArray): Boolean =
        answer.size >= Header + 3 &&
            Mark.indices.all { answer[it] == Mark[it] } &&
            answer[4] == Negotiate &&
            answer.slice(5..8).all { it == 0.toByte() } &&
            answer[Header] > 0 &&
            answer[Header + 1] == 0.toByte() &&
            answer[Header + 2] == 0.toByte()

    private val Mark = byteArrayOf(0xFF.toByte(), 'S'.code.toByte(), 'M'.code.toByte(), 'B'.code.toByte())
    private const val Negotiate: Byte = 0x72
    private const val Header = 32
    private const val MaxAnswer = 64 * 1024
}
