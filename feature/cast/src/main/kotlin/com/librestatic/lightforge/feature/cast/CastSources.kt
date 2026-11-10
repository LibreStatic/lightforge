package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Streams a content URI (MediaStore item) with offset and length for range requests. */
class ContentUriCastSource(
    private val context: Context,
    private val uri: Uri,
    override val mimeType: String,
    override val length: Long?,
) : CastSource {
    override fun openStream(offset: Long, length: Long?): InputStream {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Cannot open $uri")
        try {
            val input = FileInputStream(descriptor.fileDescriptor)
            if (offset > 0) input.channel.position(offset)
            return ClosingInputStream(LimitedStream(input, length), descriptor)
        } catch (e: Throwable) {
            descriptor.close()
            throw e
        }
    }

    companion object {
        fun mimeTypeOf(context: Context, uri: Uri): String? = context.contentResolver.getType(uri)

        fun sizeOf(context: Context, uri: Uri): Long? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            } ?: context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize.takeIf { s -> s >= 0 } }
        }.getOrNull()
    }
}

/** Serves a file the cast feature wrote itself (converted JPEG, transcoded MP4). */
class FileCastSource(private val file: File, override val mimeType: String) : CastSource {
    override val length: Long? get() = file.length()

    override fun openStream(offset: Long, length: Long?): InputStream {
        val input = FileInputStream(file)
        if (offset > 0) input.channel.position(offset)
        return LimitedStream(input, length)
    }

    override fun release() {
        file.delete()
    }
}

private class LimitedStream(input: InputStream, private var remaining: Long?) : FilterInputStream(input) {
    override fun read(): Int {
        if (remaining == 0L) return -1
        return super.read().also { if (it >= 0) remaining = remaining?.minus(1) }
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val left = remaining ?: return super.read(b, off, len)
        if (left == 0L) return -1
        val n = super.read(b, off, minOf(len.toLong(), left).toInt())
        if (n > 0) remaining = left - n
        return n
    }
}

private class ClosingInputStream(input: InputStream, private val closeable: AutoCloseable) : FilterInputStream(input) {
    override fun close() {
        try {
            super.close()
        } finally {
            closeable.close()
        }
    }
}

/** Temporary files for converted media; emptied when a session ends. */
object CastCache {
    private fun dir(context: Context) = File(context.cacheDir, "cast").also { it.mkdirs() }

    fun newFile(context: Context, extension: String): File = File(dir(context), "${UUID.randomUUID()}.$extension")

    fun clear(context: Context) {
        File(context.cacheDir, "cast").listFiles()?.forEach { it.delete() }
    }
}

/** A photo: sent as is when it is an upright JPEG within the size cap, else decoded and re-encoded. */
class PhotoCastSource(
    private val context: Context,
    private val uri: Uri,
    private val stripLocation: Boolean = false,
) : CastSource {
    private var delegate: CastSource? = null

    override val mimeType: String get() = delegate?.mimeType ?: "image/jpeg"
    override val length: Long? get() = delegate?.length

    override fun openStream(offset: Long, length: Long?): InputStream =
        (delegate ?: throw IOException("Not prepared")).openStream(offset, length)

    override suspend fun prepare() {
        if (delegate != null) return
        delegate = withContext(Dispatchers.IO) { build() }
    }

    override fun release() {
        delegate?.release()
    }

    private fun build(): CastSource {
        val mime = ContentUriCastSource.mimeTypeOf(context, uri)
        val size = ContentUriCastSource.sizeOf(context, uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openFileDescriptor(uri, "r")?.use {
            BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, bounds)
        }
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        return when (val plan = PhotoCastPlan.decide(mime, bounds.outWidth, bounds.outHeight, orientation, size, stripLocation)) {
            PhotoCastPlan.Plan.Passthrough -> ContentUriCastSource(context, uri, "image/jpeg", size)
            is PhotoCastPlan.Plan.Convert -> {
                val bitmap = NativeImageDecoder(context.contentResolver).screenPreview(uri, plan.width, plan.height)
                val file = CastCache.newFile(context, "jpg")
                try {
                    file.outputStream().use { out ->
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) throw IOException("JPEG encode failed")
                    }
                } finally {
                    bitmap.recycle()
                }
                FileCastSource(file, "image/jpeg")
            }
        }
    }

    private companion object {
        const val JPEG_QUALITY = 90
    }
}

