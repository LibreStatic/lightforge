package com.librestatic.lightforge.core.model

import java.io.File
import java.util.Locale

/** What the ending of a name says that a file is. */
object MediaEndings {
    /** Only used inside the app: Android and the web have one name for every WebP. */
    const val AnimatedWebp = "image/webp;animated=1"

    private val images =
        mapOf(
            "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "jpe" to "image/jpeg", "png" to "image/png",
            "webp" to "image/webp", "gif" to "image/gif", "heic" to "image/heic", "heif" to "image/heif",
            "avif" to "image/avif", "bmp" to "image/bmp", "jxl" to "image/jxl",
            "tif" to "image/tiff", "tiff" to "image/tiff", "dng" to "image/x-adobe-dng",
            "cr2" to "image/x-canon-cr2", "cr3" to "image/x-canon-cr3", "nef" to "image/x-nikon-nef",
            "arw" to "image/x-sony-arw", "orf" to "image/x-olympus-orf", "rw2" to "image/x-panasonic-rw2",
            "raf" to "image/x-fuji-raf", "pef" to "image/x-pentax-pef", "srw" to "image/x-samsung-srw",
        )
    private val videos =
        mapOf(
            "mp4" to "video/mp4", "m4v" to "video/mp4", "mov" to "video/quicktime", "mkv" to "video/x-matroska",
            "webm" to "video/webm", "3gp" to "video/3gpp", "3g2" to "video/3gpp2", "ts" to "video/mp2t",
            "mts" to "video/mp2t", "m2ts" to "video/mp2t", "avi" to "video/x-msvideo", "mpg" to "video/mpeg",
            "mpeg" to "video/mpeg",
        )
    private val sounds =
        mapOf(
            "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "m4b" to "audio/mp4", "m4r" to "audio/mp4", "aac" to "audio/aac",
            "ogg" to "audio/ogg", "oga" to "audio/ogg", "opus" to "audio/ogg", "flac" to "audio/flac", "wav" to "audio/x-wav",
            "mka" to "audio/x-matroska", "weba" to "audio/webm", "amr" to "audio/amr", "3ga" to "audio/3gpp",
        )

    private fun extension(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    /** Null when the name does not end like a photo. */
    fun image(name: String): String? = images[extension(name)]

    /** Null when the name does not end like a video. */
    fun video(name: String): String? = videos[extension(name)]

    /** Null when the name does not end like a photo or a video. */
    fun media(name: String): String? = extension(name).let { images[it] ?: videos[it] }

    /** Null when the name does not end like audio. */
    fun audio(name: String): String? = sounds[extension(name)]

    /** Formats straight from the sensor of a camera. */
    fun isRaw(mimeType: String): Boolean = mimeType.startsWith("image/x-")
}

/** Recognizes photos and videos by how their files begin. */
object MediaHeader {
    const val Bytes = 4096

    /** Whether [file], named [name], begins as a video does. */
    fun saysVideo(file: File, name: String): Boolean {
        val head = ByteArray(Bytes)
        val read = file.inputStream().use { it.read(head) }
        return read > 0 && mimeType(head.copyOf(read), name)?.startsWith("video/") == true
    }

    /**
     * Null when the file is certainly something else, or when neither its contents nor its name look like a
     * photo or a video. A file that only its name vouches for stays: showing one too many is better than
     * hiding a photo.
     */
    fun mimeType(head: ByteArray, name: String): String? {
        val named = MediaEndings.media(name)
        val sound = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in SoundEndings
        val found = photo(head, named) ?: video(head, sound)
        return when {
            // The name is more exact between variants of the same format.
            found != null && named != null && Families.any { found in it && named in it } -> named
            found != null -> found
            isSomethingElse(head) || sound -> null
            else -> named
        }
    }

