package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.preferences.AudioSettings
import com.librestatic.lightforge.feature.scheduledbackup.BackupCandidate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AudioBackupTest {
    private val song = AudioItemEntity(
        volumeName = "external_primary", mediaStoreId = 7, kind = "music", mimeType = "audio/mpeg", displayName = "song.mp3",
        title = "Song", artist = null, album = null, albumId = null, trackNumber = null, sizeBytes = 100, durationMillis = 1_000,
        dateTakenMillis = null, dateAddedSeconds = 1, dateModifiedSeconds = 2, timelineSortMillis = 3, generationAdded = 4,
        generationModified = 5, bucketId = 6, bucketDisplayName = "Music", relativePath = "Music/", isFavorite = false,
        isTrashed = false, dateExpiresSeconds = null, isAccessible = true, lastSeenScanId = 0,
        nameSortKey = "song", pathSortKey = "song",
    )

    /** What the person did not ask for never leaves the phone. */
    @Test
    fun audioIsNotCopiedUntilItIsTurnedOn() = runBlocking {
        assertFalse(AudioSettings().includeInBackups)

        val copied = audioForBackup(AudioSettings()) { error("The audio was read") }

        assertEquals(emptyList<BackupCandidate>(), copied)
    }

    @Test
    fun onceTurnedOnTheKindsThatAreShownAreCopied() = runBlocking {
        val asked = ArrayList<String>()

        val copied = audioForBackup(AudioSettings(includeInBackups = true, kinds = setOf(AudioKind.Music))) { asked += it; listOf(song) }

        assertEquals(listOf("music"), asked)
        assertEquals(BackupCandidate(7, "external_primary", 5, "song.mp3", 100, 6, false, "audio/mpeg", 2, 2), copied.single())
    }
}
