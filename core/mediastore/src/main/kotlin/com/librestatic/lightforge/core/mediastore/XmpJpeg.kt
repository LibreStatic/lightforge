package com.librestatic.lightforge.core.mediastore

import java.io.ByteArrayOutputStream

/** Tags, rating and caption as they are embedded in a JPEG's XMP packet. [rating] 0 means "no rating". */
data class XmpAnnotations(val rating: Int, val tags: List<String>, val description: String) {
    init {
        require(rating in 0..5) { "Rating must be 0..5" }
    }
}

/** Why a JPEG could not be edited. The file is never touched in any of these cases. */
enum class XmpRefusal {
    /** Not a JPEG (or the bytes do not start with the JPEG signature). */
    NotJpeg,

    /** The file carries ExtendedXMP segments (an XMP that spans several APP1 segments); merging is not supported. */
    ExtendedXmp,

    /** The merged packet would not fit one APP1 segment (65 502 bytes of XMP). */
    PacketTooLarge,

    /** Truncated or inconsistent JPEG segments, several standard XMP segments, or an XMP packet that is not an RDF document. */
    Malformed,

    /** Beyond the size the in-memory edit accepts. */
    FileTooLarge,
}

sealed interface XmpEmbedResult {
    /** [previousPacket] is the XMP packet the file held before (null: it had none), enough to put it back. */
    data class Embedded(val bytes: ByteArray, val previousPacket: ByteArray?) : XmpEmbedResult

    data class Refused(val reason: XmpRefusal) : XmpEmbedResult
}

/**
 * Pure editor of the XMP APP1 segment of a JPEG: sets xmp:Rating, dc:subject (tags) and dc:description
 * (caption), merging into the existing packet when there is one (every other property is kept byte for
 * byte) and creating a new APP1 segment otherwise. Image data is copied verbatim.
 *
 * The existing packet is never re-serialised: the old values of the three properties are cut out (as
 * attributes or as child elements) and one extra rdf:Description carrying the new values is added before
 * the closing rdf:RDF, which is equivalent RDF and sidesteps any XML round-trip differences.
 */
object XmpJpeg {
    const val MaximumFileBytes = 64 * 1024 * 1024
    private const val MaximumPacketBytes = 65_535 - 2 - 29
    private const val NsXmp = "http://ns.adobe.com/xap/1.0/"
    private const val NsDc = "http://purl.org/dc/elements/1.1/"
    private const val NsRdf = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
    private val xmpSignature = (NsXmp + "\u0000").toByteArray(Charsets.ISO_8859_1)
    private val extensionSignature = "http://ns.adobe.com/xmp/extension/\u0000".toByteArray(Charsets.ISO_8859_1)

