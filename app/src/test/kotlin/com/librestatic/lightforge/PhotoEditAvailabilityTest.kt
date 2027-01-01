package com.librestatic.lightforge

import com.librestatic.lightforge.feature.viewer.PhotoFailure
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoEditAvailabilityTest {
    private val unreadable = PhotoLoadState.Error(PhotoFailure.CorruptOrUnsupported)

    @Test
    fun vectorFilesAreNeverEditable() {
        assertFalse(photoCanBeEdited("logo.svg", null, null))
        assertFalse(photoCanBeEdited(null, "image/svg+xml", null))
    }

    @Test
    fun aPhotoTheViewerCannotReadIsNotEditable() {
        assertFalse(photoCanBeEdited("broken.jpg", "image/jpeg", unreadable))
        assertTrue(photoCanBeEdited("photo.jpg", "image/jpeg", null))
    }

    @Test
    fun aRawFileStaysEditableWithoutAPreview() {
        assertTrue(photoCanBeEdited("DSC_0001.NEF", null, unreadable))
    }

    @Test
    fun losingAccessDoesNotHideEdit() {
        assertTrue(photoCanBeEdited("photo.jpg", "image/jpeg", PhotoLoadState.Error(PhotoFailure.PermissionLost)))
    }
}