    /**
     * The type of a file that [mimeType] says is neither a photo nor a video, or null when it is not audio either. The
     * containers that audio shares with videos count only when the name says so.
     */
    fun sound(head: ByteArray, name: String): String? {
        val named = MediaEndings.audio(name)
        val found =
            when {
                head.has(0, "ID3") -> "audio/mpeg"
                head.has(0, "fLaC") -> "audio/flac"
                head.has(0, "OggS") -> "audio/ogg"
                head.has(0, "RIFF") && head.has(8, "WAVE") -> "audio/x-wav"
                head.has(0, "#!AMR") -> "audio/amr"
                head.has(4, "ftypM4A") || head.has(4, "ftypM4B") -> "audio/mp4"
                else -> null
            }
        return when {
            // Tags for songs are also put before other formats, and then the name is more exact.
            found == "audio/mpeg" && named != null -> named
            found != null -> found
            isSomethingElse(head) -> null
            else -> named
        }
    }

    private fun photo(head: ByteArray, named: String?): String? =
        when {
            head.starts(0xFF, 0xD8, 0xFF) -> "image/jpeg"
            head.starts(0x89, 'P'.code, 'N'.code, 'G'.code) -> "image/png"
            head.has(0, "GIF8") -> "image/gif"
            head.has(0, "RIFF") && head.has(8, "WEBP") ->
                // The second bit of the extended header says that it moves.
                if (head.has(12, "VP8X") && head.size > 20 && head[20].toInt() and 2 != 0) MediaEndings.AnimatedWebp
                else "image/webp"
            head.starts(0xFF, 0x0A) || head.starts(0, 0, 0, 12, 'J'.code, 'X'.code, 'L'.code, ' '.code) -> "image/jxl"
            head.has(0, "BM") && head.size > 18 && head.number(6, 4, little = true) == 0L &&
                head.number(14, 4, little = true) in BitmapHeaders -> "image/bmp"
            head.has(0, "FUJIFILMCCD-RAW") -> "image/x-fuji-raf"
            head.has(0, "IIRO") || head.has(0, "IIRS") || head.has(0, "MMOR") -> "image/x-olympus-orf"
            head.starts('I'.code, 'I'.code, 0x55, 0) -> "image/x-panasonic-rw2"
            head.starts('I'.code, 'I'.code, 42, 0) || head.starts('M'.code, 'M'.code, 0, 42) -> tiff(head, named)
            else -> null
        }

    /** Most cameras keep their raw photos in this one container. */
    private fun tiff(head: ByteArray, named: String?): String {
        if (head.has(8, "CR")) return "image/x-canon-cr2"
        val little = head[0].toInt() == 'I'.code
        val start = head.number(4, 4, little).toInt()
        val entries = if (start in 8..head.size - 2) head.number(start, 2, little).toInt() else 0
        var maker: String? = null
        for (index in 0 until entries) {
            val entry = start + 2 + index * 12
            if (entry + 12 > head.size) break
            when (head.number(entry, 2, little)) {
                DngVersionTag -> return "image/x-adobe-dng"
                MakerTag -> {
                    val at = head.number(entry + 8, 4, little).toInt()
                    if (at in 0..head.size - 5) maker = String(head, at, 5, Charsets.ISO_8859_1).uppercase(Locale.ROOT)
                }
            }
        }
        if (named != null && (MediaEndings.isRaw(named) || named == "image/tiff")) return named
        return when (maker) {
            "NIKON" -> "image/x-nikon-nef"
            "SONY\u0000", "SONY " -> "image/x-sony-arw"
            "PENTA", "RICOH" -> "image/x-pentax-pef"
            "SAMSU" -> "image/x-samsung-srw"
            else -> "image/tiff"
        }
    }

