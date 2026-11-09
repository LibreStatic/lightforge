package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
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
class DateEditJournalTest {
    @get:Rule val folder = TemporaryFolder()

    private fun batch(id: String, createdAt: Long) = DateEditBatch(
        id = id,
        createdAtMillis = createdAt,
        entries = listOf(
            DateEditJournalEntry(
                MediaKey("external_primary", 7), MediaKind.Image,
                ExifDateSnapshot("2020:01:01 00:00:00", null, "2020:01:02 00:00:00", "+01:00", null, null),
                previousTimelineSortMillis = 111L, previousDateTakenMillis = null, newMillis = 999L,
            ),
            DateEditJournalEntry(MediaKey("external_primary", 8), MediaKind.Video, null, null, 5L, 1_000L),
        ),
    )

    @Test fun roundTrip() {
        val journal = DateEditJournal(File(folder.root, "nested/journal"))
        val b = batch("11111111-1111-1111-1111-111111111111", 10)
        journal.write(b)
        assertEquals(b, journal.read(b.id))
    }

    @Test fun missingIsNull() = assertNull(DateEditJournal(folder.root).read("22222222-2222-2222-2222-222222222222"))

    @Test fun corruptFileReadsAsNullAndIsSkippedByLatest() {
        val journal = DateEditJournal(folder.root)
        val good = batch("33333333-3333-3333-3333-333333333333", 5)
        journal.write(good)
        File(folder.root, "44444444-4444-4444-4444-444444444444.json").writeText("{\"id\": \"x\", \"entr")
        assertNull(journal.read("44444444-4444-4444-4444-444444444444"))
        assertEquals(good, journal.latest())
    }

    @Test fun latestPicksNewestAndDeleteRemoves() {
        val journal = DateEditJournal(folder.root)
        val old = batch("55555555-5555-5555-5555-555555555555", 1)
        val new = batch("66666666-6666-6666-6666-666666666666", 2)
        journal.write(new); journal.write(old)
        assertEquals(new, journal.latest())
        journal.delete(new.id)
        assertEquals(old, journal.latest())
        journal.delete(old.id)
        assertNull(journal.latest())
    }

    @Test fun overwriteLeavesNoTempFile() {
        val journal = DateEditJournal(folder.root)
        val b = batch("77777777-7777-7777-7777-777777777777", 3)
        journal.write(b); journal.write(b.copy(createdAtMillis = 4))
        assertEquals(4L, journal.read(b.id)!!.createdAtMillis)
        assertEquals(listOf("${b.id}.json"), folder.root.list()!!.toList())
    }
}
