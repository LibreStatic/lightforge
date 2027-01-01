package com.librestatic.lightforge.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownMediaDetailsTest {
    private fun raw(generation: Long, taken: Long? = null, addedGeneration: Long = 1) = MediaItemEntity(
        volumeName = "external_primary", mediaStoreId = 7, mediaType = 1, mimeType = "image/jpeg", displayName = "a.jpg",
        sizeBytes = 1, width = 0, height = 0, durationMillis = 0, orientationDegrees = 0, dateTakenMillis = taken,
        dateAddedSeconds = 900, dateModifiedSeconds = 900, timelineSortMillis = taken ?: 900_000, generationAdded = addedGeneration,
        generationModified = generation, bucketId = null, bucketDisplayName = null, relativePath = null, isFavorite = false,
        isTrashed = false, isAccessible = true, lastSeenScanId = 0, needsProbe = true,
    )

    private fun known(generation: Long) = KnownMediaGeneration(
        mediaStoreId = 7, generationModified = generation, durationMillis = 0, width = 40, isAnimated = true, height = 30,
        needsProbe = false, dateTakenMillis = 5_000, timelineSortMillis = 5_000, generationAdded = 1,
    )

    @Test
    fun anUnchangedFileKeepsTheDateReadFromIt() {
        val row = raw(3).keepingKnownDetails(known(3))
        assertEquals(5_000L, row.dateTakenMillis)
        assertEquals(5_000L, row.timelineSortMillis)
        assertEquals(40, row.width)
        assertTrue(row.isAnimated)
        assertFalse(row.needsProbe)
    }

    @Test
    fun aRewrittenFileWithoutADateStaysInItsPlaceUntilItIsReadAgain() {
        val row = raw(4).keepingKnownDetails(known(3))
        assertNull(row.dateTakenMillis)
        assertEquals(5_000L, row.timelineSortMillis)
        assertTrue(row.needsProbe)
    }

    @Test
    fun aVideoHasNoDateToReadSoItDoesNotKeepItsPlace() {
        val video = raw(4).copy(mediaType = 3, mimeType = "video/x-flv")
        assertEquals(900_000L, video.keepingKnownDetails(known(3)).timelineSortMillis)
    }

    @Test
    fun aDateFromMediaStoreWins() {
        for (generation in 3L..4L) {
            val row = raw(generation, taken = 8_000).keepingKnownDetails(known(3))
            assertEquals(8_000L, row.dateTakenMillis)
            assertEquals(8_000L, row.timelineSortMillis)
        }
    }

    @Test
    fun aReusedIdDoesNotInheritAnotherFilesDate() {
        val row = raw(4, addedGeneration = 4)
        assertEquals(row, row.keepingKnownDetails(known(3)))
        assertEquals(row, row.keepingKnownDetails(null))
    }
}
