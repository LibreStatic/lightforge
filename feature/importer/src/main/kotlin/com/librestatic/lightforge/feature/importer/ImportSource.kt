package com.librestatic.lightforge.feature.importer

import java.io.InputStream

enum class SourceKind { Image, Video }

/** [handle] is opaque and only meaningful to the [ImportSource] that produced it. */
data class SourceItem(
    val name: String,
    val sizeBytes: Long,
    val dateMillis: Long,
    val mimeType: String,
    val handle: String,
    /** Where the file is inside the source, starting with "/". Null when the source does not tell. */
    val folder: String? = null,
) {
    val kind: SourceKind?
        get() = SourceMime.kindOf(mimeType)
}

interface ImportSource {
    /** Stable per device or volume, so the ledger survives re-plugging. */
    val id: String
    val label: String

    /** Only images and videos; everything else is ignored. */
    suspend fun list(): List<SourceItem>

    fun open(item: SourceItem): InputStream

    /** An encoded picture of about [sizePx]. A camera only has the small one it stored with the photo. */
    fun thumbnail(item: SourceItem, sizePx: Int): ByteArray?

    fun delete(item: SourceItem): Boolean

    /**
     * Whether the device can still be reached. Asked after something failed, to tell one bad file from a device
     * that was unplugged.
     */
    fun isConnected(): Boolean = true
}

object SourceMime {
    private val byExtension = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif",
        "webp" to "image/webp", "heic" to "image/heic", "heif" to "image/heif", "avif" to "image/avif",
        "bmp" to "image/bmp", "tif" to "image/tiff", "tiff" to "image/tiff",
        "dng" to "image/x-adobe-dng", "arw" to "image/x-sony-arw", "cr2" to "image/x-canon-cr2",
        "cr3" to "image/x-canon-cr3", "nef" to "image/x-nikon-nef", "orf" to "image/x-olympus-orf",
        "rw2" to "image/x-panasonic-rw2", "raf" to "image/x-fuji-raf", "pef" to "image/x-pentax-pef",
        "srw" to "image/x-samsung-srw",
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mov" to "video/quicktime", "3gp" to "video/3gpp",
        "mkv" to "video/x-matroska", "webm" to "video/webm", "avi" to "video/x-msvideo",
        "mts" to "video/mp2t", "m2ts" to "video/mp2t", "mpg" to "video/mpeg", "mpeg" to "video/mpeg",
    )

    fun kindOf(mime: String): SourceKind? = when {
        mime.startsWith("image/") -> SourceKind.Image
        mime.startsWith("video/") -> SourceKind.Video
        else -> null
    }

    /** Provider mime when it is media, otherwise a guess from the extension (cameras report RAW as octet-stream). */
    fun resolve(name: String, providerMime: String?): String {
        if (providerMime != null && kindOf(providerMime) != null) return providerMime
        val ext = name.substringAfterLast('.', "").lowercase()
        return byExtension[ext] ?: providerMime ?: "application/octet-stream"
    }

    fun isMedia(name: String, providerMime: String?): Boolean = kindOf(resolve(name, providerMime)) != null
}

/** Folder-safe device label: no separators or "..", blank becomes "Camera". */
fun sanitizeDeviceLabel(label: String?): String {
    val cleaned = (label ?: "")
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
        .replace("..", " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('.')
        .trim()
        .take(64)
        .trim()
    return cleaned.ifBlank { "Camera" }
}
