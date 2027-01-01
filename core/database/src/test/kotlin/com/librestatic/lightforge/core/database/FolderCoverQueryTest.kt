package com.librestatic.lightforge.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderCoverQueryTest {
    private val mimes = FolderCoverUndecodableMimes.split(',').map { it.trim().trim('\'') }.toSet()

    @Test
    fun svgIsNeverPreferredAsACover() {
        assertTrue("image/svg+xml" in mimes)
        assertTrue(mimes.all { it == it.lowercase() })
    }

    @Test
    fun commonPhotoAndVideoTypesStayEligible() {
        assertEquals(emptySet<String>(), mimes intersect setOf("image/jpeg", "image/png", "image/gif", "video/mp4"))
    }
}
