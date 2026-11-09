package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class BatchRenameJournalTest {
    private fun tempFile() = File.createTempFile("batch-rename", ".txt").also { it.deleteOnExit() }

    @Test fun roundTripsNamesWithTabsAccentsAndNewlines() {
        val journal = BatchRenameJournal(tempFile())
        val entries = listOf(
            BatchRenameEntry(MediaKey("external_primary", 7), MediaKind.Image, "DCIM/Año 2026/", "a\tb.jpg", "ñandú\n1.jpg"),
            BatchRenameEntry(MediaKey("external_primary", 8), MediaKind.Video, "Movies/", "c.mp4", "d.mp4", BatchEntryState.Done),
        )
        journal.write(42L, entries)
        assertEquals(42L to entries, journal.read())
    }

    @Test fun missingFileReadsEmpty() {
        val file = File(System.getProperty("java.io.tmpdir"), "no-such-batch-journal.txt")
        file.delete()
        assertEquals(0L to emptyList<BatchRenameEntry>(), BatchRenameJournal(file).read())
    }

    @Test fun undoEntriesSwapNames() {
        val e = BatchRenameEntry(MediaKey("v", 1), MediaKind.Image, "p/", "old.jpg", "new.jpg", BatchEntryState.Done)
        val back = e.copy(oldName = e.newName, newName = e.oldName, state = BatchEntryState.Pending)
        assertEquals("new.jpg" to "old.jpg", back.oldName to back.newName)
    }
}

class BatchRenameRecoveryTest {
    private fun entry(id: Long, old: String, new: String, state: BatchEntryState = BatchEntryState.Pending) =
        BatchRenameEntry(MediaKey("v", id), MediaKind.Image, "p/", old, new, state)

    @Test fun finishedBatchNeedsNoDecision() {
        val plan = BatchRenameRecovery.plan(listOf(entry(1, "a", "b", BatchEntryState.Done)), emptyMap())
        assertEquals(false, plan.needsDecision)
    }

    @Test fun parkedFileIsRestoredToItsOriginalName() {
        val entries = listOf(entry(1, "a.jpg", "b.jpg"), entry(2, "b.jpg", "a.jpg", BatchEntryState.Done))
        val plan = BatchRenameRecovery.plan(entries, mapOf(MediaKey("v", 1) to "__lfrename_0__.jpg"))
        assertEquals(true, plan.needsDecision)
        assertEquals(listOf("__lfrename_0__.jpg" to "a.jpg"), plan.parked.map { it.oldName to it.newName })
        assertEquals(1, plan.renamed)
    }

    @Test fun halfDoneBatchAdoptsRenamedAndDropsUntouchedAndMissing() {
        val entries = listOf(entry(1, "a", "b"), entry(2, "c", "d"), entry(3, "e", "f"), entry(4, "g", "h", BatchEntryState.Done))
        val plan = BatchRenameRecovery.plan(entries, mapOf(MediaKey("v", 1) to "b", MediaKey("v", 2) to "c", MediaKey("v", 3) to null))
        assertEquals(listOf(BatchEntryState.Done, BatchEntryState.Failed, BatchEntryState.Failed, BatchEntryState.Done), plan.resolved.map { it.state })
        assertEquals(true, plan.needsDecision)
        assertEquals(emptyList<BatchRenameEntry>(), plan.parked)
    }

    @Test fun nothingRenamedAndNothingParkedNeedsNoDecision() {
        val plan = BatchRenameRecovery.plan(listOf(entry(1, "a", "b")), mapOf(MediaKey("v", 1) to "a"))
        assertEquals(false, plan.needsDecision)
    }

    @Test fun restoreEntriesCanAlsoUndoTheRenamedOnes() {
        val entries = listOf(entry(1, "a.jpg", "b.jpg"), entry(2, "c.jpg", "d.jpg", BatchEntryState.Done))
        val plan = BatchRenameRecovery.plan(entries, mapOf(MediaKey("v", 1) to "__lfrename_0__.jpg"))
        assertEquals(1, BatchRenameRecovery.restoreEntries(plan, false).size)
        assertEquals(listOf("d.jpg" to "c.jpg"), BatchRenameRecovery.restoreEntries(plan, true).drop(1).map { it.oldName to it.newName })
    }
}
