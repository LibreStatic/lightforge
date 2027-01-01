package com.librestatic.lightforge.feature.remotealbums

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * A small picture of a remote photo or video. An empty [image] records that the file has no usable picture,
 * so it is not downloaded again only to fail again.
 */
class RemoteThumbnail(
    val image: ByteArray,
    /** False for the tiny preview that cameras put inside a photo; replaced when the photo is looked at. */
    val full: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    val durationMillis: Long = 0,
    /** When it was taken, from the file itself; null when it does not say, or when [dateRead] is false. */
    val takenMillis: Long? = null,
    /** False for the ones saved before the date was read, up to version 252. */
    val dateRead: Boolean = false,
) {
    val isEmpty: Boolean
        get() = image.isEmpty()
}

/** Thumbnails on disk, within the limit of [cache]. */
class RemoteThumbnailStore(
    private val directory: File,
    private val cache: RemoteCache,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    init {
        cache.keep(RemoteSaved.Thumbnails, directory)
    }

    /** False while nothing new is saved. */
    fun takes(thumbnail: RemoteThumbnail): Boolean = cache.takes(thumbnail.image.size.toLong())

    fun has(ref: RemoteMediaRef): Boolean = file(ref).isFile

    fun read(ref: RemoteMediaRef): RemoteThumbnail? {
        val file = file(ref)
        if (!file.isFile) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val version = input.readInt()
                if (version !in FirstVersion..Version) throw IOException("Unknown format")
                val full = input.readBoolean()
                val width = input.readInt()
                val height = input.readInt()
                val duration = input.readLong()
                val dateRead = version >= DateVersion && input.readBoolean()
                val taken = if (version >= DateVersion) input.readLong().takeIf { it != NoDate } else null
                val image = ByteArray(input.readInt().also { if (it !in 0..MaxImageBytes) throw IOException("Damaged") })
                input.readFully(image)
                RemoteThumbnail(image, full, width, height, duration, taken, dateRead)
            }
                .also { cache.seen(listOf(file)) }
        } catch (_: IOException) {
            delete(file)
            null
        }
    }

    /** [RemoteThumbnail.takenMillis] without reading the picture: a folder asks for all of its files at once. */
    fun taken(ref: RemoteMediaRef): Long? =
        try {
            DataInputStream(file(ref).inputStream().buffered(64)).use { input ->
                if (input.readInt() != Version) return null
                input.skipBytes(1 + 4 + 4 + 8 + 1)
                input.readLong().takeIf { it != NoDate }
            }
        } catch (_: IOException) {
            null
        }

    fun write(ref: RemoteMediaRef, thumbnail: RemoteThumbnail) {
        require(thumbnail.image.size <= MaxImageBytes)
        val file = file(ref)
        file.parentFile!!.mkdirs()
        val next = File.createTempFile("thumb", "." + RemoteCache.Writing, file.parentFile)
        try {
            DataOutputStream(next.outputStream().buffered()).use {
                it.writeInt(Version)
                it.writeBoolean(thumbnail.full)
                it.writeInt(thumbnail.width)
                it.writeInt(thumbnail.height)
                it.writeLong(thumbnail.durationMillis)
                it.writeBoolean(thumbnail.dateRead)
                it.writeLong(thumbnail.takenMillis ?: NoDate)
                it.writeInt(thumbnail.image.size)
                it.write(thumbnail.image)
            }
            next.setLastModified(now())
            val added =
                synchronized(lock) {
                    val before = file.length()
                    val length = next.length()
                    if (!next.renameTo(file)) throw IOException("Could not save the thumbnail")
                    length - before
                }
            cache.saved(RemoteSaved.Thumbnails, ref.key, added)
        } finally {
            next.delete()
        }
    }

    fun forgetConnection(connectionId: String) = cache.remove(connectionDirectory(connectionId))

    fun file(ref: RemoteMediaRef) = File(connectionDirectory(ref.connectionId), ref.key)

    private fun delete(file: File) {
        val length = file.length()
        if (file.delete()) cache.saved(RemoteSaved.Thumbnails, file.name, -length)
    }

    private fun connectionDirectory(connectionId: String) = File(directory, remoteKey(connectionId))

    private companion object {
        /** The same without the date: those pictures are still good. */
        const val FirstVersion = 1
        const val DateVersion = 2
        const val Version = 2
        const val NoDate = Long.MIN_VALUE
        const val MaxImageBytes = 4 * 1024 * 1024
    }
}
