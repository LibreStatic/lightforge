package com.librestatic.lightforge.core.mediastore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchRenameOrderingTest {
    private fun e(from: String, to: String, folder: String = "f") = RenameOrderEntry(folder, from, to)

    /** Replays the steps on a folder and fails when a target name is ever already taken. */
    private fun replay(entries: List<RenameOrderEntry>, steps: List<RenameStep>): Map<Int, String> {
        val names = entries.indices.associateWith { entries[it].from }.toMutableMap()
        steps.forEach { step ->
            val taken = names.filter { (i, n) -> i != step.index && entries[i].folderKey == entries[step.index].folderKey && n.equals(step.toName, true) }
            assertTrue("${step.toName} was taken", taken.isEmpty())
            names[step.index] = step.toName
        }
        return names
    }

    @Test fun independentRenamesNeedNoTemporaryName() {
        val entries = listOf(e("a.jpg", "x.jpg"), e("b.jpg", "y.jpg"))
        val steps = BatchRenameOrdering.order(entries)
        assertEquals(2, steps.size)
        assertTrue(steps.none { it.temporary })
    }

    @Test fun shiftIsOrderedWithoutTemporaryName() {
        val entries = listOf(e("1.jpg", "2.jpg"), e("2.jpg", "3.jpg"), e("3.jpg", "4.jpg"))
        val steps = BatchRenameOrdering.order(entries)
        assertTrue(steps.none { it.temporary })
        assertEquals(listOf("2.jpg", "3.jpg", "4.jpg"), replay(entries, steps).toSortedMap().values.toList())
    }

    @Test fun swapUsesOneTemporaryName() {
        val entries = listOf(e("a.jpg", "b.jpg"), e("b.jpg", "a.jpg"))
        val steps = BatchRenameOrdering.order(entries)
        assertEquals(1, steps.count { it.temporary })
        assertEquals(3, steps.size)
        assertEquals(listOf("b.jpg", "a.jpg"), replay(entries, steps).toSortedMap().values.toList())
    }

    @Test fun caseOnlyChangeIsNotACycle() {
        val steps = BatchRenameOrdering.order(listOf(e("a.jpg", "A.jpg")))
        assertEquals(listOf(RenameStep(0, "A.jpg", false)), steps)
    }

    @Test fun foldersAreIndependent() {
        val entries = listOf(e("a.jpg", "b.jpg", "one"), e("b.jpg", "a.jpg", "two"))
        val steps = BatchRenameOrdering.order(entries)
        assertTrue(steps.none { it.temporary })
    }
}
