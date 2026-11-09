package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What one item looked like before a batch location edit, enough to undo it. */
data class GeoEditJournalEntry(
    val key: MediaKey,
    val kind: MediaKind,
    /** Null for index-only (video) and skipped items. */
    val snapshot: GpsSnapshot?,
    /** The library location before the edit; null if the item had none. */
    val previousLocation: GeoCoordinate?,
    /** The location the edit set; null when it removed the location. */
    val newLocation: GeoCoordinate?,
)

data class GeoEditBatch(val id: String, val createdAtMillis: Long, val entries: List<GeoEditJournalEntry>)

/** One JSON file per batch (`<id>.json`) in [directory]. Writes are atomic; unreadable files read as null. */
class GeoEditJournal(private val directory: File) {
    fun write(batch: GeoEditBatch) {
        require(batch.id.matches(idPattern)) { "Invalid batch id" }
        directory.mkdirs()
        val target = fileFor(batch.id)
        val temp = File(directory, "${batch.id}.json.tmp")
        temp.writeText(encode(batch).toString())
        if (!temp.renameTo(target)) {
            temp.delete()
            throw java.io.IOException("Could not persist the location edit journal")
        }
    }

    fun read(id: String): GeoEditBatch? {
        if (!id.matches(idPattern)) return null
        return readFile(fileFor(id))
    }

    /** The most recently created readable batch (ties broken by file modification time), or null. */
    fun latest(): GeoEditBatch? = directory.listFiles { f -> f.name.endsWith(".json") }
        ?.mapNotNull { file -> readFile(file)?.let { it to file.lastModified() } }
        ?.maxWithOrNull(compareBy({ it.first.createdAtMillis }, { it.second }))
        ?.first

    fun delete(id: String) {
        if (id.matches(idPattern)) fileFor(id).delete()
    }

    private fun fileFor(id: String) = File(directory, "$id.json")

    private fun readFile(file: File): GeoEditBatch? = runCatching {
        if (!file.isFile) return null
        decode(JSONObject(file.readText()))
    }.getOrNull()

    private fun encode(batch: GeoEditBatch) = JSONObject().apply {
        put("version", 1)
        put("id", batch.id)
        put("createdAtMillis", batch.createdAtMillis)
        put("entries", JSONArray().apply {
            batch.entries.forEach { e ->
                put(JSONObject().apply {
                    put("volume", e.key.volumeName)
                    put("id", e.key.mediaStoreId)
                    put("kind", e.kind.name)
                    e.previousLocation?.let { put("prev", encode(it)) }
                    e.newLocation?.let { put("new", encode(it)) }
                    e.snapshot?.let { s ->
                        put("gps", JSONObject().apply { s.tags.forEach { (tag, value) -> put(tag, value) } })
                    }
                })
            }
        })
    }

    private fun encode(c: GeoCoordinate) = JSONObject().apply {
        put("lat", c.latitude)
        put("lon", c.longitude)
    }

    private fun decodeCoordinate(json: JSONObject?): GeoCoordinate? =
        json?.let { GeoCoordinate(it.getDouble("lat"), it.getDouble("lon")) }

    private fun decode(json: JSONObject): GeoEditBatch {
        val entries = json.getJSONArray("entries")
        return GeoEditBatch(
            id = json.getString("id"),
            createdAtMillis = json.getLong("createdAtMillis"),
            entries = (0 until entries.length()).map { i ->
                val e = entries.getJSONObject(i)
                GeoEditJournalEntry(
                    key = MediaKey(e.getString("volume"), e.getLong("id")),
                    kind = MediaKind.valueOf(e.getString("kind")),
                    snapshot = e.optJSONObject("gps")?.let { s ->
                        GpsSnapshot(s.keys().asSequence().associateWith { s.getString(it) })
                    },
                    previousLocation = decodeCoordinate(e.optJSONObject("prev")),
                    newLocation = decodeCoordinate(e.optJSONObject("new")),
                )
            },
        )
    }

    private companion object {
        val idPattern = Regex("[A-Za-z0-9-]{1,64}")
    }
}
