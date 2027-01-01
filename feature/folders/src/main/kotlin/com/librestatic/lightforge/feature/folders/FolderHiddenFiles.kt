package com.librestatic.lightforge.feature.folders

import com.librestatic.lightforge.core.model.TimelineDayBucket
import java.time.Instant
import java.time.ZoneId
import com.librestatic.lightforge.core.model.NaturalOrder

/** What the file order of a folder looks at. */
data class FileOrderKey(
    val sortMillis: Long,
    val name: String,
    val sizeBytes: Long,
    val modifiedMillis: Long = sortMillis,
    val folder: String = "",
)

internal fun HiddenItemUi.orderKey() = FileOrderKey(dateMillis, name, sizeBytes, dateMillis, relativePath)

/** Compares like the library's exact name order, which folds plain letters only. */
private fun compareExact(a: String, b: String): Int = NaturalOrder.compareKeys(a.plainLowercase(), b.plainLowercase())

private fun String.plainLowercase() = String(CharArray(length) { i -> this[i].let { if (it in 'A'..'Z') it + 32 else it } })

private fun comparePaths(a: FileOrderKey, b: FileOrderKey): Int = NaturalOrder.comparePaths(a.folder, a.name, b.folder, b.name)

/** The hidden items the folder's file filter lets through. */
fun filterHiddenItems(items: List<HiddenItemUi>, filter: FolderFileFilter): List<HiddenItemUi> = when (filter) {
    FolderFileFilter.All -> items
    FolderFileFilter.Images -> items.filterNot { it.isVideo }
    FolderFileFilter.Videos -> items.filter { it.isVideo }
    FolderFileFilter.Audio -> emptyList()
}

/** Orders two files the way the folder's [sort] does; negative when [a] comes first. */
fun compareFileOrder(sort: FolderFileSort, a: FileOrderKey, b: FileOrderKey): Int = when (sort) {
    FolderFileSort.NewestFirst -> b.sortMillis.compareTo(a.sortMillis)
    FolderFileSort.OldestFirst -> a.sortMillis.compareTo(b.sortMillis)
    FolderFileSort.NameAscending -> naturalCompare(a.name, b.name)
    FolderFileSort.NameDescending -> naturalCompare(b.name, a.name)
    FolderFileSort.NameExactAscending -> compareExact(a.name, b.name)
    FolderFileSort.NameExactDescending -> compareExact(b.name, a.name)
    FolderFileSort.PathAscending -> comparePaths(a, b)
    FolderFileSort.PathDescending -> comparePaths(b, a)
    FolderFileSort.ModifiedNewest -> b.modifiedMillis.compareTo(a.modifiedMillis)
    FolderFileSort.ModifiedOldest -> a.modifiedMillis.compareTo(b.modifiedMillis)
    // Hidden files are not in the library's shuffle; they go by name, after the library files.
    FolderFileSort.Random -> naturalCompare(a.name, b.name)
    FolderFileSort.SizeAscending -> a.sizeBytes.compareTo(b.sizeBytes)
    FolderFileSort.SizeDescending -> b.sizeBytes.compareTo(a.sizeBytes)
}

/** A hidden item and where it sits in the merged file grid. */
data class HiddenPlacement(val mergedIndex: Int, val item: HiddenItemUi)

/**
 * Places hidden files among the paged library files so the grid reads in one order. The library pages are
 * already sorted by [sort]; each hidden item goes in front of the first paged file that comes after it (a tie
 * keeps the library file first); in random order they all follow the library files.
 *
 * A large folder has a place for every file and reads only the ones around where the person is: [read] says which.
 * A hidden item that goes before or after those waits, and so does one after the last file while more pages may
 * still load ([allPagedLoaded] false), so none jumps when the next page arrives. [pagedKeyAt] reads the key of a
 * file, null while that one is not read: what would go after it waits too. Returned in grid order;
 * [HiddenPlacement.mergedIndex] counts the hidden items placed before it.
 */
fun placeHiddenItems(
    hidden: List<HiddenItemUi>,
    sort: FolderFileSort,
    pagedCount: Int,
    allPagedLoaded: Boolean,
    read: IntRange = 0 until pagedCount,
    pagedKeyAt: (Int) -> FileOrderKey?,
): List<HiddenPlacement> {
    if (hidden.isEmpty()) return emptyList()
    val ordered = hidden.sortedWith { a, b -> compareFileOrder(sort, a.orderKey(), b.orderKey()) }
    val result = ArrayList<HiddenPlacement>(ordered.size)
    var pointer = read.first.coerceAtLeast(0)
    for (item in ordered) {
        val key = item.orderKey()
        while (pointer < pagedCount) {
            if (pointer > read.last) return result
            // Not read yet: where this one goes is not known.
            val paged = pagedKeyAt(pointer) ?: return result
            if (sort != FolderFileSort.Random && compareFileOrder(sort, paged, key) > 0) break
            pointer++
        }
        if (pointer >= pagedCount && !allPagedLoaded) break
        // Somewhere among the files before the ones that are read.
        if (pointer == read.first && pointer > 0) continue
        result += HiddenPlacement(pointer + result.size, item)
    }
    return result
}

/** [days], which the library counts, with the hidden files that are [placed] among its own; both in the order of [sort]. */
fun daysWithHidden(
    days: List<TimelineDayBucket>,
    placed: List<HiddenPlacement>,
    sort: FolderFileSort,
    zone: ZoneId = ZoneId.systemDefault(),
): List<TimelineDayBucket> {
    if (placed.isEmpty() || !sort.byDate) return days
    val changed = sort == FolderFileSort.ModifiedNewest || sort == FolderFileSort.ModifiedOldest
    val hidden = placed.groupingBy {
        val file = it.item.orderKey()
        Instant.ofEpochMilli(if (changed) file.modifiedMillis else file.sortMillis).atZone(zone).toLocalDate().toEpochDay()
    }.eachCount()
    val counted = days.map { day -> hidden[day.epochDay]?.let { day.copy(count = day.count + it) } ?: day }
    val known = days.mapTo(HashSet()) { it.epochDay }
    val all = counted + hidden.filterKeys { it !in known }.map { (day, count) -> TimelineDayBucket(day, count) }
    return if (sort == FolderFileSort.OldestFirst || sort == FolderFileSort.ModifiedOldest) all.sortedBy { it.epochDay }
    else all.sortedByDescending { it.epochDay }
}
