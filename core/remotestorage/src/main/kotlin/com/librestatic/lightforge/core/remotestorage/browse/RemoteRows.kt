package com.librestatic.lightforge.core.remotestorage.browse

/** An order that a server can give by itself. Newest and largest come first unless it is [reversed]. */
data class RemoteOrder(val by: By, val reversed: Boolean = false) {
    enum class By {
        /** "foto2" before "foto10". */
        Name,
        /** Character by character, "foto10" before "foto2". */
        ExactName,
        Modified,
        Size,
    }
}

/**
 * What a folder holds, one compact row for each thing: a folder with 100,000 files takes a few megabytes, where an
 * object with its own strings for each one takes tens. A [RemoteItem] is only made for the row that is asked for.
 */
class RemoteRows
private constructor(
    private val names: ByteArray,
    /** Where each name ends in [names]. */
    private val ends: IntArray,
    private val sizes: LongArray,
    private val dates: LongArray,
    private val marks: ByteArray,
    /** Where the links say that they lead. There are few of them. */
    private val targets: Map<Int, String>,
    override val size: Int,
    /** In no order, even when the server was asked for one: it is still sorting. */
    val loose: Boolean = false,
) : AbstractList<RemoteItem>(), RandomAccess {
    override fun get(index: Int): RemoteItem {
        if (index !in 0 until size) throw IndexOutOfBoundsException("$index of $size")
        return RemoteItem(name(index), isFolder(index), bytes(index), modified(index), isLink(index), target(index), isHidden(index))
    }

    fun asLoose() = RemoteRows(names, ends, sizes, dates, marks, targets, size, loose = true)

    fun name(index: Int): String {
        val start = if (index == 0) 0 else ends[index - 1]
        return String(names, start, ends[index] - start, Charsets.UTF_8)
    }

    fun isFolder(index: Int): Boolean = marks[index].toInt() and Folder != 0

    fun isLink(index: Int): Boolean = marks[index].toInt() and Link != 0

    fun isHidden(index: Int): Boolean = marks[index].toInt() and Hidden != 0

    fun bytes(index: Int): Long = sizes[index]

    fun modified(index: Int): Long = dates[index]

    fun target(index: Int): String? = targets[index]

    /** Every name at once, for sorting: making each one again for every comparison would be slow. */
    fun names(): Array<String> = Array(size, ::name)

    /** Only what is added to it; it can go on growing after [rows] gave what there was. */
    class Builder(expected: Int = 64) {
        private var names = ByteArray(maxOf(64, expected) * 20)
        private var ends = IntArray(maxOf(16, expected))
        private var sizes = LongArray(ends.size)
        private var dates = LongArray(ends.size)
        private var marks = ByteArray(ends.size)
        private var targets = HashMap<Int, String>()
        var size = 0
            private set

        fun add(
            name: String, folder: Boolean, bytes: Long, modifiedMillis: Long,
            link: Boolean = false, target: String? = null, hidden: Boolean = false,
        ) {
            val encoded = name.toByteArray(Charsets.UTF_8)
            val start = if (size == 0) 0 else ends[size - 1]
            if (start + encoded.size > names.size) names = names.copyOf(maxOf(start + encoded.size, names.size + names.size / 2))
            if (size == ends.size) {
                val more = size + size / 2
                ends = ends.copyOf(more)
                sizes = sizes.copyOf(more)
                dates = dates.copyOf(more)
                marks = marks.copyOf(more)
            }
            encoded.copyInto(names, start)
            ends[size] = start + encoded.size
            sizes[size] = bytes
            dates[size] = modifiedMillis
            marks[size] = ((if (folder) Folder else 0) or (if (link) Link else 0) or (if (hidden) Hidden else 0)).toByte()
            if (target != null) targets[size] = target
            size++
        }

        fun add(item: RemoteItem) = with(item) { add(name, directory, size, modifiedMillis, link, target, hidden) }

        /** What there is until now. What is added later does not change it: rows are only ever written once. */
        fun rows() = RemoteRows(names, ends, sizes, dates, marks, if (targets.isEmpty()) emptyMap() else HashMap(targets), size)
    }

    companion object {
        private const val Folder = 1
        private const val Link = 2
        private const val Hidden = 4
        val Empty = Builder(0).rows()

        fun of(items: List<RemoteItem>): RemoteRows =
            items as? RemoteRows ?: Builder(items.size).apply { items.forEach(::add) }.rows()
    }
}

/**
 * Tells whether a folder is as it was. Only two of the same [kind] can be compared: each kind is taken over another
 * text, so two different kinds say nothing about each other.
 */
data class RemoteFingerprint(val kind: String, val value: String)
