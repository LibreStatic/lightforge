package com.librestatic.lightforge.feature.importer

import java.time.LocalDate
import java.time.ZoneId

/**
 * One cell of the picker. A RAW file and its JPEG/HEIC twin (same basename) are one tile with
 * several [items]; every item of the tile is imported together.
 */
data class ImportTile(
    val items: List<SourceItem>,
    val alreadyImported: Boolean,
) {
    /** The item whose thumbnail and name the tile shows: the viewable one of a RAW pair. */
    val primary: SourceItem = items.firstOrNull { !isRawName(it.name) } ?: items.first()
    val key: String get() = primary.handle
    val isRawPair: Boolean get() = items.size > 1
    val isVideo: Boolean get() = primary.kind == SourceKind.Video
}

private val rawExtensions = setOf("dng", "arw", "cr2", "cr3", "nef", "orf", "rw2", "raf", "pef", "srw")

fun isRawName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in rawExtensions

private fun baseName(name: String) = name.substringBeforeLast('.', name).lowercase()

/**
 * Collapses RAW+JPEG pairs (exactly one RAW image plus non-RAW images sharing the basename) into one
 * tile; everything else stays one tile per file. Order follows the first member of each group.
 */
fun buildTiles(sourceId: String, items: List<SourceItem>, ledger: ImportLedger): List<ImportTile> {
    val media = items.filter { it.kind != null }
    val tiles = mutableListOf<ImportTile>()
    val consumed = HashSet<String>()
    val groups = media.groupBy { baseName(it.name) }
    for (item in media) {
        if (!consumed.add(item.handle)) continue
        val group = groups.getValue(baseName(item.name))
        val raws = group.filter { it.kind == SourceKind.Image && isRawName(it.name) }
        val viewable = group.filter { it.kind == SourceKind.Image && !isRawName(it.name) }
        val pair = group.size == raws.size + viewable.size && raws.size == 1 && viewable.isNotEmpty()
        val members = if (pair) group else listOf(item)
        consumed.addAll(members.map { it.handle })
        tiles += ImportTile(members, members.all { ledger.isImported(sourceId, it) })
    }
    return tiles
}

/** Tile keys that start selected: everything not imported before. */
fun preselectedKeys(tiles: List<ImportTile>): Set<String> =
    tiles.filter { !it.alreadyImported }.mapTo(LinkedHashSet()) { it.key }

/** Toggles a tile; tiles already imported cannot be selected. */
fun toggleSelection(tiles: List<ImportTile>, selected: Set<String>, key: String): Set<String> {
    val tile = tiles.firstOrNull { it.key == key } ?: return selected
    if (tile.alreadyImported) return selected
    return if (key in selected) selected - key else selected + key
}

/** The items of the selected tiles, in tile order, ready for [ImportEngine.run]. */
fun selectedItems(tiles: List<ImportTile>, selected: Set<String>): List<SourceItem> =
    tiles.filter { it.key in selected && !it.alreadyImported }.flatMap { it.items }

/** [tiles] bucketed by the local date of their primary item, newest day first. */
fun groupTilesByDate(
    tiles: List<ImportTile>,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Pair<LocalDate, List<ImportTile>>> {
    val byKey = tiles.associateBy { it.key }
    return groupByDate(tiles.map { it.primary }, zone).map { (day, list) -> day to list.mapNotNull { byKey[it.handle] } }
}

data class ImportOptions(
    val destination: String,
    val deleteAfterImport: Boolean = false,
) {
    companion object {
        const val ROOT = "Imported"
        fun default(deviceLabel: String) = ImportOptions("$ROOT/${sanitizeDeviceLabel(deviceLabel)}")
    }
}

/**
 * Folder under Pictures/Movies the user typed: each "/" segment is made folder-safe, empty segments
 * and ".." vanish, at most three segments are kept, and blank input falls back to Imported/<device>.
 */
fun sanitizeDestination(text: String, deviceLabel: String): String {
    val segments = text.split('/', '\\')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.trim('.').isNotEmpty() }
        .map { sanitizeDeviceLabel(it) }
        .take(3)
    return if (segments.isEmpty()) ImportOptions.default(deviceLabel).destination else segments.joinToString("/")
}

enum class ImportTapOutcome { Start, ConfirmDelete, Nothing }

/** What tapping Import does: nothing at 0 selected, a confirmation when sources will be deleted. */
fun importTapOutcome(selectedCount: Int, options: ImportOptions): ImportTapOutcome = when {
    selectedCount <= 0 -> ImportTapOutcome.Nothing
    options.deleteAfterImport -> ImportTapOutcome.ConfirmDelete
    else -> ImportTapOutcome.Start
}
