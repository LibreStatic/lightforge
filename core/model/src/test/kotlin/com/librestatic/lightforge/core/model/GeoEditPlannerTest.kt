package com.librestatic.lightforge.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class GeoEditPlannerTest {
    private fun key(id: Long) = MediaKey("external", id)
    private fun input(id: Long, mime: String, hasLocation: Boolean, kind: MediaKind = MediaKind.Image) =
        GeoEditInput(key(id), kind, mime, hasLocation)

    private val set = GeoEditMode.Set(GeoCoordinate(1.0, 2.0))

    @Test fun classifiesFormats() {
        assertEquals(GeoEditTarget.Exif, GeoEditPlanner.classify("image/jpeg", MediaKind.Image))
        assertEquals(GeoEditTarget.Exif, GeoEditPlanner.classify(" image/PNG ", MediaKind.Image))
        assertEquals(GeoEditTarget.Exif, GeoEditPlanner.classify("image/webp", MediaKind.Image))
        assertEquals(GeoEditTarget.IndexOnly, GeoEditPlanner.classify("video/mp4", MediaKind.Video))
        for (mime in listOf("image/heic", "image/avif", "image/gif", "image/x-adobe-dng")) {
            assertEquals(GeoEditTarget.Skip(GeoEditSkipReason.UnsupportedFormat), GeoEditPlanner.classify(mime, MediaKind.Image))
        }
    }

    @Test fun emptyInput() {
        assertEquals(emptyList<GeoEditItemPlan>(), GeoEditPlanner.plan(emptyList(), set))
        assertEquals(GeoEditSummary(0, 0, 0, 0, 0, 0), GeoEditPlanner.summarize(emptyList()))
    }

    @Test fun setDistinguishesAddedFromOverwritten() {
        val plan = GeoEditPlanner.plan(listOf(input(1, "image/jpeg", false), input(2, "image/jpeg", true)), set)
        assertEquals(listOf(GeoEditOutcome.Added, GeoEditOutcome.Overwritten), plan.map { it.outcome })
        assertEquals(listOf(key(1), key(2)), plan.map { it.key })
    }

    @Test fun removeWithoutLocationIsNotChanged() {
        val plan = GeoEditPlanner.plan(listOf(input(1, "image/jpeg", false), input(2, "image/jpeg", true)), GeoEditMode.Remove)
        assertEquals(listOf(GeoEditOutcome.NotChanged, GeoEditOutcome.Removed), plan.map { it.outcome })
    }

    @Test fun summaryCountsEditableItemsOnly() {
        val inputs = listOf(
            input(1, "image/jpeg", true),
            input(2, "image/png", false),
            input(3, "video/mp4", true, MediaKind.Video),
            input(4, "image/heic", true),
        )
        assertEquals(
            GeoEditSummary(exifCount = 2, indexOnlyCount = 1, skippedCount = 1, overwrittenCount = 2, removedCount = 0, notChangedCount = 0),
            GeoEditPlanner.summarize(GeoEditPlanner.plan(inputs, set)),
        )
        assertEquals(
            GeoEditSummary(exifCount = 2, indexOnlyCount = 1, skippedCount = 1, overwrittenCount = 0, removedCount = 2, notChangedCount = 1),
            GeoEditPlanner.summarize(GeoEditPlanner.plan(inputs, GeoEditMode.Remove)),
        )
    }
}
