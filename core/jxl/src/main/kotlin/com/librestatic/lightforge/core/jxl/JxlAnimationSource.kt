package com.librestatic.lightforge.core.jxl

import android.graphics.Bitmap
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Sequential frame decoder over a whole JPEG XL file held in a direct buffer. The native session
 * is created lazily and can be closed and reopened (playback then restarts at frame 0). Calls are
 * serialised internally, but frames are only meaningful when pulled in order by one consumer.
 */
class JxlAnimationSource private constructor(
    private val buffer: ByteBuffer,
    val width: Int,
    val height: Int,
    /** File loop count; 0 means forever. */
    val numLoops: Int,
    val hasAlpha: Boolean,
) {
    sealed interface Result {
        data class Frame(val durationMs: Int, val isLast: Boolean) : Result
        data object End : Result
        data class Error(val status: Int) : Result
    }

    private var handle = 0L
    private val meta = IntArray(2)

    @get:Synchronized
    val isOpen: Boolean get() = handle != 0L

    /** Opens the native session if needed; false when it cannot be created. */
    @Synchronized
    fun ensureOpen(): Boolean {
        if (handle != 0L) return true
        handle = JxlNative.nativeAnimOpen(buffer, buffer.limit(), IntArray(4))
        return handle != 0L
    }

    /** Decodes the next frame into [target] (ARGB_8888; its size selects the output size). */
    @Synchronized
    fun next(target: Bitmap): Result {
        if (!ensureOpen()) return Result.Error(JxlStatus.INVALID_INPUT)
        return when (val status = JxlNative.nativeAnimNext(handle, target, meta)) {
            JxlStatus.OK -> Result.Frame(meta[0], meta[1] != 0)
            JxlStatus.END_OF_ANIMATION -> Result.End
            else -> Result.Error(status)
        }
    }

    @Synchronized
    fun rewind(): Boolean = ensureOpen() && JxlNative.nativeAnimRewind(handle) == JxlStatus.OK

    @Synchronized
    fun close() {
        if (handle != 0L) JxlNative.nativeAnimClose(handle)
        handle = 0L
    }

    companion object {
        /** Opens the animation; null when the data is not decodable or too large for animation. */
        fun open(buffer: ByteBuffer): JxlAnimationSource? {
            val info = IntArray(4)
            val handle = JxlNative.nativeAnimOpen(buffer, buffer.limit(), info)
            if (handle == 0L) return null
            return JxlAnimationSource(buffer, info[0], info[1], info[2], info[3] != 0).also { it.handle = handle }
        }

        @Throws(IOException::class)
        fun open(descriptor: FileDescriptor): JxlAnimationSource? = open(JxlDecoder.readFile(descriptor))
    }
}
