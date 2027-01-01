package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.MediaKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which files the background pass opens: only rows Android could not describe. */
class SuspiciousFileTest {
    @Test
    fun aPictureWithoutDimensionsIsRead() {
        assertTrue(needsFileProbe(MediaKind.Image, "image/jpeg", 0, 0, 0, 1_000))
        assertFalse(needsFileProbe(MediaKind.Image, "image/jpeg", 0, 640, 480, 1_000))
    }
}
