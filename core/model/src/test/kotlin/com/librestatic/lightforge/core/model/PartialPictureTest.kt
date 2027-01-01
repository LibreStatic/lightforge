package com.librestatic.lightforge.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartialPictureTest {
    private val fill = 0xff808080.toInt()

    @Test fun aFlatPictureShowsNothing() = assertTrue(pictureShowsNothing(IntArray(100) { fill }))

    @Test fun decoderNoiseIsNotAPicture() =
        assertTrue(pictureShowsNothing(IntArray(100) { if (it < 50) 0xff848484.toInt() else fill }))

    @Test fun aFewRowsAreEnough() =
        assertFalse(pictureShowsNothing(IntArray(100) { if (it < 5) 0xff000000.toInt() else fill }))
}