    /** True when [bytes] start with the JPEG SOI marker. */
    fun isJpeg(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()

    /** The annotations the file's XMP carries, or null when it has no (readable) standard XMP packet. */
    fun read(jpeg: ByteArray): XmpAnnotations? {
        val layout = (scan(jpeg) as? Scan.Ok)?.layout ?: return null
        val packet = layout.packet ?: return null
        return parseAnnotations(String(packet, Charsets.UTF_8))
    }

    /** The raw standard XMP packet of [jpeg], or null when there is none (or the file is not editable). */
    fun packetOf(jpeg: ByteArray): ByteArray? = (scan(jpeg) as? Scan.Ok)?.layout?.packet

    /** Embeds [annotations] into [jpeg]. */
    fun embed(jpeg: ByteArray, annotations: XmpAnnotations): XmpEmbedResult {
        val layout = when (val scanned = scan(jpeg)) {
            is Scan.Refused -> return XmpEmbedResult.Refused(scanned.reason)
            is Scan.Ok -> scanned.layout
        }
        val previous = layout.packet
        val packet = if (previous == null) {
            newPacket(annotations)
        } else {
            mergePacket(String(previous, Charsets.UTF_8), annotations)
                ?: return XmpEmbedResult.Refused(XmpRefusal.Malformed)
        }
        val bytes = packet.toByteArray(Charsets.UTF_8)
        if (bytes.size > MaximumPacketBytes) return XmpEmbedResult.Refused(XmpRefusal.PacketTooLarge)
        return XmpEmbedResult.Embedded(splice(jpeg, layout, bytes), previous)
    }

    /**
     * Puts [packet] (as returned in [XmpEmbedResult.Embedded.previousPacket]) back: replaces the XMP
     * segment, or removes it when [packet] is null.
     */
    fun withPacket(jpeg: ByteArray, packet: ByteArray?): XmpEmbedResult {
        val layout = when (val scanned = scan(jpeg)) {
            is Scan.Refused -> return XmpEmbedResult.Refused(scanned.reason)
            is Scan.Ok -> scanned.layout
        }
        if (packet != null && packet.size > MaximumPacketBytes) return XmpEmbedResult.Refused(XmpRefusal.PacketTooLarge)
        return XmpEmbedResult.Embedded(splice(jpeg, layout, packet), layout.packet)
    }

    // ---- JPEG segments ------------------------------------------------------------------------------

    private class Layout(
        /** Byte range of the existing standard XMP APP1 segment including its marker, or null. */
        val xmpStart: Int,
        val xmpEnd: Int,
        val packet: ByteArray?,
        /** Where a new APP1 goes: after the leading APP0/APP1 run. */
        val insertAt: Int,
    )

    private sealed interface Scan {
        class Ok(val layout: Layout) : Scan
        class Refused(val reason: XmpRefusal) : Scan
    }

    private fun scan(jpeg: ByteArray): Scan {
        if (jpeg.size > MaximumFileBytes) return Scan.Refused(XmpRefusal.FileTooLarge)
        if (!isJpeg(jpeg)) return Scan.Refused(XmpRefusal.NotJpeg)
        var pos = 2
        var insertAt = 2
        var leading = true
        var xmpStart = -1
        var xmpEnd = -1
        var packet: ByteArray? = null
        while (true) {
            // Skip fill bytes between segments.
            if (pos >= jpeg.size) return Scan.Refused(XmpRefusal.Malformed)
            if (jpeg[pos] != 0xFF.toByte()) return Scan.Refused(XmpRefusal.Malformed)
            while (pos < jpeg.size && jpeg[pos] == 0xFF.toByte()) pos++
            if (pos >= jpeg.size) return Scan.Refused(XmpRefusal.Malformed)
            val marker = jpeg[pos].toInt() and 0xFF
            val segmentStart = pos - 1
            pos++
            // Entropy-coded data starts at SOS and the end of the image is EOI: no more metadata segments.
            if (marker == 0xDA || marker == 0xD9) break
            // Standalone markers carry no length.
            if (marker == 0x01 || marker in 0xD0..0xD7) { leading = false; continue }
            if (pos + 2 > jpeg.size) return Scan.Refused(XmpRefusal.Malformed)
            val length = ((jpeg[pos].toInt() and 0xFF) shl 8) or (jpeg[pos + 1].toInt() and 0xFF)
            if (length < 2 || pos + length > jpeg.size) return Scan.Refused(XmpRefusal.Malformed)
            val dataStart = pos + 2
            val dataEnd = pos + length
            if (marker == 0xE1 && startsWith(jpeg, dataStart, dataEnd, extensionSignature)) {
                return Scan.Refused(XmpRefusal.ExtendedXmp)
            }
            if (marker == 0xE1 && startsWith(jpeg, dataStart, dataEnd, xmpSignature)) {
                if (xmpStart >= 0) return Scan.Refused(XmpRefusal.Malformed)
                xmpStart = segmentStart
                xmpEnd = dataEnd
                packet = jpeg.copyOfRange(dataStart + xmpSignature.size, dataEnd)
            }
            if (leading && (marker == 0xE0 || marker == 0xE1)) insertAt = dataEnd else leading = false
            pos = dataEnd
        }
        return Scan.Ok(Layout(xmpStart, xmpEnd, packet, insertAt))
    }

    private fun startsWith(bytes: ByteArray, from: Int, to: Int, prefix: ByteArray): Boolean {
        if (to - from < prefix.size) return false
        for (i in prefix.indices) if (bytes[from + i] != prefix[i]) return false
        return true
    }

    private fun splice(jpeg: ByteArray, layout: Layout, packet: ByteArray?): ByteArray {
        val out = ByteArrayOutputStream(jpeg.size + (packet?.size ?: 0) + 64)
        val segment = packet?.let { app1(it) }
        if (layout.packet != null) {
            out.write(jpeg, 0, layout.xmpStart)
            segment?.let(out::write)
            out.write(jpeg, layout.xmpEnd, jpeg.size - layout.xmpEnd)
        } else {
            out.write(jpeg, 0, layout.insertAt)
            segment?.let(out::write)
            out.write(jpeg, layout.insertAt, jpeg.size - layout.insertAt)
        }
        return out.toByteArray()
    }

    private fun app1(packet: ByteArray): ByteArray {
        val length = 2 + xmpSignature.size + packet.size
        val out = ByteArrayOutputStream(length + 2)
        out.write(0xFF)
        out.write(0xE1)
        out.write(length shr 8)
        out.write(length and 0xFF)
        out.write(xmpSignature)
        out.write(packet)
        return out.toByteArray()
    }

    // ---- XMP packet ---------------------------------------------------------------------------------

    private fun newPacket(a: XmpAnnotations): String = buildString {
        append("<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n")
        append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n")
        append("<rdf:RDF xmlns:rdf=\"$NsRdf\">\n")
        append(descriptionBlock(a, ""))
        append("</rdf:RDF>\n</x:xmpmeta>\n")
        append("<?xpacket end=\"w\"?>")
    }

    private fun descriptionBlock(a: XmpAnnotations, about: String): String = buildString {
        append("<rdf:Description rdf:about=\"").append(about).append("\" xmlns:xmp=\"$NsXmp\" xmlns:dc=\"$NsDc\"")
        append(" xmlns:rdf=\"$NsRdf\">\n")
        if (a.rating > 0) append("<xmp:Rating>").append(a.rating).append("</xmp:Rating>\n")
        val tags = a.tags.map(::xmlText).filter { it.isNotEmpty() }
        if (tags.isNotEmpty()) {
            append("<dc:subject><rdf:Bag>")
            tags.forEach { append("<rdf:li>").append(it).append("</rdf:li>") }
            append("</rdf:Bag></dc:subject>\n")
        }
        val description = xmlText(a.description)
        if (description.isNotEmpty()) {
            append("<dc:description><rdf:Alt><rdf:li xml:lang=\"x-default\">").append(description)
            append("</rdf:li></rdf:Alt></dc:description>\n")
        }
        append("</rdf:Description>\n")
    }

    /** Escapes [value] and drops characters XML 1.0 cannot carry. */
    private fun xmlText(value: String): String = buildString {
        var i = 0
        while (i < value.length) {
            val cp = value.codePointAt(i)
            i += Character.charCount(cp)
            val valid = cp == 0x9 || cp == 0xA || cp == 0xD || cp in 0x20..0xD7FF || cp in 0xE000..0xFFFD || cp in 0x10000..0x10FFFF
            if (!valid) continue
            when (cp) {
                '&'.code -> append("&amp;")
                '<'.code -> append("&lt;")
                '>'.code -> append("&gt;")
                '"'.code -> append("&quot;")
                else -> appendCodePoint(cp)
            }
        }
    }.trim()

    /** The packet text with [a] merged in, or null when it is not an RDF document this editor understands. */
    private fun mergePacket(packet: String, a: XmpAnnotations): String? {
        val close = Regex("</[A-Za-z_][\\w.-]*:RDF\\s*>").find(packet) ?: return null
        val rdfOpen = Regex("<([A-Za-z_][\\w.-]*):RDF\\b").find(packet) ?: return null
        if (rdfOpen.range.first > close.range.first) return null
        if (rdfOpen.groupValues[1] != close.value.removePrefix("</").substringBefore(':')) return null
        val prefixes = Prefixes(packet)
        val cleaned = removeProperties(packet, prefixes)
        val closeAgain = Regex("</[A-Za-z_][\\w.-]*:RDF\\s*>").find(cleaned) ?: return null
        val about = Regex("[A-Za-z_][\\w.-]*:about\\s*=\\s*(\"([^\"]*)\"|'([^']*)')").find(cleaned)
            ?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }.orEmpty()
        // The new block always declares its own prefixes, whatever the rest of the packet uses.
        val block = descriptionBlock(a, about)
        if (block.isEmptyDescription()) return cleaned
        return cleaned.substring(0, closeAgain.range.first) + block + cleaned.substring(closeAgain.range.first)
    }

