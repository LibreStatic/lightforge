package com.librestatic.lightforge.feature.cast

import java.io.StringReader
import java.net.URI
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource

class DescriptorException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Everything a renderer sends is checked here before jUPnP's XML binders see it: jUPnP configures its parsers
 * for compatibility, not hardening, so DTDs/entities and absurd nesting are refused up front and a device
 * description may never point its service URLs at another host than the one it was fetched from.
 */
internal object DescriptorGuard {
    const val MAX_DEPTH = 64

    /** Cheap checks for any XML body: no DOCTYPE/ENTITY declarations and nesting of at most [maxDepth]. */
    fun checkXml(xml: String, maxDepth: Int = MAX_DEPTH) {
        if (DOCTYPE.containsMatchIn(xml)) throw DescriptorException("DTD/entity declarations are not allowed")
        checkDepth(xml, maxDepth)
    }

    /**
     * Inspects a response body fetched from [requestUrl]. XML bodies must pass [checkXml]; a device description
     * (`<root>`) must also keep every service and base URL on the host it came from, over plain http.
     */
    fun inspect(body: String, requestUrl: String) {
        val text = body.removePrefix(BOM)
        val first = text.indexOf('<')
        // Not markup at all: nothing here reaches an XML parser.
        if (first < 0) return
        // jUPnP's recovering binder skips leading garbage to find "<?xml"; so the whole body is checked, and
        // anything before the first tag other than whitespace (one BOM aside) is refused outright.
        if (text.substring(0, first).any { it != ' ' && it != '\t' && it != '\r' && it != '\n' }) {
            throw DescriptorException("Unexpected data before the XML")
        }
        checkXml(text)
        val doc = parse(text)
        val root = doc.documentElement ?: return
        if ((root.localName ?: root.nodeName) != "root") return
        val urlBase = root.childText("URLBase")
        if (urlBase != null && !sameHostHttp(urlBase, requestUrl)) {
            throw DescriptorException("URLBase is not on the renderer's host")
        }
        val base = urlBase ?: requestUrl
        val services = doc.getElementsByTagNameNS("*", "service")
        for (i in 0 until services.length) {
            val service = services.item(i) as? Element ?: continue
            for (tag in URL_TAGS) {
                val ref = service.childText(tag) ?: continue
                if (!sameHostHttp(resolve(base, requestUrl, ref), requestUrl)) {
                    throw DescriptorException("Service URL is not on the renderer's host")
                }
            }
        }
    }

    /** Hardened DOM parse: DTDs and external entities are never processed. */
    fun parse(xml: String): Document {
        checkXml(xml)
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // Android's factory throws UnsupportedOperationException for any XInclude setting, even turning it off.
        runCatching { factory.isXIncludeAware = false }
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
            throw DescriptorException("Malformed XML", e)
        } catch (e: StackOverflowError) {
            // Android's DOM parser recurses; a hostile document must not take the process down.
            throw DescriptorException("XML nested too deeply", e)
        }
    }

    /**
     * Cheap pre-scan: rejects documents nested deeper than [maxDepth] before any parser can recurse. Quoted
     * attribute values are skipped (a `>` or `/>` inside one does not end a tag), closing tags never push the
     * depth below zero, and any unterminated construct is refused instead of silently ending the scan.
     */
    internal fun checkDepth(xml: String, maxDepth: Int = MAX_DEPTH) {
        var depth = 0
        var i = xml.indexOf('<')
        while (i >= 0) {
            if (i >= xml.length - 1) throw DescriptorException("Truncated XML")
            when {
                xml.startsWith("<!--", i) -> i = skipTo(xml, "-->", i + 4)
                xml.startsWith("<![CDATA[", i) -> i = skipTo(xml, "]]>", i + 9)
                xml[i + 1] == '?' -> i = skipTo(xml, "?>", i + 2)
                xml[i + 1] == '!' -> i = skipTo(xml, ">", i + 2)
                xml[i + 1] == '/' -> {
                    depth = maxOf(0, depth - 1)
                    i = skipTo(xml, ">", i + 2)
                }
                else -> {
                    val end = tagEnd(xml, i + 1)
                    if (end < 0) throw DescriptorException("Unterminated tag")
                    if (xml[end - 1] != '/' && ++depth > maxDepth) throw DescriptorException("XML nested too deeply")
                    i = end + 1
                }
            }
            i = xml.indexOf('<', i)
        }
    }

    /** Index of the `>` that ends the tag whose body starts at [from], ignoring any inside quoted values; -1 if none. */
    private fun tagEnd(xml: String, from: Int): Int {
        var quote = NO_QUOTE
        for (i in from until xml.length) {
            val c = xml[i]
            when {
                quote != NO_QUOTE -> if (c == quote) quote = NO_QUOTE
                c == '"' || c == '\'' -> quote = c
                c == '>' -> return i
            }
        }
        return -1
    }

    /** True when [url] is plain http, has no credentials, and points at the same host as [location]. */
    fun sameHostHttp(url: String, location: String): Boolean {
        val u = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val l = runCatching { URI(location.trim()) }.getOrNull() ?: return false
        if (u.scheme?.lowercase() != "http" || l.scheme?.lowercase() != "http") return false
        if (u.rawUserInfo != null) return false
        val host = u.host ?: return false
        return host.equals(l.host, ignoreCase = true)
    }

    fun resolve(base: String, location: String, ref: String): String {
        val baseUri = runCatching { URI(base.trim()) }.getOrNull()
            ?: runCatching { URI(location.trim()) }.getOrNull()
            ?: return ref
        val withPath = if (baseUri.rawPath.isNullOrEmpty()) URI(baseUri.toString() + "/") else baseUri
        return runCatching { withPath.resolve(ref.trim()).toString() }.getOrDefault(ref)
    }

    private fun skipTo(xml: String, token: String, from: Int): Int {
        val idx = xml.indexOf(token, from)
        if (idx < 0) throw DescriptorException("Unterminated XML construct")
        return idx + token.length
    }

    private fun Element.childText(name: String): String? {
        var n = firstChild
        while (n != null) {
            if (n is Element && (n.localName ?: n.nodeName) == name) return n.textContent?.trim()?.takeIf { it.isNotEmpty() }
            n = n.nextSibling
        }
        return null
    }

    private const val BOM = "\uFEFF"
    private const val NO_QUOTE = '\u0000'
    private val DOCTYPE = Regex("<!\\s*(DOCTYPE|ENTITY)", RegexOption.IGNORE_CASE)
    private val URL_TAGS = listOf("SCPDURL", "controlURL", "eventSubURL")
}
