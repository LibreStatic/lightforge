package com.librestatic.lightforge.core.jxl

/** Recognises JPEG XL files from their first bytes; pure Kotlin, safe on any thread. */
object JxlSniffer {
    /** Bytes [isJxl] needs to see. */
    const val HEADER_BYTES = 12

    private val ISOBMFF_SIGNATURE = byteArrayOf(
        0x00, 0x00, 0x00, 0x0C, 'J'.code.toByte(), 'X'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(),
        0x0D, 0x0A, 0x87.toByte(), 0x0A,
    )

    /** True for a naked codestream (`FF 0A`) or the ISOBMFF container (`JXL ` signature box). */
    fun isJxl(header: ByteArray, length: Int = header.size): Boolean {
        val available = minOf(length, header.size)
        if (available >= 2 && header[0] == 0xFF.toByte() && header[1] == 0x0A.toByte()) return true
        if (available < ISOBMFF_SIGNATURE.size) return false
        for (i in ISOBMFF_SIGNATURE.indices) if (header[i] != ISOBMFF_SIGNATURE[i]) return false
        return true
    }

    /** MIME types and file extensions that identify JPEG XL. */
    fun isJxlMimeType(mimeType: String?): Boolean = mimeType.equals("image/jxl", ignoreCase = true)
}
