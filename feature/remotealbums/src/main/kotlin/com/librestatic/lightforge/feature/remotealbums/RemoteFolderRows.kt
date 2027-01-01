package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.NaturalOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemoteFingerprint
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import java.nio.ByteBuffer
import java.security.MessageDigest

/** The rows of one folder, with a way of finding them by name. Shared by every list made from them. */
internal class RemoteTable(val connectionId: String, val path: RemotePath, val rows: RemoteRows) {
    /** The hash of each name and where it is, in order: a map of 100,000 strings would weigh more than the rows. */
    private val places: LongArray by lazy {
        LongArray(rows.size) { (rows.name(it).hashCode().toLong() shl 32) or it.toLong() }.also(LongArray::sort)
    }

    /** Where [name] is, or -1. */
    fun indexOf(name: String): Int {
        val wanted = name.hashCode()
        var low = 0
        var high = places.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if ((places[middle] shr 32).toInt() < wanted) low = middle + 1 else high = middle
        }
        while (low < places.size && (places[low] shr 32).toInt() == wanted) {
            val row = places[low++].toInt()
            if (rows.name(row) == name) return row
        }
        return -1
    }
}

/** Some of the rows of a folder. Each item is made when it is asked for, so keep it instead of asking again. */
internal class RemoteItemRows(val table: RemoteTable, val picked: IntArray) : AbstractList<RemoteItem>(), RandomAccess {
    override val size: Int
        get() = picked.size

    override fun get(index: Int): RemoteItem = table.rows[picked[index]]
}

/**
 * The photos and videos of a folder, in the order they are shown. As [RemoteItemRows], each one is made when it is
 * asked for: 100,000 of them made at once would take tens of megabytes.
 */
internal class RemoteMediaRows(
    val table: RemoteTable,
    val picked: IntArray,
    /** Only of the files that are something else than what their name says. */
    val types: Map<Int, String>,
) : AbstractList<RemoteMediaRef>(), RandomAccess {
    override val size: Int
        get() = picked.size

    override fun get(index: Int): RemoteMediaRef {
        val row = picked[index]
        val rows = table.rows
        val name = rows.name(row)
        val mimeType = types[row] ?: RemoteMediaTypes.known(name) ?: RemoteAudioTypes.known(name) ?: RemoteMediaTypes.Unknown
        return RemoteMediaRef(
            table.connectionId, table.path.child(name), rows.bytes(row), rows.modified(row), RemoteMediaTypes.kindOf(mimeType), mimeType,
        )
    }

    /** With the [others] of the same folder after these; in no order. */
    fun with(others: List<RemoteMediaRef>): List<RemoteMediaRef> =
        if (others !is RemoteMediaRows || others.table !== table) this + others
        else RemoteMediaRows(table, picked + others.picked, types + others.types)

    fun inOrder(sort: RemoteMediaSort, likeServer: Boolean = false, taken: (RemoteMediaRef) -> Long? = { null }): RemoteMediaRows =
        RemoteMediaRows(table, sorted(table.rows, picked, sort, likeServer) { taken(get(it)) }, types)
}

/** Sorts [picked], which are rows of [rows]. Not for the main thread: a large folder takes a moment. */
internal fun sorted(
    rows: RemoteRows,
    picked: IntArray,
    sort: RemoteMediaSort,
    /** With the order of names of `ls`, so that nothing jumps between what is saved and what the server says. */
    likeServer: Boolean = false,
    /** When the one at a place of [picked] was taken, where that is known. */
    taken: (place: Int) -> Long? = { null },
): IntArray {
    val places = picked.indices
    val names = Array(picked.size) { rows.name(picked[it]) }
    val natural: Comparator<String> = if (likeServer) ServerNames.Natural else NaturalNames
    val exact: Comparator<String> = if (likeServer) ServerNames.Exact else ExactNames
    fun by(order: Comparator<String>) = Comparator<Int> { a, b -> order.compare(names[a], names[b]) }
    fun largestFirst(values: LongArray) =
        Comparator<Int> { a, b -> values[b].compareTo(values[a]) }.then(by(if (likeServer) exact else natural))
    val order =
        when (sort) {
            RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest ->
                largestFirst(LongArray(picked.size) { taken(it) ?: rows.modified(picked[it]) })
            RemoteMediaSort.Newest, RemoteMediaSort.Oldest -> largestFirst(LongArray(picked.size) { rows.modified(picked[it]) })
            RemoteMediaSort.Largest, RemoteMediaSort.Smallest -> largestFirst(LongArray(picked.size) { rows.bytes(picked[it]) })
            RemoteMediaSort.Name, RemoteMediaSort.NameDescending -> by(natural)
            RemoteMediaSort.NameExact, RemoteMediaSort.NameExactDescending -> by(exact)
            RemoteMediaSort.Random -> LongArray(picked.size) { RemoteShuffle.rank(names[it]) }.let { ranks -> compareBy { ranks[it] } }
        }
    val from = places.sortedWith(order)
    val last = from.lastIndex
    return IntArray(from.size) { picked[from[if (sort.fromTheEnd) last - it else it]] }
}

