package com.librestatic.lightforge.core.jxl

import android.graphics.Bitmap
import java.nio.ByteBuffer

/**
 * JNI surface of liblightforge_jxl. Inputs are direct buffers holding the whole file, so large
 * images never pass through the Java heap. Keep the method names in sync with jxl_jni.cpp and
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
     * size selects the box-filtered output size. Returns 0 or a [JxlStatus] code.
     */
    external fun nativeDecode(
        buffer: ByteBuffer,
        length: Int,
        target: Bitmap,
        frameIndex: Int,
        previewOnly: Boolean,
    ): Int
}
