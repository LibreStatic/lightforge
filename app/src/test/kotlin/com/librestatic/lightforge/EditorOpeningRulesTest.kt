package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaStoreRecord
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorOpeningRulesTest {
    private val key = MediaKey("external_primary", 7)
    private val listed = TimelineMedia(
        key = key, kind = MediaKind.Video, generationModified = 12, timelineSortMillis = 0,
        width = 1920, height = 1080, durationMillis = 4_000, dateExpiresMillis = null,
        isFavorite = false, isTrashed = false,
    )
    private val actual = MediaStoreRecord(
        key = key, kind = MediaKind.Video, mimeType = "video/mp4", displayName = "v.mp4", sizeBytes = 1,
        width = 1920, height = 1080, durationMillis = 4_000, orientationDegrees = 0, dateTakenMillis = null,
        dateAddedSeconds = 0, dateModifiedSeconds = 0, generationAdded = 5, generationModified = 12,
        bucketId = null, bucketDisplayName = null, relativePath = null, isFavorite = false, isTrashed = false,
    )

    @Test fun rowThatChangedAfterListingOpensAsItIsNow() {
        val decision = videoToEdit(listed, actual.copy(generationModified = 36), 4_000)
        assertEquals(36, (decision as VideoToEdit.Ready).media.generationModified)
        assertEquals(5, decision.generationAdded)
    }

    @Test fun recordingWithoutALengthInMediaStoreTakesTheFilesOwn() {
        val decision = videoToEdit(listed.copy(durationMillis = 0), actual.copy(durationMillis = 0), 3_900)
        assertEquals(3_900, (decision as VideoToEdit.Ready).media.durationMillis)
    }

    @Test fun whatCannotBeEditedSaysWhetherRetryCanHelp() {
        assertTrue((videoToEdit(listed, null, 0) as VideoToEdit.Refused).canRetry)
        // The file cannot be read yet: one more try, then no more.
        assertTrue((videoToEdit(listed, actual, null) as VideoToEdit.Refused).canRetry)
        assertFalse((videoToEdit(listed, actual, null, lengthFailedBefore = true) as VideoToEdit.Refused).canRetry)
        // The file was read and has no length: waiting changes nothing.
        assertFalse((videoToEdit(listed, actual, 0) as VideoToEdit.Refused).canRetry)
        assertFalse((videoToEdit(listed, actual.copy(isTrashed = true), 4_000) as VideoToEdit.Refused).canRetry)
    }

    @Test fun photoThatNeverShowedLeavesTheEditorUnlessThereAreEdits() {
        assertEquals(UnreadablePhoto.Leave, unreadablePhoto(hasPreview = false, hasEdits = false))
        assertEquals(UnreadablePhoto.KeepEdits, unreadablePhoto(hasPreview = false, hasEdits = true))
        assertEquals(UnreadablePhoto.KeepEdits, unreadablePhoto(hasPreview = true, hasEdits = true))
        assertEquals(UnreadablePhoto.Stay, unreadablePhoto(hasPreview = true, hasEdits = false))
    }

    @Test fun retryIsOfferedOnlyWhenItCanHelp() {
        assertTrue(photoRetryCanHelp(OutOfMemoryError()))
        assertFalse(photoRetryCanHelp(java.io.FileNotFoundException()))
        assertFalse(photoRetryCanHelp(java.io.IOException("damaged")))
    }

    @Test fun draftIsRestoredOnlyOntoTheVeryFileItWasMadeFor() {
        fun matches(rowModified: Long = 12, changed: MediaStoreRecord = actual, expected: Long = 4_000) = videoIsAsListed(
            listed, rowAccessible = true, rowIsVideo = true, rowTrashed = false,
            rowGenerationModified = rowModified, rowGenerationAdded = 5, actual = changed,
            durationMillis = changed.durationMillis, expectedDurationMillis = expected,
        )
        assertTrue(matches())
        assertFalse(matches(rowModified = 36, changed = actual.copy(generationModified = 36)))
        assertFalse(matches(changed = actual.copy(generationModified = 36)))
        assertFalse(matches(changed = actual.copy(durationMillis = 5_000)))
        assertFalse(matches(changed = actual.copy(generationAdded = 9)))
    }
}
