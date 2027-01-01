package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.PhysicalAlbumRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhysicalAlbumNameTest {
    @Test
    fun onlyRepeatedVisibleNamesShowParents() {
        val pictures = PhysicalAlbumRow("primary", 1, "Lightforge", "Pictures/Lightforge/", 26, 0, null, true)
        val movies = pictures.copy(bucketId = 2, displayName = null, relativePath = "Movies/Lightforge/")
        val unique = pictures.copy(bucketId = 3, displayName = "Camera", relativePath = "DCIM/Camera/")
        val duplicates = duplicateAlbumNames(listOf(pictures, movies, unique))
        assertEquals("Pictures", pictures.summary(duplicates).parentPath)
        assertEquals("Movies", movies.summary(duplicates).parentPath)
        assertNull(unique.summary(duplicates).parentPath)
        assertNull(pictures.copy(relativePath = "Lightforge/").summary(duplicates).parentPath)
    }

    @Test
    fun displayNameWins() = assertEquals("Trips", physicalAlbumName("Trips", "Pictures/Other/"))

    @Test
    fun blankDisplayNameFallsBackToLastPathSegment() {
        assertEquals("Lightforge", physicalAlbumName(" ", "Pictures/Lightforge/"))
        assertEquals("Screenshots", physicalAlbumName(null, "DCIM/Screenshots"))
    }

    @Test
    fun noInformationGivesNull() {
        assertNull(physicalAlbumName(null, null))
        assertNull(physicalAlbumName("", "/"))
    }
}
