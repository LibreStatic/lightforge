package com.librestatic.lightforge.feature.remotealbums

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Makes thumbnails with the decoders of the device. */
class AndroidThumbnailMaker(
    private val decoder: NativeImageDecoder,
    private val temporary: File,
    private val edge: Int = 384,
    private val decodes: RemoteDecodes = RemoteDecodes(2),
) : RemoteThumbnailMaker {
    override fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail? {
        if (ref.mimeType != "image/jpeg") return null
        val head =
            browser.open(ref.path).use { file ->
                val buffer = ByteArray(minOf(HeadBytes.toLong(), file.size).toInt())
                var filled = 0
                while (filled < buffer.size) {
                    val read = file.read(filled.toLong(), buffer, filled, buffer.size - filled)
                    if (read <= 0) break
                    filled += read
                }
                buffer.copyOf(filled)
            }
        return try {
            val exif = ExifInterface(ByteArrayInputStream(head))
            val bitmap = exif.thumbnailBitmap?.takeIf { minOf(it.width, it.height) >= MinEmbeddedEdge } ?: return null
            val turned = exif.rotationDegrees % 180 != 0
            val width = exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0)
            val height = exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0)
            val upright = bitmap.withoutBars(width, height).rotated(exif)
            RemoteThumbnail(
                image = upright.compressed(),
                full = minOf(upright.width, upright.height) >= GoodEmbeddedEdge,
                width = if (turned) height else width,
                height = if (turned) width else height,
                takenMillis = RemoteTakenDates.of(exif),
                dateRead = true,
            )
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            // Damaged data inside the photo: the whole file may still be fine.
            null
        }
    }

    override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail =
        if (ref.kind == MediaKind.Video || ref.isAudio) video(browser, ref) else image(browser, ref, turn)

    private fun image(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
        if (ref.size > MaxPhotoBytes || ref.size == 0L) return Unusable
        temporary.mkdirs()
        if (temporary.usableSpace < ref.size + ReservedBytes) throw RemoteNoSpaceException()
        val file = File.createTempFile("photo", null, temporary)
        try {
            browser.open(ref.path).use { source ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var position = 0L
                    while (position < source.size) {
                        val read = source.read(position, buffer, 0, buffer.size)
                        if (read <= 0) throw IOException("The photo ended early")
                        output.write(buffer, 0, read)
                        position += read
                    }
                }
            }
            return fromFile(file, ref, turn)
        } finally {
            file.delete()
        }
    }

    /** The complete photo for the screen, once it is on the device. */
    fun complete(file: File, edge: Int): Bitmap = decodes.run(RemoteTurn.Normal, cost(file)) { decoder.screenPreview(Uri.fromFile(file), edge, edge) }

    private fun bounds(file: File) =
        BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            BitmapFactory.decodeFile(file.path, this)
        }

    private fun cost(file: File, bounds: BitmapFactory.Options = bounds(file)) = RemoteDecodeCost.of(file, bounds.outWidth, bounds.outHeight)

    override fun fromFile(file: File, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
        val bounds = bounds(file)
        return decodes.run(turn, cost(file, bounds)) {
            try {
                val exif = runCatching { ExifInterface(file) }.getOrNull()
                val turned = exif != null && exif.rotationDegrees % 180 != 0
                val bitmap = decoder.screenPreview(Uri.fromFile(file), edge, edge).within(edge)
                RemoteThumbnail(
                    image = bitmap.compressed(),
                    full = true,
                    width = maxOf(0, if (turned) bounds.outHeight else bounds.outWidth),
                    height = maxOf(0, if (turned) bounds.outWidth else bounds.outHeight),
                    takenMillis = exif?.let(RemoteTakenDates::of),
                    dateRead = true,
                )
            } catch (_: Exception) {
                Unusable
            } catch (_: OutOfMemoryError) {
                Unusable
            }
        }
    }

    /** Also for audio, whose picture is the cover inside it. */
    private fun video(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail {
        val source = RemoteMediaDataSource(RemoteBlocks(browser.open(ref.path)))
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source)
            fun number(key: Int) = retriever.extractMetadata(key)?.toLongOrNull() ?: 0
            val turned = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L
            val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            val frame =
                (if (ref.isAudio) null else retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, edge, edge))
                    ?: retriever.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.within(edge)
            source.failure?.let { throw it }
            return RemoteThumbnail(
                image = frame?.compressed() ?: ByteArray(0),
                full = true,
                width = if (turned) height else width,
                height = if (turned) width else height,
                durationMillis = number(MediaMetadataRetriever.METADATA_KEY_DURATION),
                takenMillis = RemoteTakenDates.video(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)),
                dateRead = true,
            )
        } catch (error: RuntimeException) {
            // A lost connection looks like a damaged video to the reader; only the latter is remembered.
            source.failure?.let { throw it }
            return Unusable
        } finally {
            runCatching { retriever.release() }
            source.close()
        }
    }

    private class RemoteMediaDataSource(private val source: RemoteReadable) : MediaDataSource() {
        @Volatile var failure: IOException? = null

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
            try {
                if (size == 0) 0 else source.read(position, buffer, offset, size)
            } catch (error: IOException) {
                failure = error
                throw error
            }

        override fun getSize() = source.size

        override fun close() = source.close()
    }

    private fun Bitmap.within(edge: Int): Bitmap {
        val scale = edge.toFloat() / maxOf(width, height)
        if (scale >= 1) return this
        return Bitmap.createScaledBitmap(
            this,
            (width * scale).toInt().coerceAtLeast(1),
            (height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    /**
     * Cameras always make this preview 4:3 and fill the rest with black. Without that, the photo is in the same place
     * when the good picture takes over.
     */
    private fun Bitmap.withoutBars(photoWidth: Int, photoHeight: Int): Bitmap {
        val (cutWidth, cutHeight) = RemotePreviewCut.of(width, height, photoWidth, photoHeight)
        if (cutWidth == width && cutHeight == height) return this
        return Bitmap.createBitmap(this, (width - cutWidth) / 2, (height - cutHeight) / 2, cutWidth, cutHeight)
    }

    private fun Bitmap.rotated(exif: ExifInterface): Bitmap {
        if (exif.rotationDegrees == 0 && !exif.isFlipped) return this
        val matrix = Matrix()
        if (exif.isFlipped) matrix.postScale(-1f, 1f)
        matrix.postRotate(exif.rotationDegrees.toFloat())
        return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    }

    private fun Bitmap.compressed(): ByteArray {
        val software = if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this
        return ByteArrayOutputStream().also { software.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, it) }.toByteArray()
    }

    private companion object {
        /** The preview of a JPEG sits in its first block of data, which can be up to 64 KB. */
        const val HeadBytes = 128 * 1024
        const val MinEmbeddedEdge = 100
        const val GoodEmbeddedEdge = 240
        const val MaxPhotoBytes = 150L * 1024 * 1024
        const val ReservedBytes = 100L * 1024 * 1024
        val Unusable = RemoteThumbnail(ByteArray(0), full = true, dateRead = true)
    }
}

/** The part of a preview that has the shape of its photo. */
internal object RemotePreviewCut {
    fun of(width: Int, height: Int, photoWidth: Int, photoHeight: Int): Pair<Int, Int> {
        if (photoWidth <= 0 || photoHeight <= 0) return width to height
        val shape = photoWidth.toDouble() / photoHeight
        val now = width.toDouble() / height
        return when {
            // The size of the preview is rounded, and some photos say their size wrong.
            kotlin.math.abs(now / shape - 1) < 0.02 || now / shape !in 0.4..2.5 -> width to height
            now > shape -> (height * shape).toInt().coerceIn(1, width) to height
            else -> width to (width / shape).toInt().coerceIn(1, height)
        }
    }
}