/** A video: H.264/AAC MP4 is sent as is, anything else is converted first with Media3 Transformer. */
class VideoCastSource(
    private val context: Context,
    private val uri: Uri,
    private val transcoder: VideoTranscoder = Media3VideoTranscoder(context),
    private val stripLocation: Boolean = false,
) : CastSource {
    private var delegate: CastSource? = null

    override val mimeType: String get() = delegate?.mimeType ?: "video/mp4"
    override val length: Long? get() = delegate?.length

    override fun openStream(offset: Long, length: Long?): InputStream =
        (delegate ?: throw IOException("Not prepared")).openStream(offset, length)

    override suspend fun prepare() {
        if (delegate != null) return
        val probe = withContext(Dispatchers.IO) { probe() }
        delegate = when (val plan = VideoCastPlan.decide(probe)) {
            VideoCastPlan.Plan.Passthrough ->
                if (stripLocation) {
                    // The original is never modified: a cache copy has its location atom blanked.
                    FileCastSource(withContext(Dispatchers.IO) { copyWithoutLocation() }, "video/mp4")
                } else {
                    ContentUriCastSource(context, uri, "video/mp4", ContentUriCastSource.sizeOf(context, uri))
                }
            is VideoCastPlan.Plan.Unplayable -> throw TranscodeFailedException(plan.reason)
            is VideoCastPlan.Plan.Transcode -> {
                val output = CastCache.newFile(context, "mp4")
                transcoder.transcode(uri, output, plan.toneMapToSdr, plan.downscaleHeight)
                // Media3 may carry the input's location metadata into the output; blank it when asked.
                if (stripLocation) withContext(Dispatchers.IO) { runCatching { Mp4LocationStripper.strip(output) } }
                FileCastSource(output, "video/mp4")
            }
        }
    }

    override fun release() {
        delegate?.release()
    }

    private fun copyWithoutLocation(): File {
        val copy = CastCache.newFile(context, "mp4")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> copy.outputStream().use { input.copyTo(it) } }
                ?: throw IOException("Cannot open $uri")
            Mp4LocationStripper.strip(copy)
        } catch (e: Exception) {
            copy.delete()
            throw TranscodeFailedException("The video could not be prepared: ${e.message}", e)
        }
        return copy
    }

    private fun probe(): VideoProbe {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var video: String? = null
            var width = 0
            var height = 0
            var hdr = false
            val audio = mutableListOf<String>()
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                when {
                    mime.startsWith("video/") && video == null -> {
                        video = mime
                        width = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else 0
                        height = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else 0
                        val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
                        hdr = transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG
                    }
                    mime.startsWith("audio/") -> audio += mime
                }
            }
            return VideoProbe(ContentUriCastSource.mimeTypeOf(context, uri), video, audio, width, height, hdr)
        } catch (e: IOException) {
            throw TranscodeFailedException("The video could not be read: ${e.message}", e)
        } finally {
            extractor.release()
        }
    }
}

object CastSources {
    /** With [stripLocation] no GPS leaves the phone: photos are re-encoded and video copies get the location atom blanked. */
    fun photo(context: Context, uri: Uri, stripLocation: Boolean = false): CastSource =
        PhotoCastSource(context.applicationContext, uri, stripLocation)

    fun video(context: Context, uri: Uri, stripLocation: Boolean = false): CastSource =
        VideoCastSource(context.applicationContext, uri, stripLocation = stripLocation)
}
