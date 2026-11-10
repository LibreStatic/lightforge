package com.librestatic.lightforge.core.jxl

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.os.Build
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.ByteBuffer

/** The file could not be read or is not a decodable JPEG XL image. */
class JxlDecodeException(message: String) : IOException(message)

/**
 * JPEG XL still decoding through libjxl. Output is ARGB_8888 sRGB with the codestream orientation
 * applied. [decodeToBitmap] tone-maps HDR images to SDR; [decodeHdrToBitmap] keeps PQ/HLG (API 34+). Methods block and must run off the main thread.
 */
object JxlDecoder {
    /** Largest file read into memory; JPEG XL stills are far smaller in practice. */
    private const val MAX_FILE_BYTES = 256L * 1024 * 1024

    /** Default decode budget: 16 MP -> 64 MB bitmap. */
    const val DEFAULT_MAX_PIXELS = 16L * 1000 * 1000

    fun isJxl(header: ByteArray, length: Int = header.size): Boolean = JxlSniffer.isJxl(header, length)

    /** Reads only the header; returns null when [bytes] is not a JPEG XL image. */
    fun readInfo(bytes: ByteArray): JxlInfo? = readInfo(wrap(bytes))

    @Throws(IOException::class)
    fun readInfo(descriptor: FileDescriptor): JxlInfo? = readInfo(readAll(descriptor))

    /** The original ICC profile, when the file carries an ICC blob. */
    fun readIccProfile(bytes: ByteArray): ByteArray? {
        val buffer = wrap(bytes)
        return JxlNative.nativeReadIcc(buffer, buffer.limit())
    }

    fun decodeToBitmap(
        bytes: ByteArray,
        maxWidth: Int = Int.MAX_VALUE,
        maxHeight: Int = Int.MAX_VALUE,
        maxPixels: Long = DEFAULT_MAX_PIXELS,
    ): Bitmap = decode(wrap(bytes), maxWidth, maxHeight, maxPixels)

    /**
     * Decodes the file behind [descriptor] to fit inside [maxWidth] x [maxHeight] and [maxPixels].
     * Smaller targets use libjxl's progressive DC pass when the file offers it, so thumbnails
     * avoid the full decode cost. Throws [IOException] (never returns null) on failure.
     */
    @Throws(IOException::class)
    fun decodeToBitmap(
        descriptor: FileDescriptor,
        maxWidth: Int = Int.MAX_VALUE,
        maxHeight: Int = Int.MAX_VALUE,
        maxPixels: Long = DEFAULT_MAX_PIXELS,
    ): Bitmap = decode(readAll(descriptor), maxWidth, maxHeight, maxPixels)

    /**
     * Decodes an opaque PQ or HLG Rec.2100 still without tone mapping, as an RGBA_F16 bitmap tagged
     * BT.2020 PQ/HLG so the platform can show it as HDR.
     * Returns null when the image does not qualify (other encodings, alpha, animation, more than
     * 8 MP); use [decodeToBitmap], which tone-maps to sRGB, instead.
     */
    @Throws(IOException::class)
    fun decodeHdrToBitmap(descriptor: FileDescriptor): Bitmap? = decodeHdr(readAll(descriptor))

    fun decodeHdrToBitmap(bytes: ByteArray): Bitmap? = decodeHdr(wrap(bytes))

    /** [decodeHdrToBitmap] over a buffer from [readFile], so callers can map the file once. */
    fun decodeHdrToBitmap(buffer: ByteBuffer): Bitmap? = decodeHdr(buffer)

    /** [decodeToBitmap] over a buffer from [readFile]. */
    fun decodeToBitmap(
        buffer: ByteBuffer,
        maxWidth: Int = Int.MAX_VALUE,
        maxHeight: Int = Int.MAX_VALUE,
        maxPixels: Long = DEFAULT_MAX_PIXELS,
    ): Bitmap = decode(buffer, maxWidth, maxHeight, maxPixels)

