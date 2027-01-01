package com.librestatic.lightforge.core.jxl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import java.io.FileDescriptor
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Animated JPEG XL as a [Drawable]. The first frame is decoded up front so the drawable is a valid
 * still before [start]. While running, the next frame is decoded on a worker thread while the
 * current one is shown. Frames are cached up to [JxlAnimationPolicy.CACHE_BUDGET_BYTES]; short
 * animations then loop without decoding, long ones stream. [stop] frees the native session and
 * worker thread, and a later [start] replays from the first frame.
 */
class JxlAnimatedDrawable private constructor(
    private val source: JxlAnimationSource,
    private val frameWidth: Int,
    private val frameHeight: Int,
    private val firstFrame: Bitmap,
    private val firstDurationMs: Int,
    private val firstIsLast: Boolean,
) : Drawable(), Animatable {
    private class Frame(val bitmap: Bitmap, val durationMs: Int, val isLast: Boolean)

    private val main = Handler(Looper.getMainLooper())
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var executor: ExecutorService? = null

    // Main-thread state.
    private var current = Frame(firstFrame, JxlAnimationPolicy.frameDelayMs(firstDurationMs), firstIsLast)
    private var pending: Frame? = null
    private var running = false
    private var decoding = false
    private var waitingForFrame = false
    private var completedLoops = 0
    private var finished = false
    private val spare = ArrayDeque<Bitmap>()
    private val cache = ArrayList<Frame>()
    private var cacheBytes = 0L
    private var cacheViable = true
    private var cacheComplete = false
    private var cacheIndex = 0
    private var generation = 0
    private val tick = Runnable { advance() }

    init {
        cache += current
        cacheBytes = firstFrame.allocationByteCount.toLong()
        if (firstIsLast) {
            cacheComplete = true
            source.close()
        } else {
            // Idle drawables (adjacent previews) must not hold a native session or its buffers.
            source.close()
        }
    }

    val isAnimated: Boolean get() = !firstIsLast

    override fun getIntrinsicWidth(): Int = frameWidth
    override fun getIntrinsicHeight(): Int = frameHeight
    override fun draw(canvas: Canvas) {
        canvas.drawBitmap(current.bitmap, null, bounds, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    /** Animations never share state between views. */
    override fun getConstantState(): ConstantState? = null

    override fun isRunning(): Boolean = running

    override fun start() {
        if (running || firstIsLast) return
        running = true
        finished = false
        completedLoops = 0
        generation++
        if (cacheComplete) {
            cacheIndex = 0
            current = cache[0]
            invalidateSelf()
            main.postDelayed(tick, current.durationMs.toLong())
            return
        }
        // Restart from the first frame: the source reopens at frame 0, which is already shown.
        current = Frame(firstFrame, JxlAnimationPolicy.frameDelayMs(firstDurationMs), false)
        // A partially filled cache from an earlier run would get duplicates; start it afresh.
        cache.clear()
        cache += current
        cacheBytes = firstFrame.allocationByteCount.toLong()
        cacheViable = true
        pending = null
        decoding = false
        waitingForFrame = false
        executor = Executors.newSingleThreadExecutor { r -> Thread(r, "jxl-animation").apply { isDaemon = true } }
        invalidateSelf()
        // Without this the first frame stays up for good: advance() is only ever driven by tick.
        main.postDelayed(tick, current.durationMs.toLong())
        skipFirstFrameThenDecode()
    }

    override fun stop() {
        if (!running) return
        running = false
        generation++
        main.removeCallbacks(tick)
        pending = null
        val worker = executor
        executor = null
        // Closing waits behind an in-flight decode on the worker, never on the main thread.
        worker?.execute { source.close() }
        worker?.shutdown()
        current = Frame(firstFrame, current.durationMs, false)
        invalidateSelf()
    }

    private fun skipFirstFrameThenDecode() {
        val gen = generation
        val worker = executor ?: return
        decoding = true
        worker.execute {
            // A reopened session starts at frame 0, which is already on screen.
            var ok = source.ensureOpen()
            if (ok) ok = source.next(obtainBitmap()).let { it is JxlAnimationSource.Result.Frame }
            main.post {
                if (gen != generation) return@post
                decoding = false
                if (!ok) stopAfterError() else requestNext()
            }
        }
    }

    private fun obtainBitmap(): Bitmap =
        synchronized(spare) { spare.removeFirstOrNull() }
            ?: Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)

    private fun recycleToSpare(bitmap: Bitmap) {
        if (bitmap === firstFrame || cache.any { it.bitmap === bitmap }) return
        synchronized(spare) { if (spare.size < 2) spare.addLast(bitmap) }
    }

    private fun requestNext() {
        if (!running || decoding || pending != null || cacheComplete) return
        val worker = executor ?: return
        val gen = generation
        decoding = true
        worker.execute {
            val target = obtainBitmap()
            var result = source.next(target)
            var wrapped = false
            if (result is JxlAnimationSource.Result.End) {
                // Looping is decided on the main thread; rewind eagerly when it will be needed.
                wrapped = true
                result = if (source.rewind()) source.next(target) else JxlAnimationSource.Result.Error(JxlStatus.INVALID_INPUT)
            }
            main.post {
                if (gen != generation) return@post
                decoding = false
                onDecoded(target, result, wrapped)
            }
        }
    }

    private fun onDecoded(bitmap: Bitmap, result: JxlAnimationSource.Result, wrapped: Boolean) {
        if (!running) return
        if (result !is JxlAnimationSource.Result.Frame) {
            stopAfterError()
            return
        }
        if (wrapped) {
            // The previous pass ended before this frame; this frame is index 0 of the next loop.
            completedLoops++
            if (!JxlAnimationPolicy.shouldLoop(source.numLoops, completedLoops)) {
                finished = true
                return
            }
        }
        val frame = Frame(bitmap, JxlAnimationPolicy.frameDelayMs(result.durationMs), result.isLast)
        if (cacheViable && !wrapped) {
            if (JxlAnimationPolicy.fitsCache(cacheBytes, bitmap.allocationByteCount.toLong())) {
                cache += frame
                cacheBytes += bitmap.allocationByteCount
                if (frame.isLast) cacheComplete = true
            } else {
                cacheViable = false
                cache.retainAll { it.bitmap === firstFrame }
                cacheBytes = firstFrame.allocationByteCount.toLong()
            }
        }
        if (waitingForFrame) {
            waitingForFrame = false
            show(frame)
        } else {
            pending = frame
        }
    }

    private fun advance() {
        if (!running) return
        if (cacheComplete) {
            val next = cacheIndex + 1
            if (next >= cache.size) {
                completedLoops++
                if (!JxlAnimationPolicy.shouldLoop(source.numLoops, completedLoops)) return
                cacheIndex = 0
            } else {
                cacheIndex = next
            }
            current = cache[cacheIndex]
            invalidateSelf()
            main.postDelayed(tick, current.durationMs.toLong())
            return
        }
        val next = pending
        if (next == null) {
            if (finished) return
            waitingForFrame = true
            requestNext()
            return
        }
        pending = null
        show(next)
    }

    private fun show(frame: Frame) {
        val old = current
        current = frame
        if (old.bitmap !== frame.bitmap) recycleToSpare(old.bitmap)
        invalidateSelf()
        main.postDelayed(tick, frame.durationMs.toLong())
        requestNext()
    }

    private fun stopAfterError() {
        running = false
        generation++
        main.removeCallbacks(tick)
        val worker = executor
        executor = null
        // Release the native session (queued behind any in-flight decode); a later start()
        // reopens the source and plays from frame 0 again.
        worker?.execute { source.close() }
        worker?.shutdown()
        current = Frame(firstFrame, current.durationMs, false)
        invalidateSelf()
    }

    companion object {
        /**
         * Decodes the first frame and returns an animated drawable sized to fit the target box.
         * Returns null when the file is not a decodable JPEG XL; a still file also yields a
         * drawable whose [isAnimated] is false.
         */
        @Throws(IOException::class)
        fun create(descriptor: FileDescriptor, maxWidth: Int, maxHeight: Int): JxlAnimatedDrawable? =
            create(JxlDecoder.readFile(descriptor), maxWidth, maxHeight, onlyIfAnimated = false)

        /** Like [create] but returns null for still images, so callers can use their still path. */
        @Throws(IOException::class)
        fun createIfAnimated(descriptor: FileDescriptor, maxWidth: Int, maxHeight: Int): JxlAnimatedDrawable? =
            create(JxlDecoder.readFile(descriptor), maxWidth, maxHeight, onlyIfAnimated = true)

        private fun create(buffer: java.nio.ByteBuffer, maxWidth: Int, maxHeight: Int, onlyIfAnimated: Boolean): JxlAnimatedDrawable? {
            if (onlyIfAnimated && JxlDecoder.readInfo(buffer)?.hasAnimation != true) return null
            val source = JxlAnimationSource.open(buffer) ?: return null
            val size = JxlTargetSize.fit(source.width, source.height, maxWidth, maxHeight, JxlAnimationPolicy.MAX_FRAME_PIXELS)
            val bitmap = try {
                Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            } catch (e: Throwable) {
                source.close()
                throw e
            }
            val first = try {
                source.next(bitmap)
            } catch (e: Throwable) {
                source.close()
                bitmap.recycle()
                throw e
            }
            if (first !is JxlAnimationSource.Result.Frame) {
                source.close()
                bitmap.recycle()
                throw JxlDecodeException("JPEG XL animation has no decodable first frame")
            }
            return JxlAnimatedDrawable(source, size.width, size.height, bitmap, first.durationMs, first.isLast)
        }
    }
}
