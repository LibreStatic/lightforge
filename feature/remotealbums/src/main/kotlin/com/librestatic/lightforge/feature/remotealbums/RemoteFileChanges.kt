package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.IOException
import java.io.InputStream
import java.util.UUID

class RemoteUpload(
    val name: String,
    /** -1 when unknown. */
    val size: Long,
    val modifiedMillis: Long,
    val open: () -> InputStream,
)

/**
 * Everything that writes on the server. An upload never replaces a file. The other changes need the setting
 * that allows them. Blocking.
 */
class RemoteFileChanges(
    private val sessions: RemoteSessions,
    private val changesAllowed: (connectionId: String) -> Boolean,
) {
    /**
     * Sends one file and returns the name it got. Until it is complete it has a hidden temporary name, so
     * nobody sees half a photo; [onProgress] gets the bytes sent and stops the upload by throwing.
     */
    fun upload(connectionId: String, folder: RemotePath, upload: RemoteUpload, onProgress: (Long) -> Unit): String {
        // Repeatable, and leaves a connection that is known to work.
        val taken = sessions.use(connectionId, task = changing(folder)) { it.list(folder) }.items.mapTo(mutableSetOf()) { it.name.lowercase() }
        return sessions.lease(connectionId, large = true, task = changing(folder)).use { lease ->
            val browser = lease.browser
            val staging = folder.child("$StagingPrefix${UUID.randomUUID()}.part")
            var created = false
            try {
                var sent = 0L
                upload.open().use { input ->
                    browser.create(staging).use { output ->
                        created = true
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            onProgress(sent)
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            sent += read
                        }
                    }
                }
                if (upload.size >= 0 && sent != upload.size) throw IOException("The file changed while it was sent")
                val stored = browser.stat(staging)
                if (stored == null || stored.size != sent) throw RemoteStorageException(RemoteFailure.CONNECTION)
                val name = publish(browser, staging, folder, safeName(upload.name), taken)
                created = false
                if (upload.modifiedMillis > 0) {
                    runCatching { browser.setModified(folder.child(name), upload.modifiedMillis) }
                }
                onProgress(sent)
                name
            } finally {
                if (created) discard(connectionId, browser, staging)
            }
        }
    }

    private fun publish(
        browser: RemoteBrowser,
        staging: RemotePath,
        folder: RemotePath,
        name: String,
        taken: MutableSet<String>,
    ): String {
        repeat(20) {
            val free = freeName(name, taken)
            try {
                browser.move(staging, folder.child(free))
                return free
            } catch (error: RemoteStorageException) {
                if (error.failure != RemoteFailure.ALREADY_EXISTS) throw error
                taken += free.lowercase()
            }
        }
        throw RemoteStorageException(RemoteFailure.ALREADY_EXISTS)
    }

    /** Only ever the temporary file this upload created. */
    private fun discard(connectionId: String, browser: RemoteBrowser, staging: RemotePath) {
        runCatching { browser.delete(staging, directory = false) }
            .onFailure {
                if (!browser.connected) {
                    runCatching { sessions.use(connectionId, repeatable = false, task = changing(staging.parent)) { it.delete(staging, directory = false) } }
                }
            }
    }

    private fun changing(folder: RemotePath?) = RemoteTask(RemoteActivity.Changes, folder)

    fun createFolder(connectionId: String, parent: RemotePath, name: String) {
        requireChanges(connectionId)
        sessions.use(connectionId, repeatable = false, task = changing(parent)) { it.createFolder(parent.child(name)) }
    }

    /** Fails instead of replacing when something already has [name]. */
    fun rename(connectionId: String, path: RemotePath, name: String): RemotePath {
        requireChanges(connectionId)
        val target = path.parent!!.child(name)
        if (target != path) sessions.use(connectionId, repeatable = false, task = changing(path.parent)) { it.move(path, target) }
        return target
    }

    fun move(@Suppress("UNUSED_PARAMETER") pass: RemoteDestructiveLock.Pass, connectionId: String, path: RemotePath, folder: RemotePath) {
        requireChanges(connectionId)
        // A folder cannot go inside itself.
        if (path.contains(folder)) throw RemoteStorageException(RemoteFailure.INVALID_PATH)
        sessions.use(connectionId, repeatable = false, task = changing(path.parent)) { it.move(path, folder.child(path.name)) }
    }

    /** For good: servers have no trash. Folders are only deleted when they are empty. */
    fun delete(@Suppress("UNUSED_PARAMETER") pass: RemoteDestructiveLock.Pass, connectionId: String, path: RemotePath, directory: Boolean) {
        requireChanges(connectionId)
        sessions.use(connectionId, repeatable = false, task = changing(path.parent)) { it.delete(path, directory) }
    }

    private fun requireChanges(connectionId: String) {
        if (!changesAllowed(connectionId)) throw RemoteStorageException(RemoteFailure.PERMISSION)
    }

    companion object {
        internal const val StagingPrefix = ".lightforge-"
        private const val MaxNameLength = 200

        /** "photo.jpg", then "photo (1).jpg"; [taken] holds lowercase names because some servers ignore case. */
        fun freeName(name: String, taken: Set<String>): String {
            if (name.lowercase() !in taken) return name
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            return generateSequence(1) { it + 1 }
                .map { "${name.substring(0, dot)} ($it)${name.substring(dot)}" }
                .first { it.lowercase() !in taken }
        }

        /** Replaces what Windows and some servers refuse in a name. */
        fun safeName(name: String): String {
            val clean =
                name.map { if (it.code < 32 || it.code == 127 || it in "/\\:*?\"<>|") '_' else it }
                    .joinToString("")
                    .trim(' ', '.')
            if (clean.length <= MaxNameLength) return clean.ifEmpty { "file" }
            val extension = clean.substringAfterLast('.', "").take(10)
            return clean.take(MaxNameLength - extension.length - 1).trimEnd(' ', '.') + "." + extension
        }
    }
}
