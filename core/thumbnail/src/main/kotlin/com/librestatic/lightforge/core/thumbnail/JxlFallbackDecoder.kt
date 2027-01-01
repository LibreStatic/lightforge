package com.librestatic.lightforge.core.thumbnail

import com.librestatic.lightforge.core.mediastore.libraryType
import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.util.Size
import com.librestatic.lightforge.core.jxl.JxlAnimatedDrawable
import com.librestatic.lightforge.core.jxl.JxlDecoder
import com.librestatic.lightforge.core.jxl.JxlSniffer
import java.io.FileInputStream
import java.io.IOException

/**
 * Decodes JPEG XL stills through libjxl for the platforms whose MediaProvider and
 * BitmapFactory do not know the format. The result is sRGB with the codestream orientation
 * already applied, so EXIF orientation must not be applied again.
 */
internal class JxlFallbackDecoder(
    private val resolver: ContentResolver,
    private val diskCache: ThumbnailDiskCache? = null,
) {
    /** Cheap mime/magic-number sniff; never throws. */
    fun isJxl(uri: Uri): Boolean {
        val mime = try {
            resolver.libraryType(uri)
        } catch (_: RuntimeException) {
            null
        }
        if (JxlSniffer.isJxlMimeType(mime)) return true
        return try {
            resolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                val header = ByteArray(JxlSniffer.HEADER_BYTES)
                val read = FileInputStream(descriptor.fileDescriptor).read(header)
                read > 0 && JxlSniffer.isJxl(header, read)
            } ?: false
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    @Throws(IOException::class)
    fun decodeThumbnail(uri: Uri, size: Size, signal: CancellationSignal?): Bitmap {
        signal?.let { if (it.isCanceled) throw OperationCanceledException() }
        val cacheKey = diskCache?.keyFor(resolver, uri, size.width, size.height)
        if (diskCache != null && cacheKey != null) diskCache.get(cacheKey)?.let { return it }
        val bitmap = decode(uri, size.width, size.height)
        if (diskCache != null && cacheKey != null) diskCache.put(cacheKey, bitmap)
        return bitmap
    }

    @Throws(IOException::class)
    fun decodePrimary(uri: Uri, targetWidth: Int, targetHeight: Int): Bitmap =
        decode(uri, targetWidth, targetHeight)

    /**
     * The viewer's variant: an opaque PQ/HLG Rec.2100 file of at most 8 MP comes back as an
     * untouched full-size RGBA_F16 HDR bitmap (Skia scales it when drawing); everything else takes [decodePrimary], tone-mapped to sRGB.
     */
    @Throws(IOException::class)
    fun decodeViewerPrimary(uri: Uri, targetWidth: Int, targetHeight: Int): Bitmap {
        return guarded {
            val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("Cannot open $uri")
            descriptor.use {
                // Mapped once; the header decides between the HDR and the tone-mapped path.
                val buffer = JxlDecoder.readFile(it.fileDescriptor)
                JxlDecoder.decodeHdrToBitmap(buffer)
                    ?: JxlDecoder.decodeToBitmap(buffer, targetWidth, targetHeight)
            }
        }
    }

    /** The animation drawable for an animated JPEG XL; null for stills, other formats or any failure. */
    fun animatedDrawable(uri: Uri, targetWidth: Int, targetHeight: Int): Drawable? {
        val mime = try {
            resolver.libraryType(uri)
        } catch (_: RuntimeException) {
            null
        }
        // Only candidates by type; unknown types are sniffed so extension-less files still work.
        if (!JxlSniffer.isJxlMimeType(mime) && !(mime.isNullOrEmpty() || mime == "application/octet-stream")) return null
        if (!JxlSniffer.isJxlMimeType(mime) && !isJxl(uri)) return null
        return try {
            resolver.openFileDescriptor(uri, "r")?.use {
                JxlAnimatedDrawable.createIfAnimated(it.fileDescriptor, targetWidth, targetHeight)
            }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** Out-of-memory while decoding means "cannot decode this one", not a crash. */
    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: OutOfMemoryError) {
        throw IOException("Out of memory decoding JPEG XL", e)
    }

    private fun decode(uri: Uri, maxWidth: Int, maxHeight: Int): Bitmap {
        val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("Cannot open $uri")
        return guarded { descriptor.use { JxlDecoder.decodeToBitmap(it.fileDescriptor, maxWidth, maxHeight) } }
    }
}
