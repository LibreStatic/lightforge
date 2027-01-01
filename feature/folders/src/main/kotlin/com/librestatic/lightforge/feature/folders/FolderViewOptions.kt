package com.librestatic.lightforge.feature.folders

import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.core.model.NaturalOrder
import com.librestatic.lightforge.core.model.ShuffleOrder

/**
 * What the folder cards of a level are ordered by. [Name] reads numbers by value ("Trip 2" before "Trip 10"), [NameExact]
 * goes character by character. [Date] is the newest item, [Changed] the last changed one.
 */
enum class FolderSortKey { Name, NameExact, Items, Size, Date, Changed, Random }

/** Whether folder cards are shown as a grid of covers or as a one-row-per-folder list. */
enum class FolderViewMode { Grid, List }

/** What the files of a folder are ordered by; the same set the album screen offers. */
enum class FolderFileSort {
    NewestFirst, OldestFirst, ModifiedNewest, ModifiedOldest,
    NameAscending, NameDescending, NameExactAscending, NameExactDescending, PathAscending, PathDescending,
    SizeAscending, SizeDescending, Random,
}

/** The files are one day after another. */
val FolderFileSort.byDate: Boolean
    get() = this == FolderFileSort.NewestFirst || this == FolderFileSort.OldestFirst ||
        this == FolderFileSort.ModifiedNewest || this == FolderFileSort.ModifiedOldest

/** Which kinds of file a folder lists. */
enum class FolderFileFilter { All, Images, Videos, Audio }

/**
 * How one level of the explorer is presented. Pinned folders always come first, then the sort applies.
 * [sort], [descending] and [view] shape the folder cards; [fileSort], [fileFilter] and [fileView] shape the
 * folder's own files. Stored per folder; a folder without its own entry uses the default entry.
 */
data class FolderViewOptions(
    val sort: FolderSortKey = FolderSortKey.Name,
    val descending: Boolean = false,
    val view: FolderViewMode = FolderViewMode.Grid,
    val fileSort: FolderFileSort = FolderFileSort.NewestFirst,
    val fileFilter: FolderFileFilter = FolderFileFilter.All,
    val fileView: FolderViewMode = FolderViewMode.Grid,
    /** Which shuffle a random order shows; a new one is taken each time random is chosen. */
    val shuffleSeed: Long = 0,
    /** What the files are divided by when they are in order of a date. */
    val grouping: PhotosGrouping = PhotosGrouping.Day,
) {
    /** Compact text form kept in preferences. */
    fun encode(): String =
        "${sort.name}|${if (descending) 1 else 0}|${view.name}|${fileSort.name}|${fileFilter.name}|${fileView.name}" +
            when {
                grouping != PhotosGrouping.Day -> "|$shuffleSeed|${grouping.name}"
                shuffleSeed != 0L -> "|$shuffleSeed"
                else -> ""
            }

    companion object {
        /** Reads the current form, with or without a shuffle and a grouping, and the older three-field one, which had no file options. */
        fun decode(text: String?): FolderViewOptions? {
            val parts = text?.split('|') ?: return null
            if (parts.size != 3 && parts.size !in 6..8) return null
            val base = FolderViewOptions(
                sort = FolderSortKey.entries.firstOrNull { it.name == parts[0] } ?: return null,
                descending = parts[1] == "1",
                view = FolderViewMode.entries.firstOrNull { it.name == parts[2] } ?: return null,
            )
            if (parts.size == 3) return base
            return base.copy(
                fileSort = FolderFileSort.entries.firstOrNull { it.name == parts[3] } ?: return null,
                fileFilter = FolderFileFilter.entries.firstOrNull { it.name == parts[4] } ?: return null,
                fileView = FolderViewMode.entries.firstOrNull { it.name == parts[5] } ?: return null,
                shuffleSeed = parts.getOrNull(6)?.toLongOrNull() ?: 0,
                grouping = PhotosGrouping.entries.firstOrNull { it.name == parts.getOrNull(7) } ?: PhotosGrouping.Day,
            )
        }

        /** Preference key for a folder's own options, or the default entry for a null location. */
        fun keyOf(location: FolderLocation?): String =
            if (location?.volumeName == null) "default" else "${location.volumeName}|${normalizedFolderPath(location.relativePath.orEmpty())}"
    }
}

/** The identity a pin is stored under. */
fun pinKeyOf(location: FolderLocation): String? {
    val volume = location.volumeName ?: return null
    val path = normalizedFolderPath(location.relativePath.orEmpty())
    return if (path.isEmpty()) null else "$volume|$path"
}

/** Orders [cards]: pinned first, then by [options]; ties fall back to the natural name order. */
fun sortFolderCards(cards: List<FolderCardUi>, options: FolderViewOptions): List<FolderCardUi> {
    val byKey: Comparator<FolderCardUi> = when (options.sort) {
        FolderSortKey.Name -> Comparator { a, b -> naturalCompare(a.name, b.name) }
        FolderSortKey.NameExact -> compareBy { it.name.lowercase() }
        FolderSortKey.Items -> compareBy { it.itemCount }
        FolderSortKey.Size -> compareBy { it.sizeBytes }
        FolderSortKey.Date -> compareBy { it.maxSortMillis ?: Long.MIN_VALUE }
        FolderSortKey.Changed -> compareBy { it.maxModifiedMillis ?: Long.MIN_VALUE }
        FolderSortKey.Random -> compareBy { ShuffleOrder.rank(it.key.hashCode().toLong() and 0xffffffffL, options.shuffleSeed) }
    }
    val directed = if (options.descending) byKey.reversed() else byKey
    val tieBreak = Comparator<FolderCardUi> { a, b -> naturalCompare(a.name, b.name) }
    return cards.sortedWith(compareByDescending<FolderCardUi> { it.isPinned }.then(directed).then(tieBreak))
}

/** The app-wide order of names: runs of digits compare by value, capital letters and accents do not count. */
fun naturalCompare(a: String, b: String): Int = NaturalOrder.compare(a, b)

/**
 * Where a typed or pasted path leads: the folder inside [volumeName], or null when [text] is blank.
 * A leading `/storage/emulated/0`, `/sdcard`, `/storage/<id>` or `Internal storage` prefix is dropped,
 * backslashes and repeated slashes are tolerated and `..` segments are refused (they return null).
 */
fun parseTypedPath(text: String, volumeName: String): FolderLocation? {
    var path = text.trim().replace('\\', '/')
    if (path.isEmpty()) return null
    val prefixes = listOf(Regex("^/storage/emulated/\\d+"), Regex("^/storage/[^/]+"), Regex("^/sdcard"), Regex("^/mnt/sdcard"))
    for (prefix in prefixes) {
        val match = prefix.find(path)
        if (match != null) {
            path = path.substring(match.range.last + 1)
            break
        }
    }
    val segments = path.split('/').filter { it.isNotBlank() }
    if (segments.any { it == ".." }) return null
    val clean = segments.filter { it != "." }
    return FolderLocation(volumeName, clean.takeIf { it.isNotEmpty() }?.joinToString("/", postfix = "/"))
}

/** The ancestors of [location], the folder itself first and the top-level folder last; the volume root is never listed. */
fun excludableChain(location: FolderLocation): List<FolderLocation> {
    val volume = location.volumeName ?: return emptyList()
    val segments = normalizedFolderPath(location.relativePath.orEmpty()).trim('/').split('/').filter { it.isNotEmpty() }
    return (segments.size downTo 1).map { n -> FolderLocation(volume, segments.take(n).joinToString("/", postfix = "/")) }
}
