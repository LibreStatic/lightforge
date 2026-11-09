package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What one item looked like before a batch date edit, enough to undo it. */
data class DateEditJournalEntry(
    val key: MediaKey,
    val kind: MediaKind,
    /** Null for index-only (video) and skipped items. */
    val snapshot: ExifDateSnapshot?,
    /** Library overrides that existed before the edit; null if there was none. */
    val previousTimelineSortMillis: Long?,
    val previousDateTakenMillis: Long?,
    val newMillis: Long,
)

data class DateEditBatch(val id: String, val createdAtMillis: Long, val entries: List<DateEditJournalEntry>)

/** One JSON file per batch (`<id>.json`) in [directory]. Writes are atomic; unreadable files read as null. */
class DateEditJournal(private val directory: File) {
    fun write(batch: DateEditBatch) {
        require(batch.id.matches(idPattern)) { "Invalid batch id" }
        directory.mkdirs()
        val target = fileFor(batch.id)
        val temp = File(directory, "${batch.id}.json.tmp")
        temp.writeText(encode(batch).toString())
        if (!temp.renameTo(target)) {
            temp.delete()
            throw java.io.IOException("Could not persist the date edit journal")
        }
    }

    fun read(id: String): DateEditBatch? {
        if (!id.matches(idPattern)) return null
        return readFile(fileFor(id))
    }

    /** The most recently created readable batch (ties broken by file modification time), or null. */
    fun latest(): DateEditBatch? = directory.listFiles { f -> f.name.endsWith(".json") }
        ?.mapNotNull { file -> readFile(file)?.let { it to file.lastModified() } }
        ?.maxWithOrNull(compareBy({ it.first.createdAtMillis }, { it.second }))
        ?.first

    fun delete(id: String) {
        if (id.matches(idPattern)) fileFor(id).delete()
    }

    private fun fileFor(id: String) = File(directory, "$id.json")

    private fun readFile(file: File): DateEditBatch? = runCatching {
        if (!file.isFile) return null
        decode(JSONObject(file.readText()))
    }.getOrNull()

    private fun encode(batch: DateEditBatch) = JSONObject().apply {
        put("version", 1)
        put("id", batch.id)
        put("createdAtMillis", batch.createdAtMillis)
        put("entries", JSONArray().apply {
            batch.entries.forEach { e ->
                put(JSONObject().apply {
                    put("volume", e.key.volumeName)
                    put("id", e.key.mediaStoreId)
                    put("kind", e.kind.name)
                    put("newMillis", e.newMillis)
                    e.previousTimelineSortMillis?.let { put("prevSort", it) }
                    e.previousDateTakenMillis?.let { put("prevTaken", it) }
                    e.snapshot?.let { s ->
                        put("exif", JSONObject().apply {
                            s.dateTimeOriginal?.let { put("dto", it) }
                            s.dateTimeDigitized?.let { put("dtd", it) }
                            s.dateTime?.let { put("dt", it) }
                            s.offsetTimeOriginal?.let { put("oto", it) }
                            s.offsetTimeDigitized?.let { put("otd", it) }
                            s.offsetTime?.let { put("ot", it) }
                        })
                    }
                })
            }
        })
    }

    private fun decode(json: JSONObject): DateEditBatch {
        val entries = json.getJSONArray("entries")
        return DateEditBatch(
            id = json.getString("id"),
            createdAtMillis = json.getLong("createdAtMillis"),
            entries = (0 until entries.length()).map { i ->
                val e = entries.getJSONObject(i)
                DateEditJournalEntry(
                    key = MediaKey(e.getString("volume"), e.getLong("id")),
                    kind = MediaKind.valueOf(e.getString("kind")),
                    snapshot = e.optJSONObject("exif")?.let { s ->
                        ExifDateSnapshot(
                            dateTimeOriginal = s.optStringOrNull("dto"),
                            dateTimeDigitized = s.optStringOrNull("dtd"),
                            dateTime = s.optStringOrNull("dt"),
                            offsetTimeOriginal = s.optStringOrNull("oto"),
                            offsetTimeDigitized = s.optStringOrNull("otd"),
                            offsetTime = s.optStringOrNull("ot"),
                        )
                    },
                    previousTimelineSortMillis = if (e.has("prevSort")) e.getLong("prevSort") else null,
                    previousDateTakenMillis = if (e.has("prevTaken")) e.getLong("prevTaken") else null,
                    newMillis = e.getLong("newMillis"),
                )
            },
        )
    }

    private fun JSONObject.optStringOrNull(name: String): String? = if (has(name)) getString(name) else null

    private companion object {
        val idPattern = Regex("[A-Za-z0-9-]{1,64}")
    }
}
