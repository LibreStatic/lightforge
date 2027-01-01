package com.librestatic.lightforge

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.CancellationSignal
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import com.librestatic.lightforge.feature.scheduledbackup.PhonePhoto
import com.librestatic.lightforge.feature.scheduledbackup.ServerCopy
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Small pictures of what a server holds: from the phone when the photo is still there, else the one
 * inside the file, else the file itself when it is not too large. Kept in the cache of the app.
 */
internal class ServerPictures(private val context: Context) {
    private val memory = LruCache<String, ImageBitmap>(200)
    private val decoder = NativeImageDecoder(context)
    private val cache = File(context.cacheDir, "server-pictures")

    suspend fun onPhone(photo: PhonePhoto): ImageBitmap? =
        picture("phone:${photo.id}") { fromPhone(photo.id, photo.isVideo) }

    suspend fun onServer(session: ServerSession, copy: ServerCopy): ImageBitmap? =
        picture("${session.profile.id}:${copy.remoteName}") { key ->
            if (nameOnPhone(copy.mediaStoreId) == copy.name) {
                runCatching { fromPhone(copy.mediaStoreId, copy.isVideo) }.getOrNull()?.let { return@picture it }
            }
            val file = File(cache, MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })
            if (file.isFile) BitmapFactory.decodeFile(file.path)?.let { return@picture it }
            val path = RemotePath.parse(session.profile.root).child(copy.remoteName)
            session.use { it.open(path).use { source -> fromServer(source, copy) } }?.also { save(it, file) }
        }

    private suspend fun picture(key: String, load: suspend (String) -> Bitmap?): ImageBitmap? {
        memory[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                load(key)?.asImageBitmap()?.also { memory.put(key, it) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ensureActive()
                null // The tile keeps its icon.
            }
        }
    }

    private fun fromPhone(id: Long, video: Boolean): Bitmap {
        val collection = if (com.librestatic.lightforge.core.model.MislabelledMedia.indexedAsVideo("external", id, video)) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        return decoder.thumbnail(ContentUris.withAppendedId(collection, id), Size(Side, Side), CancellationSignal())
    }

    private fun nameOnPhone(id: Long): String? =
        context.contentResolver
            .query(
                ContentUris.withAppendedId(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), id),
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    private fun fromServer(source: RemoteReadable, copy: ServerCopy): Bitmap? {
        if (copy.isVideo) return frame(source)
        val head = source.bytes(minOf(source.size, HeadBytes).toInt())
        inside(head)?.let { return it }
        if (source.size > WholeBytes) return null
        val whole = if (head.size.toLong() == source.size) head else source.bytes(source.size.toInt())
        return runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(whole))) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val scale = max(info.size.width, info.size.height).toFloat() / Side
                    if (scale > 1) {
                        decoder.setTargetSize((info.size.width / scale).toInt().coerceAtLeast(1), (info.size.height / scale).toInt().coerceAtLeast(1))
                    }
                }
            }
            .getOrNull()
    }

    /** The preview that cameras leave inside the photo, turned the way the photo is seen. */
    private fun inside(head: ByteArray): Bitmap? =
        runCatching {
                val exif = ExifInterface(ByteArrayInputStream(head))
                val small = exif.thumbnailBitmap ?: return null
                val turn =
                    when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                if (turn == 0f) small
                else Bitmap.createBitmap(small, 0, 0, small.width, small.height, android.graphics.Matrix().apply { postRotate(turn) }, true)
            }
            .getOrNull()

    private fun frame(source: RemoteReadable): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(
                object : MediaDataSource() {
                    override fun getSize() = source.size

                    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
                        if (position >= source.size) -1 else source.read(position, buffer, offset, size)

                    override fun close() = Unit
                }
            )
            retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, Side, Side)
        } catch (_: RuntimeException) {
            null
        } finally {
            retriever.release()
        }
    }

    private fun RemoteReadable.bytes(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var at = 0
        while (at < count) {
            val read = read(at.toLong(), bytes, at, count - at)
            if (read <= 0) break
            at += read
        }
        return if (at == count) bytes else bytes.copyOf(at)
    }

    private fun save(bitmap: Bitmap, file: File) {
        runCatching {
            cache.mkdirs()
            val part = File(cache, file.name + ".part")
            part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            part.renameTo(file)
        }
    }

    private companion object {
        const val Side = 320
        const val HeadBytes = 256L * 1024
        const val WholeBytes = 24L * 1024 * 1024
    }
}

/** A picture that arrives when it can, over a plate that already has its place. */
@Composable
internal fun ServerPicturePlate(key: Any, video: Boolean, modifier: Modifier, load: suspend () -> ImageBitmap?) {
    val picture by produceState<ImageBitmap?>(null, key) { value = load() }
    Surface(
        modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Box(contentAlignment = Alignment.Center) {
            picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: Icon(if (video) GalleryIcons.Video else GalleryIcons.Image, null)
        }
    }
}