    private fun decodeHdr(buffer: ByteBuffer): Bitmap? {
        if (!JxlHdrPolicy.platformSupportsHdrBitmaps(Build.VERSION.SDK_INT)) return null
        val info = readInfo(buffer) ?: throw JxlDecodeException("Not a decodable JPEG XL image")
        val space = hdrColorSpaceNameFor(info) ?: return null
        if (info.hasAnimation || info.hasAlpha) return null
        if (info.orientedWidth.toLong() * info.orientedHeight > MAX_HDR_PIXELS) return null
        val bitmap = Bitmap.createBitmap(
            info.orientedWidth,
            info.orientedHeight,
            Bitmap.Config.RGBA_F16,
            false,
            ColorSpace.get(space),
        )
        val status = JxlNative.nativeDecodeHdr(buffer, buffer.limit(), bitmap)
        if (status != JxlStatus.OK) {
            bitmap.recycle()
            if (status == JxlStatus.UNSUPPORTED) return null
            throw JxlDecodeException("JPEG XL HDR decode failed: ${JxlStatus.describe(status)}")
        }
        return bitmap
    }

    /** Matches `lightforge_jxl::kMaxHdrPixels`. */
    private const val MAX_HDR_PIXELS = 8L * 1000 * 1000

    internal fun readInfo(buffer: ByteBuffer): JxlInfo? =
        JxlInfo.fromNative(JxlNative.nativeReadInfo(buffer, buffer.limit()))

    private fun decode(buffer: ByteBuffer, maxWidth: Int, maxHeight: Int, maxPixels: Long): Bitmap {
        val length = buffer.limit()
        val info = readInfo(buffer) ?: throw JxlDecodeException("Not a decodable JPEG XL image")
        val target = JxlTargetSize.fit(info.orientedWidth, info.orientedHeight, maxWidth, maxHeight, maxPixels)
        val preview = JxlTargetSize.canUseDcPreview(info.orientedWidth, info.orientedHeight, target)
        val bitmap = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
        val status = JxlNative.nativeDecode(
            buffer,
            length,
            bitmap,
            frameIndex = 0,
            previewOnly = preview,
            memoryBudgetMb = JxlMemoryPolicy.budgetMb(target.width.toLong() * target.height),
        )
        if (status != JxlStatus.OK) {
            bitmap.recycle()
            throw JxlDecodeException("JPEG XL decode failed: ${JxlStatus.describe(status)}")
        }
        // The native side writes premultiplied pixels; opaque images are flagged accordingly.
        bitmap.setHasAlpha(info.hasAlpha)
        return bitmap
    }

    private fun wrap(bytes: ByteArray): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(bytes.size)
        buffer.put(bytes)
        buffer.flip()
        return buffer
    }

    /** Reads the whole file into a direct buffer (also used by animation sessions). */
    @Throws(IOException::class)
    fun readFile(descriptor: FileDescriptor): ByteBuffer = readAll(descriptor)

    private fun readAll(descriptor: FileDescriptor): ByteBuffer {
        // Not closed on purpose: the caller owns the descriptor.
        val channel = FileInputStream(descriptor).channel
        try {
            channel.position(0)
        } catch (_: IOException) {
            // Non-seekable source; read from wherever it is.
        }
        val size = try {
            channel.size()
        } catch (_: IOException) {
            0L
        }
        if (size > MAX_FILE_BYTES) throw JxlDecodeException("JPEG XL file too large")
        if (size > 0L) {
            // A read-only mapping keeps the file bytes off the Java heap (allocateDirect is
            // heap-accounted on Android); the pages are shared with the page cache.
            try {
                return channel.map(FileChannel.MapMode.READ_ONLY, 0, size)
            } catch (_: IOException) {
                // Not mappable (pipes, some content providers); fall through to a bounded read.
            } catch (_: UnsupportedOperationException) {
            }
        }
        val readable = if (size > 0L) size else MAX_UNMAPPED_BYTES
        if (readable > MAX_UNMAPPED_BYTES) throw JxlDecodeException("JPEG XL file too large for an unmappable source")
        val buffer = ByteBuffer.allocateDirect(readable.toInt())
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) < 0) break
        }
        buffer.flip()
        if (buffer.limit() == 0) throw JxlDecodeException("Empty JPEG XL file")
        return buffer
    }

    /** Cap for sources that cannot be mapped; those bytes do count against the Java heap. */
    private const val MAX_UNMAPPED_BYTES = 48L * 1024 * 1024
}
