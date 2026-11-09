package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.MediaKey
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class XmpEditJournalTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun roundTripKeepsPacketsAndMissingPackets() {
        val journal = XmpEditJournal(File(folder.root, "nested"))
        val batch = XmpEditBatch(
            "11111111-1111-1111-1111-111111111111", 5,
            listOf(
                XmpEditJournalEntry(MediaKey("external_primary", 1), "<x:xmpmeta/>".toByteArray()),
                XmpEditJournalEntry(MediaKey("external_primary", 2), null),
            ),
        )
        journal.write(batch)
        assertEquals(batch, journal.read(batch.id))
        journal.delete(batch.id)
        assertNull(journal.read(batch.id))
    }

    @Test fun invalidIdsAndGarbageReadAsNull() {
        val journal = XmpEditJournal(folder.root)
        assertNull(journal.read("../x"))
        File(folder.root, "33333333-3333-3333-3333-333333333333.json").writeText("{not json")
        assertNull(journal.read("33333333-3333-3333-3333-333333333333"))
    }
}
