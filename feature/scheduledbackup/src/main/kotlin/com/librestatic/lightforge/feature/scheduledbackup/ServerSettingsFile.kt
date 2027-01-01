package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteConnection
import com.librestatic.lightforge.core.remotestorage.RemoteDigest
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * The settings file that stays beside the copies on a server. Its name tells its content, so one that did not
 * change is found there and not sent again, and nothing on the server is ever written over.
 */
object ServerSettingsFile {
    private val Name = Regex("lightforge-settings-[0-9a-f]{16}\\.json")

    fun name(content: ByteArray): String = "lightforge-settings-" + sha256(content).take(16) + ".json"

    fun isOne(name: String): Boolean = Name.matches(name)

    /** At most this many files, the newest ones, are offered to choose from. */
    private const val MaxChoices = 10

    /**
     * The settings files among [files], each a name and when it was written, newest first. [own] is the name of the
     * file this phone sent last.
     */
    fun found(files: List<Pair<String, Long>>, own: String?): List<ServerSettingsEntry> =
        files.filter { isOne(it.first) }
            .sortedByDescending { it.second }
            .take(MaxChoices)
            .map { ServerSettingsEntry(it.first, it.second, fromThisPhone = it.first == own) }

    /**
     * The most useful one first: a file with no servers or favorites goes after the others, then the newest wins.
     * Nothing is chosen on the person's behalf, because an old phone's file can be older than what this one has.
     */
    fun ordered(choices: List<ServerSettingsChoice>): List<ServerSettingsChoice> =
        choices.sortedWith(
            compareByDescending<ServerSettingsChoice> { it.servers > 0 || it.favorites > 0 }
                .thenByDescending { it.file.modifiedMillis },
        )

    internal fun sha256(content: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
}

/** A settings file found on a server. */
data class ServerSettingsEntry(val name: String, val modifiedMillis: Long, val fromThisPhone: Boolean)

/** A settings file together with what it holds. */
data class ServerSettingsChoice(val file: ServerSettingsEntry, val servers: Int, val albums: Int, val favorites: Int)

/**
 * Sends the settings file of this phone. [sent] keeps the name of the last one; [content] writes the file as it
 * would be now, without passwords or keys, or null when there is nothing to send.
 */
class ServerSettingsUpload(private val sent: File, private val content: suspend () -> ByteArray?) {
    /** The earlier file of this phone is only noted in [unfinished], to be removed once the new one is there. */
    suspend fun send(connection: RemoteConnection, unfinished: UnfinishedUploads?) {
        val bytes = content() ?: return
        val name = ServerSettingsFile.name(bytes)
        // It may still be noted for removal from before the settings came back to what they were.
        unfinished?.remove(listOf(name))
        val previous = if (sent.isFile) sent.readText() else null
        if (connection.stat(name)?.size != bytes.size.toLong()) {
            val staging = ".lightforge-bk-${UUID.randomUUID()}.partial"
            unfinished?.add(listOf(staging))
            connection.createExclusive(staging).use {
                it.write(bytes)
                it.flush()
            }
            connection.publishNoReplace(staging, name, RemoteDigest(bytes.size.toLong(), ServerSettingsFile.sha256(bytes)))
            unfinished?.remove(listOf(staging))
        }
        if (previous != name) {
            previous?.takeIf(ServerSettingsFile::isOne)?.let { unfinished?.add(listOf(it)) }
            atomicWrite(sent, name)
        }
    }
}
