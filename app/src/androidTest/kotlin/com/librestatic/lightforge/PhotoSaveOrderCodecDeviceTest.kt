package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.EditRecipe
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.RawOutputFormat
import com.librestatic.lightforge.feature.photoeditor.PhotoPoint
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoSaveOrderCodecDeviceTest {
    private val source = MediaKey("external_primary", 42)

    @Test fun everythingTheCopyNeedsSurvivesARestart() {
        val order = PhotoSaveOrder(
            recipe = EditRecipe.forSource(source, 7).copy(
                operations = listOf(EditOperation.Crop(0, 100, 900, 1_000), EditOperation.Rotate(90)),
                revision = 3,
            ),
            isRaw = true,
            rawFormat = RawOutputFormat.Tiff16Srgb,
            eraseMarks = listOf(PhotoPoint(0.25f, 0.5f), PhotoPoint(0.75f, 1f)),
            eraseGeometry = listOf(EditOperation.Straighten(2.5f)),
            clipSeed = PhotoPoint(0.1f, 0.9f),
        )
        assertEquals(order, PhotoSaveOrderCodec.decode(source, PhotoSaveOrderCodec.encode(order)))
    }

    @Test fun plainCopyHasNoExtras() {
        val order = PhotoSaveOrder(EditRecipe.forSource(source, 7))
        assertEquals(order, PhotoSaveOrderCodec.decode(source, PhotoSaveOrderCodec.encode(order)))
    }
}
