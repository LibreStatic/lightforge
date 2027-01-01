package com.librestatic.lightforge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryReleaseNewsTest {
    @Test fun onlyTheMappedUpdateCanShowNews() {
        assertTrue(shouldPresentNews(140, 143, 143, 140, false, true))
        assertFalse(shouldPresentNews(140, null, 143, 140, false, true))
        assertFalse(shouldPresentNews(140, 143, 142, 140, false, true))
        assertFalse(shouldPresentNews(140, 140, 140, 139, false, true))
        assertFalse(shouldPresentNews(140, 143, 143, 140, false, false))
    }

    @Test fun dismissalAppliesToOneEditionAndOptOutToAll() {
        assertFalse(shouldPresentNews(140, 143, 143, 143, false, true))
        assertTrue(shouldPresentNews(143, 145, 145, 143, false, true))
        assertFalse(shouldPresentNews(143, 145, 145, 143, true, true))
    }
}
