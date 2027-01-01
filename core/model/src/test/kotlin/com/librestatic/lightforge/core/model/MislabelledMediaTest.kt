package com.librestatic.lightforge.core.model

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MislabelledMediaTest {
    @get:Rule val folder = TemporaryFolder()

    private val photoNamedAsVideo = MislabelledMedia.Entry(
        "external_primary", 7, MediaKind.Image, "image/jpeg", 640, 480, 0, 21_726, 1_000,
    )

    @Test
    fun anItemIsAddressedWhereAndroidFiledIt() {
        val file = File(folder.root, "mislabelled")
        MislabelledMedia.install(file)
        MislabelledMedia.put(photoNamedAsVideo)

        assertEquals(true, MislabelledMedia.indexedAsVideo("external_primary", 7, false))
        assertEquals(true, MislabelledMedia.indexedAsVideo("external", 7, false))
        assertEquals(MediaKind.Video, MislabelledMedia.indexKind("external_primary", 7, MediaKind.Image))
        // Every other item is where its kind says.
        assertEquals(false, MislabelledMedia.indexedAsVideo("external_primary", 8, false))
        assertEquals(true, MislabelledMedia.indexedAsVideo("1234-abcd", 7, true))
    }

    @Test
    fun whatWasReadSurvivesARestartAndIsForgottenWhenRemoved() {
        val file = File(folder.root, "mislabelled")
        MislabelledMedia.install(file)
        MislabelledMedia.put(photoNamedAsVideo)
        MislabelledMedia.install(File(folder.root, "other"))
        assertNull(MislabelledMedia.find("external_primary", 7))

        MislabelledMedia.install(file)
        assertEquals(photoNamedAsVideo, MislabelledMedia.find("external_primary", 7))

        MislabelledMedia.remove(7)
        MislabelledMedia.install(File(folder.root, "other"))
        MislabelledMedia.install(file)
        assertNull(MislabelledMedia.find("external_primary", 7))
    }
}
