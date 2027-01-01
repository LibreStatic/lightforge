package com.librestatic.lightforge

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.librestatic.lightforge.core.frameinterpolation.VideoFrameReader
import com.librestatic.lightforge.core.mediastore.MediaWriteSpec
import com.librestatic.lightforge.core.mediastore.PendingMediaWriter
import com.librestatic.lightforge.core.mediastore.frameStillDateTakenMillis
import com.librestatic.lightforge.core.mediastore.frameStillDisplayName
import com.librestatic.lightforge.core.mediastore.parseIso6709Location
import com.librestatic.lightforge.core.mediastore.writeFrameStillExif
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.viewer.ownVideo
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where a still goes and what it inherits from the video it was taken from. */
data class VideoFrameSource(
    val uri: Uri,
    val displayName: String,
    val volumeName: String,
    val relativePath: String,
    val dateTakenMillis: Long,
    /** Library dimensions; only used to avoid downscaling, 0 means unknown. */
    val width: Int = 0,
    val height: Int = 0,
)

sealed interface VideoFrameSaveResult {
    /** [key] is the new item's library key (null when its URI is not a MediaStore row URI). */
    data class Saved(
        val uri: Uri,
        val displayName: String,
        val dateTakenMillis: Long,
        val key: com.librestatic.lightforge.core.model.MediaKey?,
    ) : VideoFrameSaveResult

    data class Failed(val reason: Throwable?) : VideoFrameSaveResult
}

/**
 * Decodes the frame of a (public) video at a position with [VideoFrameReader], encodes it as a
 * full-resolution JPEG, copies date taken (+ offset) and GPS into its EXIF and publishes it next to
 * the video. The reader tone-maps HDR to SDR and applies the rotation, so nothing is rotated here.
 */
class VideoFrameSaver(private val context: Context) {
    suspend fun save(source: VideoFrameSource, positionMs: Long): VideoFrameSaveResult = withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "video-frame-${System.nanoTime()}.jpg")
        try {
            val longEdge = maxOf(source.width, source.height).takeIf { it > 0 } ?: MaxLongEdge
            val frame: Bitmap = VideoFrameReader(context, source.uri, maxLongEdge = longEdge, own = context.ownVideo(source.uri)).use { reader ->
                reader.frameAt(positionMs.coerceAtLeast(0L))
            } ?: return@withContext VideoFrameSaveResult.Failed(null)
            try {
                temp.outputStream().use { check(frame.compress(Bitmap.CompressFormat.JPEG, 95, it)) { "JPEG encode failed" } }
            } finally {
                frame.recycle()
            }
            val dateTaken = frameStillDateTakenMillis(source.dateTakenMillis, positionMs)
            writeFrameStillExif(temp, dateTaken, readLocation(source.uri))
            val name = frameStillDisplayName(source.displayName, positionMs)
            val published = PendingMediaWriter(context.contentResolver).publishFile(
                temp,
                MediaWriteSpec(source.volumeName, MediaKind.Image, name, "image/jpeg", source.relativePath),
            )
            val key = runCatching {
                com.librestatic.lightforge.core.model.MediaKey(
                    published.uri.pathSegments.first(), android.content.ContentUris.parseId(published.uri),
                )
            }.getOrNull()
            VideoFrameSaveResult.Saved(published.uri, name, dateTaken, key)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            VideoFrameSaveResult.Failed(failure)
        } finally {
            temp.delete()
        }
    }

    private fun readLocation(uri: Uri): Pair<Double, Double>? = runCatching {
        val own = context.ownVideo(uri)
        try {
            MediaMetadataRetriever().use { retriever ->
                own?.let(retriever::setDataSource) ?: retriever.setDataSource(context, uri)
                parseIso6709Location(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
            }
        } finally {
            own?.close()
        }
    }.getOrNull()

    private companion object {
        const val MaxLongEdge = 16_384
    }
}