private val RemoteMediaSort.fromTheEnd: Boolean
    get() =
        when (this) {
            RemoteMediaSort.TakenOldest, RemoteMediaSort.Oldest, RemoteMediaSort.Smallest, RemoteMediaSort.NameDescending,
            RemoteMediaSort.NameExactDescending -> true
            else -> false
        }

/** The orders of names that `ls` gives: by the bytes of the letters, so "Foto3" comes before "foto1". */
internal object ServerNames {
    /** By code point, which is the order of the bytes in UTF-8. */
    val Exact: Comparator<String> = Comparator(NaturalOrder::compareKeys)

    val Natural: Comparator<String> = Comparator { a, b ->
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i] in '0'..'9' && b[j] in '0'..'9') {
                val left = a.number(i)
                val right = b.number(j)
                val x = a.substring(i, left).trimStart('0')
                val y = b.substring(j, right).trimStart('0')
                val order = if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)
                if (order != 0) return@Comparator order
                i = left
                j = right
            } else {
                if (a[i] != b[j]) return@Comparator NaturalOrder.compareKeys(a.substring(i, i + 1), b.substring(j, j + 1))
                i++
                j++
            }
        }
        val order = (a.length - i).compareTo(b.length - j)
        if (order != 0) order else Exact.compare(a, b)
    }

    private fun String.number(from: Int): Int {
        var end = from
        while (end < length && this[end] in '0'..'9') end++
        return end
    }
}

/** What a server is asked for to give this order; null for the ones that no server knows. */
internal val RemoteMediaSort.serverOrder: RemoteOrder?
    get() =
        when (this) {
            RemoteMediaSort.Newest -> RemoteOrder(RemoteOrder.By.Modified)
            RemoteMediaSort.Oldest -> RemoteOrder(RemoteOrder.By.Modified, reversed = true)
            RemoteMediaSort.Name -> RemoteOrder(RemoteOrder.By.Name)
            RemoteMediaSort.NameDescending -> RemoteOrder(RemoteOrder.By.Name, reversed = true)
            RemoteMediaSort.NameExact -> RemoteOrder(RemoteOrder.By.ExactName)
            RemoteMediaSort.NameExactDescending -> RemoteOrder(RemoteOrder.By.ExactName, reversed = true)
            RemoteMediaSort.Largest -> RemoteOrder(RemoteOrder.By.Size)
            RemoteMediaSort.Smallest -> RemoteOrder(RemoteOrder.By.Size, reversed = true)
            RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest, RemoteMediaSort.Random -> null
        }

/** The same with the same things inside, whatever their order. */
internal fun markOf(rows: RemoteRows, shown: IntArray): RemoteFolderMark {
    var hash = 0L
    var dated = false
    for (row in shown) {
        var one = rows.name(row).hashCode().toLong()
        one = (one * Mix) xor (if (rows.isFolder(row)) -1 else rows.bytes(row))
        one = (one * Mix) xor rows.modified(row)
        one = one * Mix
        hash += one xor (one ushr 32)
        if (rows.modified(row) > 0) dated = true
    }
    return RemoteFolderMark(hash, shown.size, dated)
}

private const val Mix = -0x61c8864680b583ebL

/** The kind of the fingerprint that this phone takes of the rows of any server. */
internal const val RowsFingerprint = "rows 1"

