package com.librestatic.lightforge.core.model

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {
    private fun sorted(vararg names: String) = names.toList().shuffled(Random(3)).sortedWith(NaturalOrder)

    @Test fun numbersCompareByValue() {
        val names = arrayOf("IMG 1.jpg", "IMG 2.jpg", "IMG 10.jpg", "IMG 100.jpg", "IMG 20000000000000000000.jpg")
        assertEquals(names.toList(), sorted(*names))
    }

    @Test fun leadingZerosDoNotCount() {
        assertEquals(0, NaturalOrder.compare("a007.jpg", "a7.jpg"))
        assertEquals(listOf("a000", "a01", "a2", "a0010"), sorted("a000", "a01", "a2", "a0010"))
        assertNotEquals(0, NaturalOrder.Total.compare("a007.jpg", "a7.jpg"))
    }

    @Test fun mixedNamesPutPunctuationThenNumbersThenLetters() {
        assertEquals(listOf("(copy)", "2020", "12000", "beach", "beach 2", "beach10"), sorted("(copy)", "2020", "12000", "beach", "beach 2", "beach10"))
    }

    @Test fun caseAndAccentsAreIgnored() {
        assertEquals(0, NaturalOrder.compare("Árbol", "arbol"))
        assertEquals(0, NaturalOrder.compare("CAFÉ 03", "cafe 3"))
        assertEquals(listOf("nadar", "ñandú", "nube", "oso"), sorted("nadar", "ñandú", "nube", "oso"))
        assertEquals(0, NaturalOrder.compare("foto ٣", "foto 3"))
    }

    @Test fun pathsKeepAFolderTogether() {
        val files = listOf(
            "DCIM/Trip/" to "9.jpg", "DCIM/Trip/" to "z.jpg", "DCIM/Trip/a/" to "1.jpg", "DCIM/Trip 2/" to "1.jpg", "DCIM/Trip 10/" to "1.jpg",
        )
        val shuffled = files.shuffled(Random(5))
        assertEquals(files, shuffled.sortedWith { a, b -> NaturalOrder.comparePaths(a.first, a.second, b.first, b.second) })
        assertEquals(files, shuffled.sortedWith { a, b -> NaturalOrder.compareKeys(NaturalOrder.pathKey(a.first, a.second), NaturalOrder.pathKey(b.first, b.second)) })
    }

    @Test fun comparingNamesAndComparingKeysAgree() {
        val random = Random(11)
        val alphabet = "aAbZ019 0._-(é😀\uFF5E".codePoints().toArray()
        val names = List(700) {
            buildString { repeat(random.nextInt(0, 14)) { appendCodePoint(alphabet[random.nextInt(alphabet.size)]) } }
        } + "123456789012" + "123456789" + "12345678" + "0" + ""
        for (a in names) for (b in names) {
            val byKey = NaturalOrder.compareKeys(NaturalOrder.key(a), NaturalOrder.key(b))
            assertEquals("$a | $b", Integer.signum(byKey), Integer.signum(NaturalOrder.compare(a, b)))
            // UTF-8 bytes, which is what the database compares.
            val bytes = java.util.Arrays.compareUnsigned(NaturalOrder.key(a).toByteArray(), NaturalOrder.key(b).toByteArray())
            assertEquals("$a | $b", Integer.signum(byKey), Integer.signum(bytes))
        }
    }

    @Test fun shuffleIsStableForASeedAndChangesWithIt() {
        val ids = (1L..2_000L).toList()
        val first = ids.sortedBy { ShuffleOrder.rank(it, 7) }
        assertEquals(first, ids.reversed().sortedBy { ShuffleOrder.rank(it, 7) })
        assertNotEquals(ids, first)
        assertNotEquals(first, ids.sortedBy { ShuffleOrder.rank(it, 8) })
        assertTrue(ids.map { ShuffleOrder.rank(it, 7) }.toSet().size > 1_990)
        // Neighbours are not simply the next id, forwards or backwards.
        assertTrue(first.zipWithNext().count { (a, b) -> kotlin.math.abs(a - b) == 1L } < 20)
    }
}
