package com.librestatic.lightforge.feature.remotebackup

import com.librestatic.lightforge.feature.settings.BackupManifest
import com.librestatic.lightforge.feature.settings.LocalBackupOrganizationReview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryRestoreChoiceTest {
    private val entry =
        BackupManifest.Entry(BackupManifest.path(0), "a.jpg", "image/jpeg", 3, "a".repeat(64))
    private val plain = BackupManifest(listOf(entry))
    private val organized =
        BackupManifest(listOf(entry), BackupManifest.Organization(1, 3, "b".repeat(64)))

    private fun review(omitted: Int = 0, canRestore: Boolean = true) =
        LocalBackupOrganizationReview(emptyList(), 1, omitted, 0, 0, canRestore)

    @Test
    fun backupWithoutOrganizationRestoresItsPhotos() {
        val choice = galleryRestoreChoice(plain, null, allowPartial = false)
        assertEquals(GalleryRestoreChoice.PhotosOnly, choice)
        assertTrue(choice.allowed)
    }

    @Test
    fun completeOrganizationNeedsNoConsent() {
        assertEquals(
            GalleryRestoreChoice.Everything,
            galleryRestoreChoice(organized, review(), allowPartial = false),
        )
    }

    @Test
    fun partialOrganizationWaitsForConsent() {
        val waiting = galleryRestoreChoice(organized, review(omitted = 2), allowPartial = false)
        assertEquals(GalleryRestoreChoice.NeedsConsent, waiting)
        assertFalse(waiting.allowed)
        assertEquals(
            GalleryRestoreChoice.Everything,
            galleryRestoreChoice(organized, review(omitted = 2), allowPartial = true),
        )
    }

    @Test
    fun organizationThatCannotBeReadIsNeverDroppedSilently() {
        listOf(null, review(canRestore = false)).forEach { organization ->
            val choice = galleryRestoreChoice(organized, organization, allowPartial = true)
            assertEquals(GalleryRestoreChoice.Unavailable, choice)
            assertFalse(choice.allowed)
        }
    }
}
