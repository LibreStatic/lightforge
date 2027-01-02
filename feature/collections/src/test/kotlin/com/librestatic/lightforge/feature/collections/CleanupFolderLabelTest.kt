package com.librestatic.lightforge.feature.collections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CleanupFolderLabelTest {
    @Test fun usesLastSegmentOfRelativePath() =
        assertEquals("Camera", cleanupFolderLabel("DCIM/Camera/", "Other"))

    @Test fun handlesSingleSegmentWithoutTrailingSlash() =
        assertEquals("Download", cleanupFolderLabel("Download", null))

    @Test fun fallsBackToBucketName() {
        assertEquals("WhatsApp Images", cleanupFolderLabel(null, "WhatsApp Images"))
        assertEquals("WhatsApp Images", cleanupFolderLabel("", "WhatsApp Images"))
    }

    @Test fun nullWhenNothingIsKnown() = assertNull(cleanupFolderLabel(null, " "))

    @Test fun parentTellsSameNameFoldersApart() {
        assertEquals("Movies", cleanupFolderParent("Movies/Lightforge/"))
        assertEquals("Pictures", cleanupFolderParent("Pictures/Lightforge/"))
        assertEquals("Android/media/com.whatsapp/WhatsApp/Media", cleanupFolderParent("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"))
    }

    @Test fun topLevelFolderHasNoParent() {
        assertNull(cleanupFolderParent("Download/"))
        assertNull(cleanupFolderParent(""))
        assertNull(cleanupFolderParent(null))
    }
}
