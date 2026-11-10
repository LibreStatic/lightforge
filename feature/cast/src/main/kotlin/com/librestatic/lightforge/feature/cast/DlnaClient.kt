package com.librestatic.lightforge.feature.cast

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HttpResponse(val status: Int, val body: String)

/** Blocking HTTP POST seam so [DlnaClient] can be tested without sockets. */
interface HttpTransport {
    @Throws(IOException::class)
    fun post(url: String, headers: Map<String, String>, body: String): HttpResponse
}

class HttpUrlConnectionTransport(
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 10_000,
) : HttpTransport {
    override fun post(url: String, headers: Map<String, String>, body: String): HttpResponse {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.instanceFollowRedirects = false
            val bytes = body.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(bytes) }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val text = stream?.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (out.size() < MAX_BODY) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            }.orEmpty()
            return HttpResponse(status, text)
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val MAX_BODY = 1 shl 20
    }
}

/** What a cast session needs from a renderer; [DlnaClient] is the UPnP implementation. */
interface RendererControl {
    suspend fun setAvTransportUri(uri: String, metadata: String)
    suspend fun play()
    suspend fun pause()
    suspend fun stop()
    suspend fun seek(positionMs: Long)
    suspend fun getPositionInfo(): PositionInfo
    suspend fun getTransportInfo(): TransportInfo
    suspend fun setVolume(percent: Int)
    suspend fun getVolume(): Int
}

class DlnaClient(
    private val device: RendererDevice,
    private val transport: HttpTransport = HttpUrlConnectionTransport(),
) : RendererControl {
    private suspend fun call(request: SoapRequest, url: String): Map<String, String> =
        withContext(Dispatchers.IO) {
            val response = try {
                transport.post(
                    url,
                    mapOf(
                        "Content-Type" to "text/xml; charset=\"utf-8\"",
                        "SOAPACTION" to request.soapActionHeader,
                    ),
                    request.body,
                )
            } catch (e: IOException) {
                throw DlnaException.Network(e)
            }
            SoapParser.parseResponse(response.status, response.body, request.action)
        }

    private suspend fun av(r: SoapRequest) = call(r, device.avTransport.controlUrl)

    private suspend fun rc(r: SoapRequest): Map<String, String> {
        val endpoint = device.renderingControl
            ?: throw DlnaException.Protocol("Renderer has no RenderingControl service")
        return call(r, endpoint.controlUrl)
    }

    override suspend fun setAvTransportUri(uri: String, metadata: String) {
        av(SoapBuilder.setAvTransportUri(uri, metadata))
    }

    override suspend fun play() { av(SoapBuilder.play()) }
    override suspend fun pause() { av(SoapBuilder.pause()) }
    override suspend fun stop() { av(SoapBuilder.stop()) }
    override suspend fun seek(positionMs: Long) { av(SoapBuilder.seek(positionMs)) }

    override suspend fun getPositionInfo() = SoapParser.positionInfo(av(SoapBuilder.getPositionInfo()))
    override suspend fun getTransportInfo() = SoapParser.transportInfo(av(SoapBuilder.getTransportInfo()))

    override suspend fun setVolume(percent: Int) { rc(SoapBuilder.setVolume(percent)) }

    override suspend fun getVolume(): Int =
        rc(SoapBuilder.getVolume())["CurrentVolume"]?.toIntOrNull()
            ?: throw DlnaException.Protocol("Missing CurrentVolume")
}
