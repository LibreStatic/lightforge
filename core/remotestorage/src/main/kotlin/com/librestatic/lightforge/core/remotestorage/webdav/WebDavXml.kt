package com.librestatic.lightforge.core.remotestorage.webdav

import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

internal data class WebDavEntry(val path: RemotePath, val item: RemoteItem)

/** Reads a multistatus answer as it arrives; the text comes from a server, so it is bounded and has no DTD. */
internal object WebDavXml {
    /** The entries are given away as they come, so this does not take memory: around 500 bytes for each file. */
    private const val MaxBytes = 512L * 1024 * 1024
    private const val Dav = "DAV:"

    fun parse(input: InputStream): List<WebDavEntry> = mutableListOf<WebDavEntry>().also { parse(input, it::add) }

    fun parse(input: InputStream, onEntry: (WebDavEntry) -> Unit) {
        val handler = Handler(onEntry)
        val reader = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.errorHandler = handler
        reader.entityResolver = handler
        // Reports a DOCTYPE before anything inside it can expand.
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        reader.parse(InputSource(Bounded(input)))
    }

    private class Handler(private val onEntry: (WebDavEntry) -> Unit) : DefaultHandler2() {
        private val text = StringBuilder()
        private var href: String? = null
        private var directory = false
        private var size = 0L
        private var modified = 0L
        private var hidden = false

        override fun startDTD(name: String?, publicId: String?, systemId: String?) =
            throw SAXException("DTD")

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            throw SAXException("Entity")

        override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?): InputSource =
            throw SAXException("Entity")

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            text.setLength(0)
            if (uri != Dav) return
            when (localName) {
                "response" -> {
                    href = null
                    directory = false
                    size = 0
                    modified = 0
                    hidden = false
                }
                "collection" -> directory = true
            }
        }

        override fun characters(chars: CharArray, start: Int, length: Int) {
            if (text.length + length <= 16 * 1024) text.append(chars, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            if (uri != Dav) return
            when (localName) {
                "href" -> if (href == null) href = text.toString().trim()
                "getcontentlength" -> size = text.toString().trim().toLongOrNull()?.coerceAtLeast(0) ?: 0
                "getlastmodified" -> modified = millis(text.toString().trim())
                // Only IIS and a few more tell; the rest leave it empty, as something they do not know.
                "ishidden" -> hidden = text.toString().trim().lowercase(Locale.ROOT) in setOf("1", "true")
                "response" -> path(href.orEmpty())?.let {
                    onEntry(WebDavEntry(it, RemoteItem(it.name, directory, size, modified, hidden = hidden)))
                }
            }
        }
    }

    /** The decoded path of an address or absolute path; null for one the app must not follow. */
    internal fun path(href: String): RemotePath? =
        runCatching {
            val raw = if (href.startsWith("/")) href.substringBefore('?') else URI(href).rawPath
            RemotePath(
                raw.split('/').filter { it.isNotEmpty() }
                    // "+" is a plain character in a path, unlike in a form.
                    .map { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") },
            )
        }.getOrNull()

    internal fun millis(value: String): Long =
        runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.US)).toInstant() }
            .recoverCatching { Instant.parse(value) }
            .getOrNull()?.toEpochMilli() ?: 0L

    private class Bounded(input: InputStream) : FilterInputStream(input) {
        private var total = 0L

        private fun count(read: Int): Int {
            if (read > 0) total += read
            if (total > MaxBytes) throw IOException("Answer too large")
            return read
        }

        override fun read(): Int = super.read().also { if (it >= 0) count(1) }

        override fun read(bytes: ByteArray, start: Int, length: Int): Int = count(super.read(bytes, start, length))
    }
}
