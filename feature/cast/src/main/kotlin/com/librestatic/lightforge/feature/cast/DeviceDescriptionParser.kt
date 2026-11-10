package com.librestatic.lightforge.feature.cast

import java.io.StringReader
import java.net.URI
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource

class DeviceDescriptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class ServiceEndpoint(val serviceType: String, val controlUrl: String, val eventSubUrl: String?)

data class RendererDevice(
    val friendlyName: String,
    val udn: String,
    val manufacturer: String?,
    val modelName: String?,
    val location: String,
    val avTransport: ServiceEndpoint,
    val renderingControl: ServiceEndpoint?,
)

/** Shared hardened XML parsing: DTDs and external entities are never processed. */
internal object SecureXml {
    fun parse(xml: String): Document {
        if (DOCTYPE.containsMatchIn(xml)) throw DeviceDescriptionException("DTD/entity declarations are not allowed")
        checkDepth(xml)
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.isXIncludeAware = false
        factory.isExpandEntityReferences = false
        // Best effort: not every platform XML implementation (Android) supports each feature.
        for ((name, value) in listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
            "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
            XMLConstants.FEATURE_SECURE_PROCESSING to true,
        )) {
            runCatching { factory.setFeature(name, value) }
        }
        return try {
            val builder = factory.newDocumentBuilder()
            builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
            builder.setErrorHandler(null)
            builder.parse(InputSource(StringReader(xml)))
        } catch (e: Exception) {
            throw DeviceDescriptionException("Malformed XML", e)
        } catch (e: StackOverflowError) {
            // Android's DOM parser recurses; a hostile document must not take the process down.
            throw DeviceDescriptionException("XML nested too deeply", e)
        }
    }

    const val MAX_DEPTH = 64

    /** Cheap pre-scan: rejects documents nested deeper than [MAX_DEPTH] before the DOM parser can recurse. */
    internal fun checkDepth(xml: String, maxDepth: Int = MAX_DEPTH) {
        var depth = 0
        var i = xml.indexOf('<')
        while (i >= 0 && i < xml.length - 1) {
            when {
                xml.startsWith("<!--", i) -> i = skipTo(xml, "-->", i + 4)
                xml.startsWith("<![CDATA[", i) -> i = skipTo(xml, "]]>", i + 9)
                xml[i + 1] == '?' || xml[i + 1] == '!' -> i = skipTo(xml, ">", i + 2)
                xml[i + 1] == '/' -> {
                    depth--
                    i = skipTo(xml, ">", i + 2)
                }
                else -> {
                    val end = xml.indexOf('>', i + 1)
                    if (end < 0) return
                    if (xml[end - 1] != '/') {
                        if (++depth > maxDepth) throw DeviceDescriptionException("XML nested too deeply")
                    }
                    i = end + 1
                }
            }
            if (i < 0) return
            i = xml.indexOf('<', i)
        }
    }

    private fun skipTo(xml: String, token: String, from: Int): Int {
        val idx = xml.indexOf(token, from)
        return if (idx < 0) -1 else idx + token.length
    }

    private val DOCTYPE = Regex("<!\\s*(DOCTYPE|ENTITY)", RegexOption.IGNORE_CASE)

    fun Element.child(name: String): Element? {
        var n = firstChild
        while (n != null) {
            if (n is Element && (n.localName ?: n.nodeName) == name) return n
            n = n.nextSibling
        }
        return null
    }

    fun Element.childText(name: String): String? = child(name)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
}

object DeviceDescriptionParser {
    const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:"
    const val RENDERING_CONTROL = "urn:schemas-upnp-org:service:RenderingControl:"

    /** Parses a UPnP device description fetched from [location]; throws if there is no AVTransport service. */
    fun parse(xml: String, location: String): RendererDevice {
        val doc = SecureXml.parse(xml)
        val root = doc.documentElement ?: throw DeviceDescriptionException("Empty document")
        val urlBase = with(SecureXml) { root.childText("URLBase") }
        val base = urlBase ?: location
        val services = doc.getElementsByTagNameNS("*", "service")
        var av: ServiceEndpoint? = null
        var rc: ServiceEndpoint? = null
        var avDevice: Element? = null
        for (i in 0 until services.length) {
            val s = services.item(i) as? Element ?: continue
            with(SecureXml) {
                val type = s.childText("serviceType") ?: return@with
                val control = s.childText("controlURL") ?: return@with
                val controlUrl = resolve(base, location, control)
                if (!sameHostHttp(controlUrl, location)) {
                    throw DeviceDescriptionException("Service URL is not on the renderer's host")
                }
                val endpoint = ServiceEndpoint(
                    type,
                    controlUrl,
                    s.childText("eventSubURL")?.let { resolve(base, location, it) }?.takeIf { sameHostHttp(it, location) },
                )
                if (type.startsWith(AV_TRANSPORT) && av == null) {
                    av = endpoint
                    avDevice = s.parentNode?.parentNode as? Element
                } else if (type.startsWith(RENDERING_CONTROL) && rc == null) {
                    rc = endpoint
                }
            }
        }
        val transport = av ?: throw DeviceDescriptionException("Device has no AVTransport service")
        val device = avDevice ?: with(SecureXml) { root.child("device") }
            ?: throw DeviceDescriptionException("No device element")
        return with(SecureXml) {
            val udn = device.childText("UDN") ?: throw DeviceDescriptionException("Device has no UDN")
            RendererDevice(
                friendlyName = device.childText("friendlyName") ?: device.childText("modelName") ?: udn,
                udn = udn,
                manufacturer = device.childText("manufacturer"),
                modelName = device.childText("modelName"),
                location = location,
                avTransport = transport,
                renderingControl = rc,
            )
        }
    }

    /** True when [url] is plain http, has no credentials, and points at the same host as [location]. */
    internal fun sameHostHttp(url: String, location: String): Boolean {
        val u = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val l = runCatching { URI(location.trim()) }.getOrNull() ?: return false
        if (u.scheme?.lowercase() != "http" || l.scheme?.lowercase() != "http") return false
        if (u.rawUserInfo != null) return false
        val host = u.host ?: return false
        return host.equals(l.host, ignoreCase = true)
    }

    internal fun resolve(base: String, location: String, ref: String): String {
        val baseUri = runCatching { URI(base.trim()) }.getOrNull()
            ?: runCatching { URI(location.trim()) }.getOrNull()
            ?: return ref
        val withPath = if (baseUri.rawPath.isNullOrEmpty()) URI(baseUri.toString() + "/") else baseUri
        return runCatching { withPath.resolve(ref.trim()).toString() }.getOrDefault(ref)
    }
}
