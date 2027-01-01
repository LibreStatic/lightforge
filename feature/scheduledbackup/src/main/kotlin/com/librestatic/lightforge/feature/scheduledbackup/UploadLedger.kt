package com.librestatic.lightforge.feature.scheduledbackup

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * [locationStripped] is true when the file was uploaded from the redacted copy (no GPS) because
 * ACCESS_MEDIA_LOCATION was missing, so it can be uploaded again once the permission is granted.
 */
data class LedgerEntry(
    val remoteName: String,
    val size: Long,
    val uploadedAt: Long,
    val locationStripped: Boolean = false,
)

/**
 * Immutable record of what was uploaded, keyed by "mediaStoreId:generationModified". [wasCorrupt] is
 * true when it was parsed from unreadable text and replaced by an empty ledger.
 */
class UploadLedger(
    entries: Map<String, LedgerEntry> = emptyMap(),
    val wasCorrupt: Boolean = false,
) {
    val entries: Map<String, LedgerEntry> = entries.toMap()
    val size: Int
        get() = entries.size

    /**
     * Files kept on the server (photos, videos and audio), counting every version of one as the same file, also when
     * it was brought back and has another place on the phone.
     */
    val photoCount: Int
        get() = entries.values.distinctBy { ServerCopy.of(it.remoteName, it.size, it.uploadedAt)?.identity ?: it.remoteName }.size

    /** Entries uploaded without their location. */
    val strippedCount: Int
        get() = entries.values.count { it.locationStripped }

    operator fun contains(key: String): Boolean = key in entries

    operator fun get(key: String): LedgerEntry? = entries[key]

    fun plus(key: String, entry: LedgerEntry): UploadLedger = UploadLedger(entries + (key to entry))

    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for ((key, e) in entries.toSortedMap()) {
            append(enc(key)).append('\t').append(enc(e.remoteName)).append('\t')
            append(e.size).append('\t').append(e.uploadedAt).append('\t')
            append(if (e.locationStripped) '1' else '0').append('\n')
        }
    }

    override fun equals(other: Any?): Boolean = other is UploadLedger && other.entries == entries

    override fun hashCode(): Int = entries.hashCode()

    companion object {
        private const val HEADER = "lf-ledger-v2"
        private const val HEADER_V1 = "lf-ledger-v1"

        fun ledgerKey(mediaStoreId: Long, generationModified: Long): String =
            "$mediaStoreId:$generationModified"

        /** Never throws: unreadable input yields an empty ledger with [wasCorrupt] set. */
        fun parse(text: String?): UploadLedger {
            if (text.isNullOrEmpty()) return UploadLedger()
            return try {
                val lines = text.lines().filter { it.isNotEmpty() }
                val columns =
                    when (lines.firstOrNull()) {
                        HEADER -> 5
                        HEADER_V1 -> 4
                        else -> return UploadLedger(wasCorrupt = true)
                    }
                val map = LinkedHashMap<String, LedgerEntry>()
                for (line in lines.drop(1)) {
                    val parts = line.split('\t')
                    if (parts.size != columns) return UploadLedger(wasCorrupt = true)
                    val stripped =
                        when (parts.getOrNull(4)) {
                            null, "0" -> false
                            "1" -> true
                            else -> return UploadLedger(wasCorrupt = true)
                        }
                    map[dec(parts[0])] =
                        LedgerEntry(dec(parts[1]), parts[2].toLong(), parts[3].toLong(), stripped)
                }
                UploadLedger(map)
            } catch (_: Exception) {
                UploadLedger(wasCorrupt = true)
            }
        }
    }
}

interface UploadLedgerStore {
    fun load(profileId: String): UploadLedger

    fun save(profileId: String, ledger: UploadLedger)
}

/** One file per profile under [dir]; writes go to a temp file that is then renamed over the target. */
class FileUploadLedgerStore(private val dir: File) : UploadLedgerStore {
    override fun load(profileId: String): UploadLedger {
        val file = fileFor(profileId)
        return try {
            if (file.isFile) UploadLedger.parse(file.readText()) else UploadLedger()
        } catch (_: java.io.IOException) {
            UploadLedger(wasCorrupt = true)
        }
    }

    override fun save(profileId: String, ledger: UploadLedger) {
        atomicWrite(fileFor(profileId), ledger.serialize())
    }

    fun delete(profileId: String) {
        fileFor(profileId).delete()
    }

    private fun fileFor(profileId: String) = File(dir, "ledger-${enc(profileId)}.txt")
}

internal fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

internal fun dec(s: String): String = URLDecoder.decode(s, "UTF-8")

internal fun atomicWrite(target: File, text: String) {
    target.parentFile?.mkdirs()
    val tmp = File(target.parentFile, target.name + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(target)) {
        java.nio.file.Files.move(
            tmp.toPath(),
            target.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
    }
}
