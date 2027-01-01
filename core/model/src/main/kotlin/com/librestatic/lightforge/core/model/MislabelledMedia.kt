package com.librestatic.lightforge.core.model

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Files whose name ending says "video" for a photo, or "photo" for a video. Android's media index types a file by
 * its ending, so it lists them as the other kind. The library shows them as what they are; Android's entry and
 * address stay as they are. What was read from each file is kept here, for that version of the file.
 */
object MislabelledMedia {
    data class Entry(
        val volumeName: String,
        val mediaStoreId: Long,
        /** What the file is. Android lists it as the other kind. */
        val kind: MediaKind,
        val mimeType: String,
        val width: Int,
        val height: Int,
        val durationMillis: Long,
        /** The version of the file these details were read from. */
        val sizeBytes: Long,
        val dateModifiedSeconds: Long,
    )

    private var store: File? = null
    private var entries: HashMap<Long, Entry>? = null

    /** Where the entries are kept between runs. Nothing is read until the first question. */
    @Synchronized
    fun install(file: File) {
        if (store == file) return
        store = file
        entries = null
    }

    /** MediaStore ids are unique across volumes; [volumeName] "external" stands for any of them. */
    @Synchronized
    fun find(volumeName: String, mediaStoreId: Long): Entry? =
        loaded()[mediaStoreId]?.takeIf { volumeName == it.volumeName || volumeName == "external" }

    /** The kind whose Android collection holds an item the library treats as [kind]. */
    fun indexKind(volumeName: String, mediaStoreId: Long, kind: MediaKind): MediaKind =
        when (find(volumeName, mediaStoreId)?.kind) {
            null -> kind
            MediaKind.Image -> MediaKind.Video
            MediaKind.Video -> MediaKind.Image
        }

    /**
     * Whether Android's address for an item is in its video collection, when the library treats it as a video
     * ([video]) or a photo. Every typed address of an existing item goes through this.
     */
    fun indexedAsVideo(volumeName: String, mediaStoreId: Long, video: Boolean): Boolean =
        indexKind(volumeName, mediaStoreId, if (video) MediaKind.Video else MediaKind.Image) == MediaKind.Video

    @Synchronized
    fun put(entry: Entry) {
        if (loaded().put(entry.mediaStoreId, entry) != entry) save()
    }

    @Synchronized
    fun remove(mediaStoreId: Long) {
        if (loaded().remove(mediaStoreId) != null) save()
    }

    private fun loaded(): HashMap<Long, Entry> = entries ?: HashMap<Long, Entry>().also { map ->
        entries = map
        try {
            store?.takeIf(File::exists)?.forEachLine { line -> parse(line)?.let { map[it.mediaStoreId] = it } }
        } catch (_: IOException) {
            // The files are simply read again.
        }
    }

    private fun parse(line: String): Entry? {
        val part = line.split('\t')
        if (part.size != 9) return null
        return Entry(
            part[0],
            part[1].toLongOrNull() ?: return null,
            MediaKind.entries.firstOrNull { it.name == part[2] } ?: return null,
            part[3],
            part[4].toIntOrNull() ?: return null,
            part[5].toIntOrNull() ?: return null,
            part[6].toLongOrNull() ?: return null,
            part[7].toLongOrNull() ?: return null,
            part[8].toLongOrNull() ?: return null,
        )
    }

    private fun save() {
        val file = store ?: return
        val next = File(file.path + ".new")
        try {
            val text = entries.orEmpty().values.joinToString("") {
                listOf(
                    it.volumeName, it.mediaStoreId, it.kind.name, it.mimeType, it.width, it.height,
                    it.durationMillis, it.sizeBytes, it.dateModifiedSeconds,
                ).joinToString("\t", postfix = "\n")
            }
            // On the disk before it takes the old one's place, so a crash leaves one of the two whole.
            FileOutputStream(next).use { out ->
                out.write(text.toByteArray())
                out.fd.sync()
            }
            if (!next.renameTo(file)) throw IOException("Could not replace $file")
        } catch (failed: IOException) {
            next.delete()
            // What is lost here is written again from the library index on the next run.
            Logger.getLogger("MislabelledMedia").log(Level.WARNING, "Not saved", failed)
        }
    }
}
