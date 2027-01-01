package com.librestatic.lightforge.feature.importer

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Immutable record of imported items, saved as [ImportKey]s. */
class ImportLedger(
    keys: Set<String> = emptySet(),
    val wasCorrupt: Boolean = false,
) {
    val keys: Set<String> = keys.toSet()
    val size: Int get() = keys.size

    /** Read once: a listing is compared with all of them. */
    private val parsedKeys: List<ImportKey> by lazy { this.keys.mapNotNull(ImportKey::parse) }

    fun isImported(sourceId: String, item: SourceItem): Boolean = item in imported(sourceId, listOf(item))

    /**
     * The items of [listed] that were imported before. Pass everything the device lists, so that two files with
     * the same name and size are not taken for each other (see [matchImportKeys]).
     */
    fun imported(sourceId: String, listed: List<SourceItem>): Set<SourceItem> {
        val matches = matchImportKeys(listed.map { ImportKey.of(sourceId, it) }, parsedKeys)
        return listed.filterIndexedTo(HashSet()) { index, _ -> matches[index] != null }
    }

    /** Those of [requested] that were imported before. */
    fun importedKeys(requested: List<ImportKey>): Set<ImportKey> {
        val matches = matchImportKeys(requested, parsedKeys)
        return requested.filterIndexedTo(HashSet()) { index, _ -> matches[index] != null }
    }

    fun markImported(sourceId: String, item: SourceItem): ImportLedger =
        ImportLedger(keys + keyOf(sourceId, item))

    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for (k in keys.sorted()) append(URLEncoder.encode(k, "UTF-8")).append('\n')
    }

    override fun equals(other: Any?) = other is ImportLedger && other.keys == keys

    override fun hashCode() = keys.hashCode()

    companion object {
        private const val HEADER = "lf-import-ledger-v1"

        fun keyOf(sourceId: String, item: SourceItem): String = ImportKey.of(sourceId, item).encode()

        /** Never throws: unreadable input yields an empty ledger with [wasCorrupt] set. */
        fun parse(text: String?): ImportLedger {
            if (text.isNullOrEmpty()) return ImportLedger()
            return try {
                val lines = text.lines().filter { it.isNotEmpty() }
                if (lines.firstOrNull() != HEADER) return ImportLedger(wasCorrupt = true)
                ImportLedger(lines.drop(1).map { URLDecoder.decode(it, "UTF-8") }.toSet())
            } catch (_: Exception) {
                ImportLedger(wasCorrupt = true)
            }
        }
    }
}

interface ImportLedgerStore {
    fun load(): ImportLedger

    fun save(ledger: ImportLedger)
}

/** One file; writes go to a temp file that is then renamed over the target. */
class FileImportLedgerStore(private val file: File) : ImportLedgerStore {
    override fun load(): ImportLedger = try {
        if (file.isFile) ImportLedger.parse(file.readText()) else ImportLedger()
    } catch (_: java.io.IOException) {
        ImportLedger(wasCorrupt = true)
    }

    override fun save(ledger: ImportLedger) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(ledger.serialize())
        if (!tmp.renameTo(file)) {
            java.nio.file.Files.move(
                tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }
}

object ImportSelection {
    /** Items not yet in the ledger, in the original order. */
    fun preselect(sourceId: String, items: List<SourceItem>, ledger: ImportLedger): List<SourceItem> {
        val imported = ledger.imported(sourceId, items)
        return items.filter { it.kind != null && it !in imported }
    }
}

/** Local-date buckets, newest day first and newest item first inside each day. */
fun groupByDate(
    items: List<SourceItem>,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Pair<LocalDate, List<SourceItem>>> =
    items.groupBy { Instant.ofEpochMilli(it.dateMillis).atZone(zone).toLocalDate() }
        .toSortedMap(compareByDescending { it })
        .map { (day, list) -> day to list.sortedByDescending { it.dateMillis } }
