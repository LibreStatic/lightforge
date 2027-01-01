package com.librestatic.lightforge

import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.selection.MediaQuery
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldTrashTest {
    private val dayMillis = 86_400_000L

    private fun row(id: Long, day: Long, trashed: Boolean = false) = MediaItemEntity(
        volumeName = "external_primary", mediaStoreId = id, mediaType = 1, mimeType = "image/jpeg", displayName = "$id.jpg",
        sizeBytes = 1, width = 1, height = 1, durationMillis = 0, orientationDegrees = 0, dateTakenMillis = day * dayMillis,
        dateAddedSeconds = 1, dateModifiedSeconds = 1, timelineSortMillis = day * dayMillis + 5, generationAdded = 1,
        generationModified = 1, bucketId = 1, bucketDisplayName = "b", relativePath = "b/", isFavorite = false,
        isTrashed = trashed, isAccessible = true, lastSeenScanId = 0,
    )

    private val index = TimelineIndex(listOf(TimelineDayBucket(20, 16), TimelineDayBucket(19, 1)))

    @Test fun hiddenRowsLeaveTheDayCountAtOnce() {
        val visible = index.withoutHidden(listOf(row(1, 20)), ZoneOffset.UTC)
        assertEquals(listOf(15, 1), visible.index!!.days.map { it.count })
        assertEquals(emptySet<Long>(), visible.emptiedDays)
    }

    @Test fun rowsTheIndexAlreadyKnowsAsTrashedAreNotCountedTwice() {
        val visible = index.withoutHidden(listOf(row(1, 20, trashed = true)), ZoneOffset.UTC)
        assertEquals(listOf(16, 1), visible.index!!.days.map { it.count })
    }

    @Test fun aDayWithNothingLeftIsReportedEmptyBeforeAndAfterTheIndexCatchesUp() {
        assertEquals(setOf(19L), index.withoutHidden(listOf(row(1, 19)), ZoneOffset.UTC).emptiedDays)
        val caughtUp = TimelineIndex(listOf(TimelineDayBucket(20, 16)))
        assertEquals(setOf(19L), caughtUp.withoutHidden(listOf(row(1, 19, trashed = true)), ZoneOffset.UTC).emptiedDays)
    }

    @Test fun onlyListsThatHideAtOnceMayWait() {
        assertTrue(MediaQuery.Scope.Timeline.hidesTrashedAtOnce())
        assertTrue(MediaQuery.Scope.VirtualAlbum(1).hidesTrashedAtOnce())
        assertFalse(MediaQuery.Scope.Screenshots.hidesTrashedAtOnce())
    }

    @Test fun aLeavingSelectionBarDoesNotRaiseTheMessage() {
        assertEquals(80.dp, shellStatusBottomTarget(80.dp, 120.dp, overlayStays = false))
        assertEquals(120.dp, shellStatusBottomTarget(0.dp, 120.dp, overlayStays = true))
    }
}
