package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.GeoEditFailReason
import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.GeoEditMode
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.places.RecentPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeoEditBatchLogicTest {
    private val paris = GeoCoordinate(48.8566, 2.3522)
    private val madrid = GeoCoordinate(40.5, -3.0)
    private fun key(id: Long) = MediaKey("external_primary", id)
    private fun source(id: Long, mime: String = "image/jpeg", kind: MediaKind = MediaKind.Image, location: GeoCoordinate? = null) =
        GeoEditSource(key(id), kind, mime, "f$id", location)

    @Test fun setBuildsFileAndIndexItemsAndLeavesUnsupportedOut() {
        val built = GeoEditBatchLogic.build(
            listOf(source(1, location = madrid), source(2, "video/mp4", MediaKind.Video), source(3, "image/heic")),
            GeoEditMode.Set(paris),
        )
        assertEquals(listOf(true, false), built.items.map { it.writesFile })
        assertEquals(1, built.unsupported)
        assertEquals(0, built.notChanged)
        assertEquals(paris, built.items[0].coordinate)
        assertEquals(listOf(madrid, null), built.journalEntries.map { it.previousLocation })
        assertEquals(listOf(paris, paris), built.journalEntries.map { it.newLocation })
        assertEquals(listOf(null, null), built.journalEntries.map { it.snapshot })
    }

    @Test fun removeSkipsItemsWithoutALocationAndCountsThemAsNotChanged() {
        val built = GeoEditBatchLogic.build(listOf(source(1, location = madrid), source(2)), GeoEditMode.Remove)
        assertEquals(listOf(key(1)), built.items.map { it.key })
        assertNull(built.items[0].coordinate)
        assertNull(built.journalEntries[0].newLocation)
        assertEquals(1, built.notChanged)
    }

    @Test fun summaryCountsWhatTheConfirmationShows() {
        val sources = listOf(source(1, location = madrid), source(2), source(3, "video/mp4", MediaKind.Video), source(4, "image/gif"))
        val set = GeoEditBatchLogic.summary(sources, GeoEditMode.Set(paris))
        assertEquals(1, set.overwrittenCount)
        assertEquals(1, set.indexOnlyCount)
        assertEquals(1, set.skippedCount)
        val remove = GeoEditBatchLogic.summary(sources, GeoEditMode.Remove)
        assertEquals(1, remove.removedCount)
        assertEquals(2, remove.notChangedCount)
    }

    @Test fun summarizeApplyAttributesEveryFileToExactlyOneBucket() {
        val built = GeoEditBatchLogic.build(
            listOf(source(1), source(2), source(3), source(4), source(5, "video/mp4", MediaKind.Video)), GeoEditMode.Set(paris),
        )
        val pending = GeoEditPending("b", false, ArrayList(built.items), unsupportedAtPlan = 2, notChangedAtPlan = 1)
        val result = GeoEditBatchLogic.summarizeApply(
            1, pending, written = setOf(key(1)),
            failures = mapOf(key(2) to GeoEditFailReason.ReadOnly, key(3) to GeoEditFailReason.IoError),
            indexOnlyApplied = true, cancelled = false, undoBatchId = "b",
        )
        assertEquals(1, result.changed)
        assertEquals(1, result.readOnly)
        // Key 4 was never granted by the system: an error, not "not changed".
        assertEquals(2, result.ioError)
        assertEquals(2, result.unsupported)
        assertEquals(1, result.notChanged)
        assertEquals(1, result.indexOnly)
    }

    @Test fun appliedEntriesKeepWrittenFilesAndOnlyAppliedVideos() {
        val built = GeoEditBatchLogic.build(listOf(source(1), source(2, "video/mp4", MediaKind.Video)), GeoEditMode.Set(paris))
        val batch = com.librestatic.lightforge.core.mediastore.GeoEditBatch("b", 1L, built.journalEntries)
        assertEquals(listOf(key(2)), GeoEditBatchLogic.appliedEntries(batch, indexOnlyApplied = true).map { it.key })
        assertEquals(emptyList<MediaKey>(), GeoEditBatchLogic.appliedEntries(batch, indexOnlyApplied = false).map { it.key })
    }

    @Test fun recentsKeepTheLastFiveNewestFirstAndMergeNearbyPoints() {
        var recents = emptyList<RecentPlace>()
        (1..6).forEach { recents = RecentPlacesCodec.push(recents, RecentPlace("P$it", it.toDouble(), 0.0)) }
        assertEquals(listOf("P6", "P5", "P4", "P3", "P2"), recents.map { it.label })
        recents = RecentPlacesCodec.push(recents, RecentPlace("Again", 4.0001, 0.0001))
        assertEquals(listOf("Again", "P6", "P5", "P3", "P2"), recents.map { it.label })
    }

    @Test fun recentsRoundTripAndIgnoreCorruptLines() {
        val places = listOf(RecentPlace("Paris, France", 48.8566, 2.3522), RecentPlace("Lima", -12.04, -77.03))
        assertEquals(places, RecentPlacesCodec.decode(RecentPlacesCodec.encode(places)))
        assertEquals(places.take(1), RecentPlacesCodec.decode("garbage\n91\t0\tbad\n48.8566\t2.3522\tParis, France\n\t\t"))
        assertEquals(emptyList<RecentPlace>(), RecentPlacesCodec.decode(null))
    }
}
