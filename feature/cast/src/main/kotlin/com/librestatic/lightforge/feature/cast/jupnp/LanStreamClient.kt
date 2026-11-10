package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.DescriptorException
import com.librestatic.lightforge.feature.cast.DescriptorGuard
import com.librestatic.lightforge.feature.cast.HttpResponse
import com.librestatic.lightforge.feature.cast.Ipv4
import com.librestatic.lightforge.feature.cast.LanHttpClient
import com.librestatic.lightforge.feature.cast.LocationPolicy
import com.librestatic.lightforge.feature.cast.WifiState
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.jupnp.model.message.StreamRequestMessage
import org.jupnp.model.message.StreamResponseMessage
import org.jupnp.model.message.UpnpMessage
import org.jupnp.model.message.UpnpResponse
import org.jupnp.transport.spi.StreamClient
import org.jupnp.transport.spi.StreamClientConfiguration

/**
 * jUPnP's only HTTP egress. It sends through [LanHttpClient] (raw sockets from the Wi-Fi network, so the
 * app's cleartext policy stays untouched and nothing leaves over mobile data or a VPN), refuses every target
 * outside the Wi-Fi subnet, never follows redirects, and runs [DescriptorGuard] over each response body
 * before jUPnP's XML binders get to see it. At most [MAX_CONCURRENT_GETS] description fetches run at once.
 */
internal class LanStreamClient(
    private val http: LanHttpClient,
    private val wifi: WifiState.Connected,
    private val configuration: StreamClientConfiguration,
) : StreamClient<StreamClientConfiguration> {
    private val getPermits = Semaphore(MAX_CONCURRENT_GETS)

    @Throws(InterruptedException::class)
    override fun sendRequest(message: StreamRequestMessage): StreamResponseMessage? {
        val uri = message.uri ?: return null
        if (!isAllowedTarget(uri)) return null
        val method = message.operation.httpMethodName
        if (method != "GET" && method != "POST") return null
        val isGet = method == "GET"
        if (isGet && !getPermits.tryAcquire(ACQUIRE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) return null
        try {
            val body = if (message.hasBody()) message.bodyBytes else null
            val response = try {
                http.request(method, uri.toString(), requestHeaders(message), body)
            } catch (e: IOException) {
                return null
            } catch (e: IllegalArgumentException) {
                return null
            }
            return try {
                DescriptorGuard.inspect(response.body, uri.toString())
                toMessage(response)
            } catch (e: DescriptorException) {
                null
            }
        } finally {
            if (isGet) getPermits.release()
        }
    }

    override fun stop() = Unit

    override fun getConfiguration(): StreamClientConfiguration = configuration

    internal fun isAllowedTarget(uri: URI): Boolean {
        if (uri.scheme?.lowercase(Locale.ROOT) != "http" || uri.rawUserInfo != null) return false
        val host = uri.host ?: return false
        // Only literal IPv4 addresses: no name resolution on behalf of a renderer.
        val address = Ipv4.parse(host) ?: return false
        return LocationPolicy.sameSubnet(address, wifi.address, wifi.prefixLength) && address != wifi.address
    }

    private fun requestHeaders(message: StreamRequestMessage): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((name, values) in message.headers) {
            if (name.lowercase(Locale.ROOT) in SKIPPED_HEADERS) continue
            val value = values.firstOrNull() ?: continue
            if (name.any { it == '\r' || it == '\n' } || value.any { it == '\r' || it == '\n' }) continue
            // jUPnP normalises header names; UPnP stacks conventionally send SOAPACTION in capitals.
            out[if (name.equals("SOAPACTION", ignoreCase = true)) "SOAPACTION" else name] = value
        }
        return out
    }

    private fun toMessage(response: HttpResponse): StreamResponseMessage {
        val message = StreamResponseMessage(UpnpResponse(response.status, reason(response.status)))
        for ((name, value) in response.headers) {
            if (name in IGNORED_RESPONSE_HEADERS) continue
            message.headers.add(name, value)
        }
        if (response.body.isNotEmpty()) {
            val bytes = response.body.toByteArray(Charsets.UTF_8)
            if (message.isContentTypeMissingOrText) message.setBodyCharacters(bytes)
            else message.setBody(UpnpMessage.BodyType.BYTES, bytes)
        }
        return message
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        500 -> "Internal Server Error"
        else -> "HTTP $status"
    }

    companion object {
        const val MAX_CONCURRENT_GETS = 4
        private const val ACQUIRE_TIMEOUT_SECONDS = 20L
        private val SKIPPED_HEADERS = setOf("host", "content-length", "connection", "user-agent", "transfer-encoding")
        private val IGNORED_RESPONSE_HEADERS = setOf("content-length", "transfer-encoding", "connection")
    }
}
