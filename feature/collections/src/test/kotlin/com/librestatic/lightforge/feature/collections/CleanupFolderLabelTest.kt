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
}
