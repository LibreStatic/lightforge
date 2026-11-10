package com.librestatic.lightforge.core.jxl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JxlPolicyTest {
    @Test fun hdrBitmapsNeedApi34() {
        assertFalse(JxlHdrPolicy.platformSupportsHdrBitmaps(30))
        assertFalse(JxlHdrPolicy.platformSupportsHdrBitmaps(33))
        assertTrue(JxlHdrPolicy.platformSupportsHdrBitmaps(34))
        assertTrue(JxlHdrPolicy.platformSupportsHdrBitmaps(36))
    }

    @Test fun thumbnailsGetTheSmallerBudget() {
        assertEquals(JxlMemoryPolicy.THUMBNAIL_BUDGET_MB, JxlMemoryPolicy.budgetMb(512L * 512))
        assertEquals(JxlMemoryPolicy.THUMBNAIL_BUDGET_MB, JxlMemoryPolicy.budgetMb(JxlMemoryPolicy.THUMBNAIL_MAX_TARGET_PIXELS))
        assertEquals(JxlMemoryPolicy.VIEWER_BUDGET_MB, JxlMemoryPolicy.budgetMb(1080L * 2400))
    }
}