    private fun String.isEmptyDescription() = !contains("<xmp:") && !contains("<dc:")

    private class Prefixes(packet: String) {
        val xmp = prefixesFor(packet, NsXmp, "xmp")
        val dc = prefixesFor(packet, NsDc, "dc")

        private fun prefixesFor(packet: String, namespace: String, default: String): Set<String> {
            val found = Regex("xmlns:([A-Za-z_][\\w.-]*)\\s*=\\s*[\"']${Regex.escape(namespace)}[\"']")
                .findAll(packet).map { it.groupValues[1] }.toMutableSet()
            found += default
            return found
        }
    }

    /** Cuts xmp:Rating, dc:subject and dc:description out of every rdf:Description, in attribute and element form. */
    private fun removeProperties(packet: String, prefixes: Prefixes): String {
        var text = packet
        fun remove(prefix: String, local: String) {
            val name = Regex.escape("$prefix:$local")
            text = text.replace(Regex("\\s+$name\\s*=\\s*(\"[^\"]*\"|'[^']*')"), "")
            text = text.replace(Regex("<$name(\\s[^>]*)?/>"), "")
            text = text.replace(Regex("<$name(\\s[^>]*)?>[\\s\\S]*?</$name\\s*>"), "")
        }
        prefixes.xmp.forEach { remove(it, "Rating") }
        prefixes.dc.forEach { remove(it, "subject"); remove(it, "description") }
        return text
    }

