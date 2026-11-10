package com.librestatic.lightforge.feature.cast

import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * A source that builds what it serves on [prepare] and gives it up on [release]. Releasing forgets the built
 * source, so preparing it again (Previous on an item already shown) builds a fresh one instead of serving a
 * file that [release] already deleted.
 */
abstract class PreparedSource(private val defaultMimeType: String) : CastSource {
    private var delegate: CastSource? = null

    override val mimeType: String get() = delegate?.mimeType ?: defaultMimeType
    override val length: Long? get() = delegate?.length

    protected abstract suspend fun create(): CastSource

    override fun openStream(offset: Long, length: Long?): InputStream =
        (delegate ?: throw IOException("Not prepared")).openStream(offset, length)

    override suspend fun prepare() {
        if (delegate != null) return
        delegate = create()
    }

    override fun release() {
        delegate?.release()
        delegate = null
    }
}

/**
 * Produces an MP4 that is safe to hand to a renderer when the location has to stay on the phone. It never
 * serves anything it could not strip: a copy that cannot be stripped is deleted and the video is transcoded
 * instead; a transcode that cannot be stripped is deleted and the cast fails.
 */
internal class LocationSafeVideo(
    private val copyOriginal: suspend () -> File,
    private val transcode: suspend () -> File,
    private val strip: (File) -> Unit = { Mp4LocationStripper.strip(it) },
) {
    /** For a video the renderer can play as it is: a stripped copy, or a stripped transcode when that is impossible. */
    suspend fun passthrough(): File {
        try {
            val copy = copyOriginal()
            try {
                strip(copy)
                return copy
            } catch (e: Throwable) {
                copy.delete()
                throw e
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return transcoded()
        }
    }

    /** For a video that is converted anyway: the output with its location stripped. */
    suspend fun transcoded(): File {
        val output = transcode()
        try {
            strip(output)
        } catch (e: Throwable) {
            output.delete()
            if (e is CancellationException) throw e
            throw TranscodeFailedException("The video's location could not be removed: ${e.message}", e)
        }
        return output
    }
}
