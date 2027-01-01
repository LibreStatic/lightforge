package com.librestatic.lightforge.core.remotestorage.ftp

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSession
import kotlin.concurrent.withLock

/**
 * TLS over a connected socket, for the two things FTP needs and the platform's own socket does not do:
 *
 * - The files travel over connections with a port of their own, and Android remembers a session by the real port of
 *   the connection. An engine is told which server it is talking to, so the session of the main connection is found.
 * - Closing waits for the server's side. The platform closes at once, with the server's session tickets still unread;
 *   that resets the connection and the end of an uploaded file is lost. Reading them also provides the ticket the
 *   next file needs, because since TLS 1.3 each one can be used only once.
 *
 * One command at a time uses it, as the protocol works; only [close] may come from another thread.
 */
internal class TlsSocket(
    private val plain: Socket,
    private val engine: SSLEngine,
    /** Whether an upload looks for its ticket before it ends; [onNoTicket] says that this server gives none. */
    private val expectsTicket: Boolean = true,
    private val onTicket: () -> Unit = {},
    private val onNoTicket: () -> Unit = {},
) : Socket() {
    private val source = plain.getInputStream()
    private val sink = plain.getOutputStream()
    private val turn = ReentrantLock()
    private val closing = AtomicBoolean()

    /** Both are always ready to be read from. */
    private var received = ByteBuffer.allocate(engine.session.packetBufferSize).apply { flip() }
    private var content = ByteBuffer.allocate(engine.session.applicationBufferSize).apply { flip() }
    private var outgoing = ByteBuffer.allocate(engine.session.packetBufferSize)
    private var ended = false
    private var downloading = false

    val session: SSLSession
        get() = engine.session

    fun startHandshake() = turn.withLock {
        engine.useClientMode = true
        engine.beginHandshake()
        try {
            while (true) {
                answer()
                if (engine.handshakeStatus != HandshakeStatus.NEED_UNWRAP) break
                if (!receive()) throw SSLHandshakeException("Closed before the connection was protected")
            }
        } catch (error: IOException) {
            // Tells the server why, when there is something to tell.
            runCatching { answer() }
            throw error
        }
    }

    /** What the engine wants to say by itself. */
    private fun answer() {
        while (true) {
            when (engine.handshakeStatus) {
                HandshakeStatus.NEED_TASK -> while (true) (engine.delegatedTask ?: break).run()
                HandshakeStatus.NEED_WRAP -> if (!send(Nothing.duplicate())) return
                else -> return
            }
        }
    }

    /** One record; false when nothing more can be sent. */
    private fun send(data: ByteBuffer): Boolean {
        while (true) {
            outgoing.clear()
            val before = data.position()
            val status = engine.wrap(data, outgoing).status
            if (status == Status.BUFFER_OVERFLOW) {
                outgoing = ByteBuffer.allocate(maxOf(engine.session.packetBufferSize, outgoing.capacity() * 2))
                continue
            }
            sink.write(outgoing.array(), 0, outgoing.position())
            sink.flush()
            return status == Status.OK && (outgoing.position() > 0 || data.position() > before)
        }
    }

    /** One record into [content], which has to be empty; false when the server finished. */
    private fun receive(): Boolean {
        while (true) {
            content.clear()
            val status =
                try {
                    engine.unwrap(received, content).status
                } finally {
                    content.flip()
                }
            when (status) {
                Status.OK -> return true
                Status.BUFFER_OVERFLOW ->
                    content = ByteBuffer.allocate(maxOf(engine.session.applicationBufferSize, content.capacity() * 2)).apply { flip() }
                Status.BUFFER_UNDERFLOW -> if (!fill()) ended = true
                else -> ended = true
            }
            if (ended) return false
        }
    }

    private fun fill(): Boolean {
        if (received.remaining() == received.capacity()) {
            received = ByteBuffer.allocate(maxOf(engine.session.packetBufferSize, received.capacity() * 2)).put(received).apply { flip() }
        }
        received.compact()
        try {
            val count = source.read(received.array(), received.position(), received.remaining())
            if (count > 0) received.position(received.position() + count)
            return count >= 0
        } finally {
            received.flip()
        }
    }

    private val input =
        object : InputStream() {
            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
            }

            override fun read(buffer: ByteArray, start: Int, length: Int): Int = turn.withLock {
                if (closing.get()) throw SocketException("Socket closed")
                downloading = true
                if (length == 0) return@withLock 0
                while (!content.hasRemaining()) {
                    if (ended || !receive()) return@withLock -1
                    noticeTicket()
                    answer()
                }
                val count = minOf(length, content.remaining())
                content.get(buffer, start, count)
                count
            }

            override fun available(): Int = content.remaining()

            override fun close() = this@TlsSocket.close()
        }

    private val output =
        object : OutputStream() {
            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

            override fun write(buffer: ByteArray, start: Int, length: Int) = turn.withLock {
                val data = ByteBuffer.wrap(buffer, start, length)
                while (data.hasRemaining()) {
                    if (closing.get() || !send(data)) throw SocketException("Socket closed")
                }
            }

            override fun close() = this@TlsSocket.close()
        }

    override fun close() {
        if (!closing.compareAndSet(false, true)) return
        // Someone who cancels while a read or a write waits does not wait too.
        if (turn.tryLock()) {
            try {
                runCatching { sayGoodbye() }
            } finally {
                turn.unlock()
            }
        }
        plain.close()
    }

    /** A server sends it as soon as the connection is protected, and once we said goodbye it would be ignored. */
    private fun takeTicket() {
        if (!expectsTicket || downloading || ended || engine.session.protocol != "TLSv1.3") return
        val usual = plain.soTimeout
        plain.soTimeout = TicketMillis
        try {
            if (receive()) noticeTicket()
        } catch (_: SocketTimeoutException) {
            onNoTicket()
        } finally {
            plain.soTimeout = usual
        }
    }

    /** The only thing a server sends by itself, without content, once a TLS 1.3 connection is open. */
    private fun noticeTicket() {
        if (!content.hasRemaining() && engine.session.protocol == "TLSv1.3") onTicket()
    }

    private fun sayGoodbye() {
        takeTicket()
        engine.closeOutbound()
        while (!engine.isOutboundDone && send(Nothing.duplicate())) Unit
        // Nothing is owed to a download that is left half way.
        if (downloading) return
        plain.shutdownOutput()
        plain.soTimeout = plain.soTimeout.let { if (it == 0) GoodbyeMillis else minOf(it, GoodbyeMillis) }
        val until = System.nanoTime() + GoodbyeMillis * 1_000_000L
        while (!ended && System.nanoTime() < until) receive()
    }

    override fun getInputStream(): InputStream = input

    override fun getOutputStream(): OutputStream = output

    override fun isConnected() = plain.isConnected

    override fun isBound() = plain.isBound

    override fun isClosed() = closing.get() || plain.isClosed

    override fun getInetAddress(): InetAddress? = plain.inetAddress

    override fun getLocalAddress(): InetAddress? = plain.localAddress

    override fun getPort() = plain.port

    override fun getLocalPort() = plain.localPort

    override fun getSoTimeout() = plain.soTimeout

    override fun setSoTimeout(timeout: Int) {
        plain.soTimeout = timeout
    }

    override fun setKeepAlive(on: Boolean) {
        plain.keepAlive = on
    }

    override fun setTcpNoDelay(on: Boolean) {
        plain.tcpNoDelay = on
    }

    private companion object {
        const val GoodbyeMillis = 10_000
        const val TicketMillis = 2_000
        val Nothing: ByteBuffer = ByteBuffer.allocate(0)
    }
}