    private fun parseAnnotations(packet: String): XmpAnnotations? {
        val prefixes = Prefixes(packet)
        var rating = 0
        var found = false
        for (p in prefixes.xmp) {
            val name = Regex.escape("$p:Rating")
            val attr = Regex("\\s$name\\s*=\\s*[\"']\\s*(-?\\d+)").find(packet)?.groupValues?.get(1)
            val element = Regex("<$name[^>]*>\\s*(-?\\d+)").find(packet)?.groupValues?.get(1)
            val value = (attr ?: element)?.toIntOrNull() ?: continue
            rating = value.coerceIn(0, 5)
            found = true
        }
        val tags = mutableListOf<String>()
        var description = ""
        for (p in prefixes.dc) {
            val subject = Regex("<${Regex.escape("$p:subject")}[^>]*>([\\s\\S]*?)</${Regex.escape("$p:subject")}\\s*>").find(packet)
            if (subject != null) {
                found = true
                Regex("<[\\w.-]+:li[^>]*>([\\s\\S]*?)</[\\w.-]+:li\\s*>").findAll(subject.groupValues[1])
                    .forEach { tags += unescape(it.groupValues[1]) }
            }
            val caption = Regex("<${Regex.escape("$p:description")}[^>]*>([\\s\\S]*?)</${Regex.escape("$p:description")}\\s*>").find(packet)
            if (caption != null) {
                found = true
                val li = Regex("<[\\w.-]+:li[^>]*>([\\s\\S]*?)</[\\w.-]+:li\\s*>").find(caption.groupValues[1])
                description = unescape(li?.groupValues?.get(1) ?: caption.groupValues[1])
            }
        }
        return if (found) XmpAnnotations(rating, tags, description) else null
    }

    private fun unescape(value: String): String = value
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