/** Of everything that a listing says, whatever its order. */
internal fun fingerprintOf(rows: RemoteRows): RemoteFingerprint {
    val digest = MessageDigest.getInstance("SHA-256")
    val names = rows.names()
    val numbers = ByteBuffer.allocate(17)
    for (row in rows.indices.sortedWith { a, b -> names[a].compareTo(names[b]) }) {
        digest.update(names[row].toByteArray())
        digest.update(0)
        digest.update(rows.target(row).orEmpty().toByteArray())
        digest.update(0)
        val kind = (if (rows.isFolder(row)) 1 else 0) + (if (rows.isLink(row)) 2 else 0) + if (rows.isHidden(row)) 4 else 0
        numbers.clear()
        // The size of a folder is how the server keeps it, and says nothing.
        numbers.put(kind.toByte()).putLong(if (rows.isFolder(row)) 0 else rows.bytes(row)).putLong(rows.modified(row))
        digest.update(numbers.array())
    }
    return RemoteFingerprint(RowsFingerprint, digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
}

/** What is different in a folder that was read again. Everything else is as it was, and keeps what was made from it. */
class RemoteRowChanges(val added: List<RemoteItem>, val removed: List<RemoteItem>, /** As they are now. */ val changed: List<RemoteItem>) {
    val isEmpty: Boolean
        get() = added.isEmpty() && removed.isEmpty() && changed.isEmpty()

    companion object {
        /** By name: a renamed file is one that went away and another that came. */
        internal fun between(before: RemoteTable, now: RemoteTable): RemoteRowChanges {
            val added = ArrayList<RemoteItem>()
            val changed = ArrayList<RemoteItem>()
            val found = BooleanArray(before.rows.size)
            for (row in now.rows.indices) {
                val old = before.indexOf(now.rows.name(row))
                if (old < 0) {
                    added += now.rows[row]
                    continue
                }
                found[old] = true
                if (now.rows[row] != before.rows[old]) changed += now.rows[row]
            }
            return RemoteRowChanges(added, found.indices.filterNot { found[it] }.map { before.rows[it] }, changed)
        }
    }
}

internal inline fun IntArray.pick(condition: (Int) -> Boolean): IntArray {
    val kept = IntArray(size)
    var count = 0
    for (value in this) if (condition(value)) kept[count++] = value
    return kept.copyOf(count)
}

/** These items without the ones that are named; without going through all of them when they are rows. */
internal fun List<RemoteItem>.without(names: Set<String>): List<RemoteItem> {
    if (this !is RemoteItemRows) return filterNot { it.name in names }
    val gone = names.mapNotNullTo(HashSet()) { name -> table.indexOf(name).takeIf { it >= 0 } }
    return RemoteItemRows(table, picked.pick { it !in gone })
}

/**
 * [corrected] for rows. Null when nothing changes, which is what happens nearly always: this runs once for every few
 * files that are looked at, so it must not go through the whole folder making an object for each one.
 */
internal fun RemoteMediaRows.correctedRows(types: Map<String, String?>, newest: Boolean = true): RemoteMediaRows? {
    val rows = table.rows
    val now = HashMap(this.types)
    val gone = HashSet<Int>()
    val come = HashSet<Int>()
    val here = HashSet<Int>()
    val looked = types.entries.mapNotNull { (name, type) -> table.indexOf(name).takeIf { it >= 0 }?.let { Triple(it, name, type) } }
    val wanted = looked.mapTo(HashSet()) { it.first }
    for (row in picked) if (row in wanted) here += row
    var different = false
    for ((row, name, type) in looked) {
        val named = RemoteMediaTypes.known(name)
        val before = if (row in here) now[row] ?: named else null
        if (type == before) continue
        different = true
        if (type == null) gone += row else if (row !in here) come += row
        if (type == null || type == named) now.remove(row) else now[row] = type
    }
    if (!different) return null
    val kept = picked.pick { it !in gone }
    val all = if (come.isEmpty()) kept else kept + come.toIntArray()
    return RemoteMediaRows(table, if (come.isEmpty() || !newest) all else sorted(rows, all, RemoteMediaSort.Newest), now)
}
