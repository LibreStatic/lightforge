package com.librestatic.lightforge.core.thumbnail

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.util.Size
import com.librestatic.lightforge.core.jxl.JxlDecoder
import com.librestatic.lightforge.core.jxl.JxlSniffer
import java.io.FileInputStream
import java.io.IOException

/**
 * Decodes JPEG XL stills through libjxl for the platforms whose MediaProvider and
 * BitmapFactory do not know the format. The result is sRGB with the codestream orientation
 * already applied, so EXIF orientation must not be applied again.
 */
internal class JxlFallbackDecoder(private val resolver: ContentResolver) {
    /** Cheap mime/magic-number sniff; never throws. */
    fun isJxl(uri: Uri): Boolean {
        val mime = try {
            resolver.getType(uri)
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
        return decode(uri, size.width, size.height)
    }

    @Throws(IOException::class)
    fun decodePrimary(uri: Uri, targetWidth: Int, targetHeight: Int): Bitmap =
        decode(uri, targetWidth, targetHeight)

    private fun decode(uri: Uri, maxWidth: Int, maxHeight: Int): Bitmap {
        val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("Cannot open $uri")
        return descriptor.use { JxlDecoder.decodeToBitmap(it.fileDescriptor, maxWidth, maxHeight) }
    }
}
