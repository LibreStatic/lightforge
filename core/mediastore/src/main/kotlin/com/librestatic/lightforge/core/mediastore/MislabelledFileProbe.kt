package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.MediaHeader
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.MislabelledMedia
import java.io.IOException

/**
 * A photo named like a video, or the other way round, is listed by MediaProvider with no size and no duration.
 * Only such rows are looked at: the start of the file says what it is. A file that is neither, or that cannot be
 * decoded as what it begins as, is left as Android lists it, so it keeps the message for damaged files.
 */
internal class MislabelledFileProbe(private val resolver: ContentResolver) {
    private val videoProbe = UnindexedVideoProbe(resolver)

    fun complete(record: MediaStoreRecord, onUnreadable: () -> Unit = {}): MediaStoreRecord {
        val suspicious = record.width <= 0 || record.height <= 0 ||
            (record.kind == MediaKind.Video && record.durationMillis <= 0)
        if (!suspicious || MislabelledMedia.find(record.key.volumeName, record.key.mediaStoreId) != null) return record
        val uri = MediaStoreUriFactory.uriFor(record.key)
        return try {
            var size = 0L
            val head = resolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                size = descriptor.statSize
                val buffer = ByteArray(MediaHeader.Bytes)
                // Not closed here: closing the stream would close the descriptor twice.
                val read = java.io.FileInputStream(descriptor.fileDescriptor).read(buffer)
                if (read <= 0) ByteArray(0) else buffer.copyOf(read)
            } ?: return record.also { onUnreadable() }
            // Without parameters: an animated WebP is told apart by a name Android does not know.
            val mime = MediaHeader.mimeType(head, "")?.substringBefore(';') ?: return record
            val kind = when {
                mime.startsWith("image/") -> MediaKind.Image
                mime.startsWith("video/") -> MediaKind.Video
                else -> return record
            }
            if (kind == record.kind) return record
            val found = if (kind == MediaKind.Image) picture(record, uri) else video(record, onUnreadable)
            if (found == null || found.width <= 0 || found.height <= 0) return record
            MislabelledMedia.put(
                MislabelledMedia.Entry(
                    record.key.volumeName, record.key.mediaStoreId, kind, mime, found.width, found.height,
                    found.durationMillis, size, record.dateModifiedSeconds,
                ),
            )
            found.copy(mimeType = mime, orientationDegrees = 0)
        } catch (_: IOException) {
            record.also { onUnreadable() }
        } catch (denied: SecurityException) {
            throw denied
        } catch (_: RuntimeException) {
            record.also { onUnreadable() }
        }
    }

    /** The size the photo is shown at: its EXIF rotation is already applied. */
    private fun picture(record: MediaStoreRecord, uri: Uri): MediaStoreRecord? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openFileDescriptor(uri, "r")?.use {
            BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val turned = resolver.openInputStream(uri)?.use { input ->
            ExifInterface(input).rotationDegrees % 180 != 0
        } ?: false
        return record.copy(
            kind = MediaKind.Image,
            width = if (turned) bounds.outHeight else bounds.outWidth,
            height = if (turned) bounds.outWidth else bounds.outHeight,
            durationMillis = 0,
        )
    }

    private fun video(record: MediaStoreRecord, onUnreadable: () -> Unit): MediaStoreRecord =
        videoProbe.complete(
            record.copy(kind = MediaKind.Video, width = 0, height = 0, durationMillis = 0), onUnreadable,
        )
}

/**
 * The record as the library shows it: a mislabelled file that has not changed since it was read takes what was
 * found then, so it is not opened again. Anything else about it may have moved on (favourite, trash, folder).
 */
internal fun MediaStoreRecord.asWhatItIs(): MediaStoreRecord {
    val found = MislabelledMedia.find(key.volumeName, key.mediaStoreId) ?: return this
    if (found.sizeBytes != sizeBytes || found.dateModifiedSeconds != dateModifiedSeconds || found.kind == kind) {
        MislabelledMedia.remove(key.mediaStoreId)
        return this
    }
    return copy(
        kind = found.kind,
        mimeType = found.mimeType,
        width = found.width,
        height = found.height,
        durationMillis = found.durationMillis,
        orientationDegrees = 0,
        isAnimated = AnimatedImageSniffer.isAnimatedByMime(found.mimeType),
    )
}

/** [android.content.ClipData.newUri], which asks Android for the type, with the real one for a mislabelled file. */
fun ContentResolver.mediaClip(label: CharSequence?, uri: Uri): android.content.ClipData =
    mislabelledType(uri)?.let { android.content.ClipData(label, arrayOf(it), android.content.ClipData.Item(uri)) }
        ?: android.content.ClipData.newUri(this, label, uri)

/** What the file is, which for a mislabelled one is not what [ContentResolver.getType] says. */
fun ContentResolver.libraryType(uri: Uri): String? = mislabelledType(uri) ?: getType(uri)

/** The real MIME type of a MediaStore item whose name says the other kind; null for every other address. */
fun ContentResolver.mislabelledType(uri: Uri): String? {
    if (uri.authority != android.provider.MediaStore.AUTHORITY) return null
    val volume = uri.pathSegments.firstOrNull() ?: return null
    val id = uri.lastPathSegment?.toLongOrNull() ?: return null
    return MislabelledMedia.find(volume, id)?.mimeType
}
