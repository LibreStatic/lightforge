package com.librestatic.lightforge.core.model

import java.text.Normalizer
import java.util.Locale

/**
 * The one order of names in the app: "IMG 2" before "IMG 10", "007" next to "7", capital letters and accents ignored.
 *
 * The library keeps [key] next to each name so a paged query can order by it, and every list in memory compares with
 * [compare], which gives exactly the order of the keys. A stored key cannot follow the phone's language, so letters are
 * folded the same way everywhere: "é" sorts with "e" and "ñ" with "n".
 *
 * Changing what [key] returns needs a database migration that writes the stored keys again.
 */
object NaturalOrder : Comparator<String> {
    /**
     * Text whose plain order is the natural order of [name]. A run of digits becomes its length without leading zeros
     * followed by those digits, so a shorter number comes first; other characters lose their case and accents.
     */
    fun key(name: String): String {
        val folded = fold(name)
        val out = StringBuilder(folded.length + 8)
        var i = 0
        while (i < folded.length) {
            if (!folded[i].isAsciiDigit()) {
                out.append(folded[i++])
                continue
            }
            var end = i
            while (end < folded.length && folded[end].isAsciiDigit()) end++
            while (i < end && folded[i] == '0') i++
            val length = end - i
            // One character for the usual lengths; a longer number starts with 9 and spells its length out.
            if (length < 9) out.append(length) else out.append('9').append(length.coerceAtMost(9999).toString().padStart(4, '0'))
            out.append(folded, i, end)
            i = end
        }
        return out.toString()
    }

    /**
     * The key of the file [name] in [folder] ("DCIM/Trip/"). A folder's own files stay together: after them come those of
     * the folders inside it, then those of "Trip 2".
     */
    fun pathKey(folder: String, name: String): String = key(sortPath(folder, name))

    /** Orders files the way their path keys do. */
    fun comparePaths(folderA: String, nameA: String, folderB: String, nameB: String): Int =
        compare(sortPath(folderA, nameA), sortPath(folderB, nameB))

    private fun sortPath(folder: String, name: String) = folder.trimEnd('/').replace('/', '\u0002') + '\u0001' + name

    /** Zero for names that differ only in capital letters, accents or leading zeros; use [Total] to tell those apart. */
    override fun compare(a: String, b: String): Int =
        if (a.isAscii() && b.isAscii()) compareAscii(a, b) else compareKeys(key(a), key(b))

    /** [compare], with the exact spelling as the last word, so two different names never tie. */
    val Total: Comparator<String> = Comparator { a, b ->
        val order = compare(a, b)
        if (order != 0) order else String.CASE_INSENSITIVE_ORDER.compare(a, b).let { if (it != 0) it else a.compareTo(b) }
    }

    /** Compares two keys the way the database does, by code point: [String.compareTo] differs for characters such as emoji. */
    fun compareKeys(a: String, b: String): Int {
        val shared = minOf(a.length, b.length)
        for (i in 0 until shared) {
            val x = a[i]
            val y = b[i]
            if (x == y) continue
            if (x.isSurrogate() != y.isSurrogate()) return if (x.isSurrogate()) 1 else -1
            return x.compareTo(y)
        }
        return a.length.compareTo(b.length)
    }

    /** The same answer as comparing keys, without building them: most file names are plain ASCII. */
    private fun compareAscii(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                while (i < a.length && a[i] == '0') i++
                while (j < b.length && b[j] == '0') j++
                val left = i
                val right = j
                while (i < a.length && a[i].isAsciiDigit()) i++
                while (j < b.length && b[j].isAsciiDigit()) j++
                if (i - left != j - right) return (i - left).compareTo(j - right)
                for (k in 0 until i - left) {
                    val order = a[left + k].compareTo(b[right + k])
                    if (order != 0) return order
                }
            } else {
                val order = a[i].asciiLower().compareTo(b[j].asciiLower())
                if (order != 0) return order
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private fun fold(name: String): String {
        if (name.isAscii()) return String(CharArray(name.length) { name[it].asciiLower() })
        val out = StringBuilder(name.length)
        Normalizer.normalize(name, Normalizer.Form.NFD).lowercase(Locale.ROOT).codePoints().forEach { point ->
            when {
                Character.getType(point) == Character.NON_SPACING_MARK.toInt() -> Unit
                // Digits of other scripts count as numbers too.
                Character.isDigit(point) -> out.append(Character.digit(point, 10))
                else -> out.appendCodePoint(point)
            }
        }
        return out.toString()
    }

    private fun String.isAscii(): Boolean {
        for (c in this) if (c.code >= 128) return false
        return true
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'

    private fun Char.asciiLower() = if (this in 'A'..'Z') this + 32 else this
}

/**
 * A shuffled order that stays put while a list is scrolled: each item gets a number from its id and a [seed], and the
 * list is ordered by that number. The database computes the same number with [sql], so a viewer opened from a shuffled
 * grid pages in the order of the grid. A new seed shuffles again.
 */
object ShuffleOrder {
    private const val Prime = 2_147_483_647L

    fun rank(id: Long, seed: Long): Long {
        val (factor, offset) = parameters(seed)
        val mixed = ((id % Prime) * factor + offset) % Prime
        return ((mixed * mixed) % Prime + id % Prime * offset % Prime) % Prime
    }

    /** [rank] of the id in [column] as an SQL expression; it holds only numbers and [column]. */
    fun sql(column: String, seed: Long): String {
        val (factor, offset) = parameters(seed)
        val mixed = "((($column % $Prime) * $factor + $offset) % $Prime)"
        return "((($mixed * $mixed) % $Prime + ($column % $Prime) * $offset % $Prime) % $Prime)"
    }

    /** Two numbers below [Prime], so no product leaves the 64 bits that SQLite and Kotlin share. */
    private fun parameters(seed: Long): Pair<Long, Long> {
        val random = java.util.Random(seed)
        return (1L + random.nextInt(Int.MAX_VALUE - 1)) to (1L + random.nextInt(Int.MAX_VALUE - 1))
    }
}
