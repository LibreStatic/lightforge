package com.librestatic.lightforge

import android.util.Log
import com.librestatic.lightforge.core.preferences.VideoResumePolicy
import java.io.File
import java.io.IOException

/**
 * Where the videos of servers were left. The library keeps the ones of the device by their number, which these do not
 * have, so they go by the key of the file: a file that changes on the server is another one and starts over. The key says
 * nothing about the server or the folder. Blocking.
 */
internal class ServerVideoPositions(private val file: File) {
    private class Left(val positionMillis: Long, val durationMillis: Long)

    /** The one seen last goes last. */
    private val left by lazy { read() }

    @Synchronized
    fun restored(key: String, durationMillis: Long): Long {
        val saved = left[key] ?: return 0
        return VideoResumePolicy.restoredPosition(true, saved.positionMillis, saved.durationMillis, durationMillis) ?: 0
    }

    /** Forgets it when [remember] is off, or when it is too near the start or the end to be worth going back to. */
    @Synchronized
    fun save(key: String, positionMillis: Long, durationMillis: Long, remember: Boolean) {
        val before = left.remove(key)
        if (VideoResumePolicy.shouldPersist(remember, positionMillis, durationMillis)) left[key] = Left(positionMillis, durationMillis)
        else if (before == null) return
        while (left.size > Most) left.remove(left.keys.first())
        write()
    }

    /** One line for each: position, length and key, which is a hash and has no spaces or line ends. */
    private fun read(): LinkedHashMap<String, Left> {
        val found = LinkedHashMap<String, Left>()
        if (!file.isFile) return found
        try {
            for (line in file.readLines()) {
                val parts = line.split(' ', limit = 3)
                // A damaged line only loses the place of that video.
                val position = parts[0].toLongOrNull() ?: continue
                val duration = parts.getOrNull(1)?.toLongOrNull() ?: continue
                found[parts.getOrNull(2) ?: continue] = Left(position, duration)
            }
        } catch (error: IOException) {
            Log.w("RemoteAlbums", "The positions of the videos could not be read", error)
        }
        return found
    }

    private fun write() {
        val all = left.entries.joinToString("\n") { (key, it) -> "${it.positionMillis} ${it.durationMillis} $key" }
        try {
            file.parentFile?.mkdirs()
            val next = File(file.parentFile, file.name + ".new")
            next.writeText(all)
            if (!next.renameTo(file)) throw IOException("Could not replace the file")
        } catch (error: IOException) {
            // Not worth telling: the video starts from the beginning next time.
            Log.w("RemoteAlbums", "The position of a video could not be saved", error)
        }
    }

    private companion object {
        const val Most = 500
    }
}
