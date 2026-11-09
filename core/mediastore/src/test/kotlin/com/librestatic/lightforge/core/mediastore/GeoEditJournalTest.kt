package com.librestatic.lightforge.core.mediastore

import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.GeoCoordinate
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
class GeoEditJournalTest {
    @get:Rule val folder = TemporaryFolder()

    private fun batch(id: String, createdAt: Long) = GeoEditBatch(
        id = id,
        createdAtMillis = createdAt,
        entries = listOf(
            GeoEditJournalEntry(
                MediaKey("external_primary", 7), MediaKind.Image,
                GpsSnapshot(mapOf(
                    ExifInterface.TAG_GPS_LATITUDE to "10/1,0/1,0/1000",
                    ExifInterface.TAG_GPS_LATITUDE_REF to "S",
                    ExifInterface.TAG_GPS_PROCESSING_METHOD to "GPS",
                )),
                previousLocation = GeoCoordinate(-10.0, 20.5), newLocation = GeoCoordinate(48.8584, 2.2945),
            ),
            GeoEditJournalEntry(MediaKey("external_primary", 8), MediaKind.Video, null, null, null),
            GeoEditJournalEntry(MediaKey("external_primary", 9), MediaKind.Image, GpsSnapshot.Empty, null, GeoCoordinate(0.0, -180.0)),
        ),
    )

    @Test fun roundTrip() {
        val journal = GeoEditJournal(File(folder.root, "nested/journal"))
        val b = batch("11111111-1111-1111-1111-111111111111", 10)
        journal.write(b)
        assertEquals(b, journal.read(b.id))
    }

    @Test fun missingIsNull() = assertNull(GeoEditJournal(folder.root).read("22222222-2222-2222-2222-222222222222"))

    @Test fun corruptFileReadsAsNullAndIsSkippedByLatest() {
        val journal = GeoEditJournal(folder.root)
        val good = batch("33333333-3333-3333-3333-333333333333", 5)
        journal.write(good)
        File(folder.root, "44444444-4444-4444-4444-444444444444.json").writeText("{\"id\": \"x\", \"entr")
        assertNull(journal.read("44444444-4444-4444-4444-444444444444"))
        assertEquals(good, journal.latest())
    }

    @Test fun latestPicksNewestAndDeleteRemoves() {
        val journal = GeoEditJournal(folder.root)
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
        val journal = GeoEditJournal(folder.root)
        val b = batch("77777777-7777-7777-7777-777777777777", 3)
        journal.write(b); journal.write(b.copy(createdAtMillis = 4))
        assertEquals(4L, journal.read(b.id)!!.createdAtMillis)
        assertEquals(listOf("${b.id}.json"), folder.root.list()!!.toList())
    }
}
