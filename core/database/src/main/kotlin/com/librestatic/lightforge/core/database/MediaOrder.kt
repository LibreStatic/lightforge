package com.librestatic.lightforge.core.database

import com.librestatic.lightforge.core.model.NaturalOrder
import com.librestatic.lightforge.core.model.ShuffleOrder

/**
 * What a list of library items can be ordered by. Every query that pages, windows or merges items takes its SQL from
 * here, so a grid, the viewer opened from it and the hidden items merged into it agree on the order.
 */
enum class MediaOrder {
    DateTaken,
    DateModified,
    /** [NaturalOrder]: "IMG 2" before "IMG 10". */
    Name,
    /** Character by character: "IMG 10" before "IMG 2". */
    NameExact,
    Path,
    Size,
    /** [ShuffleOrder] of the item's id. */
    Random;

    /** The expression to order by. [prefix] is the table alias with its dot, or empty. */
    fun expression(prefix: String, seed: Long): String = when (this) {
        DateTaken -> "${prefix}timelineSortMillis"
        DateModified -> "${prefix}dateModifiedSeconds"
        Name -> "${prefix}nameSortKey"
        NameExact -> "LOWER(COALESCE(${prefix}displayName,''))"
        Path -> "${prefix}pathSortKey"
        Size -> "${prefix}sizeBytes"
        Random -> ShuffleOrder.sql("${prefix}mediaStoreId", seed)
    }

    /** How a value of this order is bound next to [expression]; SQLite lower-cases both sides of an exact name. */
    val placeholder: String get() = if (this == NameExact) "LOWER(?)" else "?"

    /** The value the row with these fields has in this order, to continue a list from it. */
    fun value(row: OrderedRow, seed: Long): Any = when (this) {
        DateTaken -> row.timelineSortMillis
        DateModified -> row.dateModifiedSeconds
        Name -> nameSortKey(row.displayName)
        NameExact -> row.displayName.orEmpty()
        Path -> pathSortKey(row.volumeName, row.relativePath, row.displayName)
        Size -> row.sizeBytes
        Random -> ShuffleOrder.rank(row.mediaStoreId, seed)
    }

    /** Orders rows the way [expression] does, ascending and without the tie-break on the id. */
    fun comparator(seed: Long): Comparator<OrderedRow> = when (this) {
        DateTaken, DateModified, Size, Random -> Comparator { a, b -> (value(a, seed) as Long).compareTo(value(b, seed) as Long) }
        Name -> Comparator { a, b -> NaturalOrder.compare(a.displayName.orEmpty(), b.displayName.orEmpty()) }
        // SQLite LOWER folds ASCII only.
        NameExact -> Comparator { a, b -> NaturalOrder.compareKeys(a.displayName.orEmpty().asciiLower(), b.displayName.orEmpty().asciiLower()) }
        Path -> Comparator { a, b ->
            NaturalOrder.comparePaths(
                a.folder(), a.displayName.orEmpty(), b.folder(), b.displayName.orEmpty(),
            )
        }
    }
}

/** The fields of an item that [MediaOrder] looks at. */
data class OrderedRow(
    val volumeName: String,
    val mediaStoreId: Long,
    val timelineSortMillis: Long,
    val dateModifiedSeconds: Long,
    val displayName: String?,
    val relativePath: String?,
    val sizeBytes: Long,
)

fun MediaItemEntity.orderedRow() = OrderedRow(
    volumeName, mediaStoreId, timelineSortMillis, dateModifiedSeconds, displayName, relativePath, sizeBytes,
)

/** This row with the sort keys of its own name and folder; a copy made with another name still has the old ones. */
internal fun MediaItemEntity.withSortKeys(): MediaItemEntity {
    val name = nameSortKey(displayName)
    val path = pathSortKey(volumeName, relativePath, displayName)
    return if (name == nameSortKey && path == pathSortKey) this else copy(nameSortKey = name, pathSortKey = path)
}

/** What [MediaItemEntity.nameSortKey] holds. */
fun nameSortKey(displayName: String?): String = NaturalOrder.key(displayName.orEmpty())

/** What [MediaItemEntity.pathSortKey] holds: storage, folder and name. */
fun pathSortKey(volumeName: String, relativePath: String?, displayName: String?): String =
    NaturalOrder.pathKey(storedFolder(volumeName, relativePath), displayName.orEmpty())

private fun OrderedRow.folder() = storedFolder(volumeName, relativePath)

private fun storedFolder(volumeName: String, relativePath: String?) = "$volumeName/${relativePath.orEmpty()}"

/** The rows after [after] when a list goes by [order], then by id and storage, all in one direction. */
fun keysetAfter(order: MediaOrder, ascending: Boolean, after: OrderedRow, seed: Long, args: MutableList<Any>): String {
    val field = order.expression("m.", seed)
    val bound = order.placeholder
    val value = order.value(after, seed)
    val comparison = if (ascending) ">" else "<"
    args.addAll(listOf(value, value, after.mediaStoreId, value, after.mediaStoreId, after.volumeName))
    return "($field $comparison $bound OR " +
        "($field=$bound AND m.mediaStoreId $comparison ?) OR " +
        "($field=$bound AND m.mediaStoreId=? AND m.volumeName $comparison ?))"
}

private fun String.asciiLower(): String =
    String(CharArray(length) { i -> this[i].let { if (it in 'A'..'Z') it + 32 else it } })