    private fun video(head: ByteArray, sound: Boolean): String? =
        when {
            head.has(4, "ftyp") -> container(head, sound)
            head.has(4, "moov") || head.has(4, "mdat") || head.has(4, "wide") || head.has(4, "pnot") ->
                if (sound) null else "video/quicktime"
            head.starts(0x1A, 0x45, 0xDF, 0xA3) ->
                when {
                    sound -> null
                    head.find("webm", 64) -> "video/webm"
                    else -> "video/x-matroska"
                }
            head.has(0, "RIFF") && head.has(8, "AVI ") -> "video/x-msvideo"
            head.starts(0, 0, 1, 0xBA) || head.starts(0, 0, 1, 0xB3) -> "video/mpeg"
            head.repeats(0x47, 0, 188) || head.repeats(0x47, 4, 192) -> "video/mp2t"
            head.starts(0x30, 0x26, 0xB2, 0x75, 0x8E, 0x66, 0xCF, 0x11) -> if (sound) null else "video/x-ms-wmv"
            head.has(0, "FLV\u0001") -> "video/x-flv"
            head.has(0, "OggS") && head.find("theora", 64) -> "video/ogg"
            else -> null
        }

    /** Photos and videos share this container; the brands at its start say which one it is. */
    private fun container(head: ByteArray, sound: Boolean): String? {
        val end = minOf(head.number(0, 4, little = false).toInt(), head.size)
        val brands =
            (listOf(8) + (16..end - 4 step 4)).filter { it + 4 <= head.size }.map { String(head, it, 4, Charsets.ISO_8859_1) }
        val main = brands.firstOrNull() ?: return null
        return when {
            main == "crx " -> "image/x-canon-cr3"
            main in PhotoBrands || (main == "mif1" || main == "msf1" || main == "miaf") ->
                when {
                    brands.any { it == "avif" || it == "avis" } -> "image/avif"
                    brands.any { it in HeicBrands } -> "image/heic"
                    else -> "image/heif"
                }
            sound || main.startsWith("M4A") || main.startsWith("M4B") || main.startsWith("M4P") -> null
            main == "qt  " -> "video/quicktime"
            main.startsWith("3g2") -> "video/3gpp2"
            main.startsWith("3g") -> "video/3gpp"
            else -> "video/mp4"
        }
    }

    /** Documents, archives and plain text, whatever their name says. */
    private fun isSomethingElse(head: ByteArray): Boolean =
        head.has(0, "%PDF") || head.starts('P'.code, 'K'.code, 3, 4) || head.starts(0x1F, 0x8B) || head.has(0, "7z\u00BC\u00AF") ||
            (head.isNotEmpty() && head.none { it in 0..8 || it in 14..26 || it in 28..31 || it.toInt() == 127 })

    private fun ByteArray.has(at: Int, text: String) =
        size >= at + text.length && text.indices.all { this[at + it] == text[it].code.toByte() }

    private fun ByteArray.starts(vararg bytes: Int) =
        size >= bytes.size && bytes.indices.all { this[it] == bytes[it].toByte() }

    private fun ByteArray.find(text: String, within: Int) = (0..minOf(within, size - text.length)).any { has(it, text) }

    private fun ByteArray.repeats(value: Int, start: Int, step: Int) =
        size > start + step * 2 && (0..2).all { this[start + step * it] == value.toByte() }

    private fun ByteArray.number(at: Int, length: Int, little: Boolean): Long {
        if (at < 0 || at + length > size) return -1
        var value = 0L
        for (index in 0 until length) {
            value = value shl 8 or (this[at + if (little) length - 1 - index else index].toLong() and 0xFF)
        }
        return value
    }

    private val SoundEndings =
        setOf("mp3", "m4a", "m4b", "m4p", "m4r", "aac", "mka", "weba", "oga", "ogg", "opus", "wma", "flac", "wav", "aif", "aiff")
    private val HeicBrands = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "hevm", "hevs")
    private val PhotoBrands = HeicBrands + setOf("avif", "avis")
    private val BitmapHeaders = setOf(12L, 40L, 52L, 56L, 64L, 108L, 124L)
    private val Families =
        listOf(
            setOf("image/heic", "image/heif"),
            setOf("video/mp4", "video/quicktime", "video/3gpp", "video/3gpp2"),
            setOf("video/x-matroska", "video/webm"),
        )
    private const val DngVersionTag = 0xC612L
    private const val MakerTag = 0x010FL
}
