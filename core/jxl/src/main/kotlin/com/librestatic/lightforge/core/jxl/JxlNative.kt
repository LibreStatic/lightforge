package com.librestatic.lightforge.core.jxl

import android.graphics.Bitmap
import java.nio.ByteBuffer

/**
 * JNI surface of liblightforge_jxl. Inputs are direct buffers holding the whole file: read-only file mappings when the
 * source can be mapped (off the Java heap), otherwise a bounded allocateDirect copy, which on
 * Android is still counted against the Java heap. Keep the method names in sync with jxl_jni.cpp and
 * consumer-rules.pro.
 */
internal object JxlNative {
    init {
        System.loadLibrary("lightforge_jxl")
    }

    /** See [JxlInfo.fromNative] for the layout; null when the header is not decodable. */
    external fun nativeReadInfo(buffer: ByteBuffer, length: Int): IntArray?

    /** The original ICC profile, or null. */
    external fun nativeReadIcc(buffer: ByteBuffer, length: Int): ByteArray?

    /**
     * Decodes [frameIndex] into [target] (ARGB_8888, premultiplied, already oriented). The bitmap
     * size selects the box-filtered output size.
     * [memoryBudgetMb] caps what libjxl may allocate internally (see [JxlMemoryPolicy]). Returns 0 or a [JxlStatus] code.
     */
    external fun nativeDecode(
        buffer: ByteBuffer,
        length: Int,
        target: Bitmap,
        frameIndex: Int,
        previewOnly: Boolean,
        memoryBudgetMb: Int,
    ): Int

    /**
     * Decodes an opaque PQ/HLG Rec.2100 still into [target] (RGBA_F16, exactly the oriented image
     * size) keeping the codestream's transfer encoding. [JxlStatus.UNSUPPORTED] means the image
     * does not qualify and the sRGB path should be used.
     */
    external fun nativeDecodeHdr(buffer: ByteBuffer, length: Int, target: Bitmap): Int

    /** info = { width, height (oriented), numLoops (0 = forever), hasAlpha }; returns a handle or 0. */
    external fun nativeAnimOpen(buffer: ByteBuffer, length: Int, info: IntArray): Long

    /** meta = { durationMs, isLast }. Returns 0, [JxlStatus.END_OF_ANIMATION] or an error code. */
    external fun nativeAnimNext(handle: Long, target: Bitmap, meta: IntArray): Int

    external fun nativeAnimRewind(handle: Long): Int

    external fun nativeAnimClose(handle: Long)
}
