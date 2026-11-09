package com.librestatic.lightforge.core.mediastore

import android.util.Base64
import com.librestatic.lightforge.core.model.MediaKey
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** The XMP packet one JPEG held before a "write to file" batch ([previousPacket] null: it had none). */
class XmpEditJournalEntry(val key: MediaKey, val previousPacket: ByteArray?) {
    override fun equals(other: Any?): Boolean {
        if (other !is XmpEditJournalEntry || key != other.key) return false
        val mine = previousPacket
        val theirs = other.previousPacket
        return if (mine == null) theirs == null else theirs != null && mine.contentEquals(theirs)
    }

    override fun hashCode() = 31 * key.hashCode() + (previousPacket?.contentHashCode() ?: 0)
}

data class XmpEditBatch(val id: String, val createdAtMillis: Long, val entries: List<XmpEditJournalEntry>)

/** One JSON file per batch (`<id>.json`) in [directory], written atomically like [DateEditJournal]. */
class XmpEditJournal(private val directory: File) {
    fun write(batch: XmpEditBatch) {
        require(batch.id.matches(idPattern)) { "Invalid batch id" }
        directory.mkdirs()
        val temp = File(directory, "${batch.id}.json.tmp")
        temp.writeText(encode(batch).toString())
        if (!temp.renameTo(fileFor(batch.id))) {
            temp.delete()
            throw java.io.IOException("Could not persist the XMP edit journal")
        }
    }

    fun read(id: String): XmpEditBatch? {
        if (!id.matches(idPattern)) return null
        val file = fileFor(id)
        return runCatching { if (file.isFile) decode(JSONObject(file.readText())) else null }.getOrNull()
    }

    fun delete(id: String) {
        if (id.matches(idPattern)) fileFor(id).delete()
    }

    private fun fileFor(id: String) = File(directory, "$id.json")

    private fun encode(batch: XmpEditBatch) = JSONObject().apply {
        put("version", 1)
        put("id", batch.id)
        put("createdAtMillis", batch.createdAtMillis)
        put("entries", JSONArray().apply {
            batch.entries.forEach { e ->
                put(JSONObject().apply {
                    put("volume", e.key.volumeName)
                    put("id", e.key.mediaStoreId)
                    e.previousPacket?.let { put("packet", Base64.encodeToString(it, Base64.NO_WRAP)) }
                })
            }
        })
    }

    private fun decode(json: JSONObject): XmpEditBatch {
        val entries = json.getJSONArray("entries")
        return XmpEditBatch(
            json.getString("id"),
            json.getLong("createdAtMillis"),
            (0 until entries.length()).map { i ->
                val e = entries.getJSONObject(i)
                XmpEditJournalEntry(
                    MediaKey(e.getString("volume"), e.getLong("id")),
                    if (e.has("packet")) Base64.decode(e.getString("packet"), Base64.NO_WRAP) else null,
                )
            },
        )
    }

    private companion object {
        val idPattern = Regex("[A-Za-z0-9-]{1,64}")
    }
}
