package com.librestatic.lightforge.feature.importer

import kotlin.math.abs

/**
 * What identifies a file of a source after the device is unplugged and connected again. Handles can change, so
 * they are not part of it. [folder] is null in keys saved before folders were recorded and for a source that does
 * not tell them.
 */
data class ImportKey(
    val sourceId: String,
    val name: String,
    val sizeBytes: Long,
    val dateMillis: Long,
    val folder: String? = null,
) {
    /** The saved form. Without a folder it is the form of the first version, so old files stay readable. */
    fun encode(): String =
        listOfNotNull(sourceId, name, sizeBytes.toString(), dateMillis.toString(), folder).joinToString(Separator)

    companion object {
        private const val Separator = "\u0000"

        fun of(sourceId: String, item: SourceItem) =
            ImportKey(sourceId, item.name, item.sizeBytes, item.dateMillis, item.folder)

        /** Null for text that is not a key. */
        fun parse(text: String): ImportKey? {
            val parts = text.split(Separator)
            if (parts.size !in 4..5) return null
            return ImportKey(
                sourceId = parts[0],
                name = parts[1],
                sizeBytes = parts[2].toLongOrNull() ?: return null,
                dateMillis = parts[3].toLongOrNull() ?: return null,
                folder = parts.getOrNull(4),
            )
        }
    }
}

/**
 * How far apart two dates of the same file can be. FAT drives keep times in steps of 2 seconds, and the system
 * shows the exact time until the drive is connected again.
 *
 * A shift of whole hours (FAT keeps local time) is not accepted: some cameras write every RAW with the same size
 * and start their numbers again, so an hour is enough for a different photo with the same name and size.
 */
const val ImportDateToleranceMillis = 2_000L

/**
 * For each of [wanted], the one of [known] that stands for the same file, or null. Source, name and size must be
 * equal, and so must the folder when both sides have one. An equal date wins over one inside
 * [ImportDateToleranceMillis], and a known key stands for one file only. The exception is a key without a folder:
 * it stands for every file with exactly its name, size and date, because it cannot tell them apart.
 *
 * Pass the whole listing of a device as [wanted], not a part of it: a file left out cannot claim its own key.
 */
fun matchImportKeys(wanted: List<ImportKey>, known: Collection<ImportKey>): List<ImportKey?> {
    val result = arrayOfNulls<ImportKey>(wanted.size)
    val knownFiles = known.distinct().groupBy { Triple(it.sourceId, it.name, it.sizeBytes) }
    val wantedFiles = wanted.indices.groupBy { wanted[it].run { Triple(sourceId, name, sizeBytes) } }
    for ((file, indices) in wantedFiles) {
        val candidates = knownFiles[file] ?: continue
        val used = BooleanArray(candidates.size)
        fun claim(index: Int, candidate: Int) {
            used[candidate] = true
            result[index] = candidates[candidate]
        }
        for (i in indices) {
            val same = candidates.indexOf(wanted[i])
            if (same >= 0) claim(i, same)
        }
        for (i in indices.filter { result[it] == null }) {
            val sameDate = candidates.indices.firstOrNull { c ->
                candidates[c].dateMillis == wanted[i].dateMillis &&
                    foldersAgree(candidates[c].folder, wanted[i].folder) &&
                    (candidates[c].folder == null || !used[c])
            }
            if (sameDate != null) claim(i, sameDate)
        }
        val near = indices.filter { result[it] == null }.flatMap { i ->
            candidates.indices
                .filter { c ->
                    !used[c] && foldersAgree(candidates[c].folder, wanted[i].folder) &&
                        dateGap(candidates[c], wanted[i]) <= ImportDateToleranceMillis
                }
                .map { c -> i to c }
        }
        val closestFirst = near.sortedWith(
            compareBy({ (i, c) -> candidates[c].folder != wanted[i].folder }, { (i, c) -> dateGap(candidates[c], wanted[i]) }),
        )
        for ((i, c) in closestFirst) if (result[i] == null && !used[c]) claim(i, c)
    }
    return result.asList()
}

private fun foldersAgree(a: String?, b: String?) = a == null || b == null || a == b

private fun dateGap(a: ImportKey, b: ImportKey) = abs(a.dateMillis - b.dateMillis)
