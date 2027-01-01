package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.PlacesMediaRow
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacePhotoMappingTest {
    private val row = PlacesMediaRow(
        "external_primary", 7, 1.5, 2.5, 1_000, 3,
        mediaType = 1, displayName = "IMG_7.jpg", durationMillis = 0, isFavorite = true, needsProbe = false,
    )

    @Test
    fun aPlacePhotoCarriesWhatItsTileShows() {
        val photo = row.toPlacePhoto()
        assertEquals(MediaKey("external_primary", 7), photo.key)
        assertEquals(1_000L, photo.timelineSortMillis)
        assertEquals(3L, photo.generation)
        assertEquals("IMG_7.jpg", photo.displayName)
        assertEquals(MediaKind.Image, photo.kind)
        assertTrue(photo.isFavorite)
        assertFalse(photo.detailsPending)
    }

    @Test
    fun aVideoKeepsItsLengthAndWhetherItIsStillUnknown() {
        val photo = row.copy(mediaType = 3, durationMillis = 42_000, needsProbe = true).toPlacePhoto()
        assertEquals(MediaKind.Video, photo.kind)
        assertEquals(42_000L, photo.durationMillis)
        assertTrue(photo.detailsPending)
    }
}
