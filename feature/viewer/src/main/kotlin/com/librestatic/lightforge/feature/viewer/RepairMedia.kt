package com.librestatic.lightforge.feature.viewer

import android.content.ContentValues
import android.content.Context
import android.media.MediaDataSource
import android.net.Uri
import android.provider.MediaStore
import com.librestatic.lightforge.core.model.ServerReads
import java.io.Closeable
import java.io.IOException
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class RepairConnectionError(cause: Exception) : IOException(cause)
internal class RepairSpaceError : IOException()

internal inline fun <T> readRepairServer(block: () -> T): T = try {
    block()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    throw RepairConnectionError(e)
}

/** Keep server reads inside the app. Never open our own proxy file descriptor. */
internal class RepairInput(context: Context, uri: Uri, private val checkActive: () -> Unit) :
    Mp4Repair.Source, Closeable {
    private val remote = readRepairServer { context.ownVideo(uri) }
    val serverReads get() = remote as? ServerReads
    private val local = if (remote == null) {
        context.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException()
    } else null
    private val length = try {
        if (remote != null) readRepairServer { remote.size } else local!!.length
    } catch (error: Exception) {
        close()
        throw error
    }
    private val cache = ByteArray(256 * 1024)
    private var start = -1L
    private var count = 0

    override fun size(): Long = length

    @Synchronized
    override fun read(position: Long, dest: ByteArray, offset: Int, length: Int) {
        checkActive()
        if (position < 0 || length < 0 || position > size() - length) throw IOException()
        var copied = 0
        while (copied < length) {
            val at = position + copied
            if (at < start || at >= start + count) {
                val limit = minOf(cache.size.toLong(), size() - at).toInt()
                count = 0
                start = at
                val n = if (remote != null) readRepairServer {
                    remote.readAt(at, cache, 0, limit).also { if (it <= 0) throw IOException() }
                } else Os.pread(local!!.fileDescriptor, cache, 0, limit, local.startOffset + at)
                if (n <= 0) throw IOException()
                count = n
                checkActive()
            }
            val index = (at - start).toInt()
            val n = minOf(length - copied, count - index)
            cache.copyInto(dest, offset + copied, index, index + n)
            copied += n
        }
    }

    override fun close() {
        remote?.close()
        local?.close()
    }
}

/** The repair session owns both inputs across seeks and player reopenings. */
internal class RepairPlayback(private val source: Mp4Repair.Source, private val meter: ServerReads?) {
    fun open(): MediaDataSource {
        val reads = meter ?: return RepairView(source)
        val bytes = reads.serverBytes
        val nanos = reads.serverNanos
        return object : RepairView(source), ServerReads {
            override val serverBytes get() = reads.serverBytes - bytes
            override val serverNanos get() = reads.serverNanos - nanos
        }
    }
}

private open class RepairView(private val source: Mp4Repair.Source) : MediaDataSource() {
    override fun getSize() = source.size()
    override fun close() = Unit
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (position < 0 || position >= getSize()) return -1
        val length = minOf(size.toLong(), getSize() - position).toInt()
        try {
            source.read(position, buffer, offset, length)
        } catch (e: Exception) {
            throw IOException(e)
        }
        return length
    }
}

internal suspend fun saveRepair(context: Context, source: Mp4Repair.Source) = withContext(Dispatchers.IO) {
    val size = source.size()
    require(size > 0)
    val volume = android.os.Environment.getExternalStorageDirectory()
    if (size > android.os.StatFs(volume.absolutePath).availableBytes) throw RepairSpaceError()
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "Recovered_${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Lightforge")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException()
    try {
        val buffer = ByteArray(256 * 1024)
        (resolver.openOutputStream(uri) ?: throw IOException()).use { out ->
            var position = 0L
            while (position < size) {
                currentCoroutineContext().ensureActive()
                val n = minOf(size - position, buffer.size.toLong()).toInt()
                source.read(position, buffer, 0, n)
                out.write(buffer, 0, n)
                position += n
            }
        }
        currentCoroutineContext().ensureActive()
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        check(resolver.update(uri, values, null, null) == 1)
        uri
    } catch (error: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        throw error
    }
}
