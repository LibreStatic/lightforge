package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Why a transfer that failed could not land in the folder that was chosen. */
class FolderRefusalTest {
    private val photos = listOf(MediaKind.Image)
    private val videos = listOf(MediaKind.Video)

    @Test
    fun photosAreNotKeptOutsidePicturesAndDcim() {
        assertEquals(MediaKind.Image, refusedKind("Movies/", photos))
        assertEquals(MediaKind.Image, refusedKind("Download/trip", photos + videos))
        assertNull(refusedKind("Pictures/trip", photos))
        assertNull(refusedKind("DCIM/", photos + videos))
    }

    @Test
    fun videosAreAlsoKeptInMovies() {
        assertNull(refusedKind("Movies/", videos))
        assertEquals(MediaKind.Video, refusedKind("Music/", videos))
    }

    @Test
    fun aFolderAndroidTakesExplainsNothing() {
        assertNull(refusedKind("Android/media/com.example", photos))
        assertNull(refusedKind("Music/", emptyList()))
    }
}
