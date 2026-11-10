package com.librestatic.lightforge.feature.cast

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Locale
import javax.net.SocketFactory

/** [headers] has lower-cased names. */
data class HttpResponse(val status: Int, val body: String, val headers: Map<String, String> = emptyMap())

/**
 * Minimal HTTP/1.1 client over raw sockets for talking to renderers on the LAN. The app's network security
 * config forbids cleartext for HttpURLConnection, and UPnP is plain http, so the policy stays untouched and
 * this client is used instead. It is created from the Wi-Fi network's [SocketFactory] so control traffic never
 * leaves over mobile data or a VPN. It never follows redirects, bounds the body, and enforces an overall deadline.
 */
class LanHttpClient(
    private val socketFactory: SocketFactory = SocketFactory.getDefault(),
    private val connectTimeoutMs: Int = 4_000,
    private val readTimeoutMs: Int = 8_000,
    private val deadlineMs: Long = 15_000,
    private val maxBodyBytes: Int = 512 * 1024,
) {
    fun get(url: String): HttpResponse = execute("GET", url, emptyMap(), null)

    /** [method] is GET or POST; [headers] must not contain Host, Content-Length or Connection. */
    fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpResponse =
        execute(method, url, headers, body)

    private fun execute(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            throw IOException("Invalid URL", e)
        }
        if (uri.scheme?.lowercase(Locale.ROOT) != "http") throw IOException("Only http is supported")
        val host = uri.host ?: throw IOException("URL has no host")
        val port = if (uri.port > 0) uri.port else 80
        val path = (uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        val deadline = System.nanoTime() + deadlineMs * 1_000_000
        val socket = socketFactory.createSocket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), minOf(connectTimeoutMs.toLong(), remainingMs(deadline)).toInt())
            val out = socket.getOutputStream()
            val hostHeader = if (uri.port > 0) "$host:$port" else host
            val head = StringBuilder("$method $path HTTP/1.1\r\nHost: $hostHeader\r\nConnection: close\r\n")
            head.append("User-Agent: Lightforge/1.0 UPnP/1.0\r\n")
            headers.forEach { (k, v) ->
                require('\r' !in k && '\n' !in k && '\r' !in v && '\n' !in v) { "Bad header" }
                head.append(k).append(": ").append(v).append("\r\n")
            }
            if (body != null) head.append("Content-Length: ").append(body.size).append("\r\n")
            head.append("\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            if (body != null) out.write(body)
            out.flush()
            return readResponse(socket, deadline)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun remainingMs(deadline: Long): Long {
        val left = (deadline - System.nanoTime()) / 1_000_000
        if (left <= 0) throw SocketTimeoutException("Deadline exceeded")
        return left
    }

    private class Reader(val socket: Socket, val deadline: Long, val readTimeoutMs: Int, val remaining: (Long) -> Long) {
        private val input: InputStream = socket.getInputStream()
        private val buffer = ByteArray(8192)
        private var pos = 0
        private var limit = 0

        fun read(): Int {
            if (pos == limit) {
                socket.soTimeout = minOf(readTimeoutMs.toLong(), remaining(deadline)).toInt().coerceAtLeast(1)
                val n = input.read(buffer)
                if (n < 0) return -1
                pos = 0
                limit = n
            }
            return buffer[pos++].toInt() and 0xFF
        }

        /** A CRLF/LF terminated line of at most [max] bytes, or null at EOF before any byte. */
        fun line(max: Int): String? {
            val sb = StringBuilder()
            while (true) {
                val b = read()
                if (b < 0) return if (sb.isEmpty()) null else throw IOException("Truncated response")
                if (b == '\n'.code) return sb.toString().trimEnd('\r')
                if (sb.length >= max) throw IOException("Line too long")
                sb.append(b.toChar())
            }
        }
    }

    private fun readResponse(socket: Socket, deadline: Long): HttpResponse {
        val reader = Reader(socket, deadline, readTimeoutMs, ::remainingMs)
        val statusLine = reader.line(MAX_LINE) ?: throw IOException("Empty response")
        val parts = statusLine.split(' ', limit = 3)
        if (parts.size < 2 || !parts[0].startsWith("HTTP/1.")) throw IOException("Malformed status line")
        val status = parts[1].toIntOrNull() ?: throw IOException("Malformed status line")
        val headers = HashMap<String, String>()
        var headerBytes = 0
        while (true) {
            val line = reader.line(MAX_LINE) ?: throw IOException("Truncated headers")
            if (line.isEmpty()) break
            headerBytes += line.length
            if (headerBytes > MAX_HEADER_BYTES) throw IOException("Headers too large")
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers[line.substring(0, idx).trim().lowercase(Locale.ROOT)] = line.substring(idx + 1).trim()
        }
        val out = ByteArrayOutputStream()
        fun take(b: Int) {
            if (out.size() >= maxBodyBytes) throw IOException("Response too large")
            out.write(b)
        }
        val chunked = headers["transfer-encoding"]?.lowercase(Locale.ROOT)?.contains("chunked") == true
        val contentLength = headers["content-length"]?.toLongOrNull()
        when {
            chunked -> {
                while (true) {
                    val sizeLine = reader.line(MAX_LINE) ?: throw IOException("Truncated chunk")
                    val size = sizeLine.substringBefore(';').trim().toIntOrNull(16)?.takeIf { it >= 0 }
                        ?: throw IOException("Bad chunk size")
                    if (size == 0) break
                    if (out.size() + size.toLong() > maxBodyBytes) throw IOException("Response too large")
                    repeat(size) { take(reader.read().also { if (it < 0) throw IOException("Truncated chunk") }) }
                    reader.line(MAX_LINE)
                }
            }
            contentLength != null -> {
                if (contentLength < 0 || contentLength > maxBodyBytes) throw IOException("Response too large")
                for (i in 0 until contentLength) take(reader.read().also { if (it < 0) throw IOException("Truncated body") })
            }
            else -> while (true) {
                val b = reader.read()
                if (b < 0) break
                take(b)
            }
        }
        return HttpResponse(status, out.toString(Charsets.UTF_8.name()), headers)
    }

    private companion object {
        const val MAX_LINE = 8192
        const val MAX_HEADER_BYTES = 16 * 1024
    }
}
