package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class WholePictureTest {
    private val cell = IntSize(300, 300)

    @Test
    fun thePictureKeepsItsShapeInsideTheCell() {
        assertEquals(IntSize(300, 225), wholePictureSize(cell, 4f / 3, minSide = 100))
        assertEquals(IntSize(225, 300), wholePictureSize(cell, 3f / 4, minSide = 100))
        assertEquals(IntSize(300, 300), wholePictureSize(cell, 1f, minSide = 100))
        // The large tiles of Photos are not square.
        assertEquals(IntSize(400, 300), wholePictureSize(IntSize(600, 300), 4f / 3, minSide = 100))
    }

    @Test
    fun theMarksOverAThinPictureKeepTheirRoom() {
        assertEquals(IntSize(300, 100), wholePictureSize(cell, 8f, minSide = 100))
        assertEquals(IntSize(100, 300), wholePictureSize(cell, 1f / 8, minSide = 100))
        assertEquals("never more than the cell", IntSize(60, 60), wholePictureSize(IntSize(60, 60), 8f, minSide = 100))
    }
}
