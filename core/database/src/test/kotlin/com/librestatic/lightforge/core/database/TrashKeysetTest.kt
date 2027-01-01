package com.librestatic.lightforge.core.database

import org.junit.Assert.assertEquals
import org.junit.Test

class TrashKeysetTest {
    private fun item(expires: Long?, id: Long = 7L) = MediaItemEntity(
        volumeName = "external_primary", mediaStoreId = id, mediaType = 1, mimeType = null, displayName = null,
        sizeBytes = 0, width = 0, height = 0, durationMillis = 0, orientationDegrees = 0, dateTakenMillis = null,
        dateAddedSeconds = 0, dateModifiedSeconds = 0, timelineSortMillis = 123, generationAdded = 0,
        generationModified = 0, bucketId = null, bucketDisplayName = null, relativePath = null, isFavorite = false,
        isTrashed = true, isAccessible = true, lastSeenScanId = 0, dateExpiresSeconds = expires,
    )

    @Test
    fun carriesTheExpiryInsteadOfTheTimelineSortKey() {
        assertEquals(TrashKeyset(1_000L, 7L, "external_primary"), TrashKeyset.of(item(1_000L)))
    }

    @Test
    fun unknownExpirySortsLastLikeTheQuery() {
        assertEquals(Long.MAX_VALUE, TrashKeyset.of(item(null)).expiry)
    }
}
