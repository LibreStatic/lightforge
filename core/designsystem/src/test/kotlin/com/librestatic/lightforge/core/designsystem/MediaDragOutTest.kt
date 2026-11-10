package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.input.pointer.PointerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaDragOutTest {
    @Test
    fun `mouse and stylus drag at once whatever the selection`() {
        for (type in listOf(PointerType.Mouse, PointerType.Stylus)) {
            assertEquals(DragOutArming.Immediate, dragOutArming(type, touchArmed = false))
            assertEquals(DragOutArming.Immediate, dragOutArming(type, touchArmed = true, touchAllowed = false))
        }
    }

    @Test
    fun `touch drags only after a long press on a selected tile`() {
        assertEquals(DragOutArming.LongPress, dragOutArming(PointerType.Touch, touchArmed = true))
        assertEquals(DragOutArming.None, dragOutArming(PointerType.Touch, touchArmed = false))
    }

    @Test
    fun `touch never drags where it is not allowed`() {
        assertEquals(DragOutArming.None, dragOutArming(PointerType.Touch, touchArmed = true, touchAllowed = false))
    }

    @Test
    fun `badge is hidden for one item and capped at 99 plus`() {
        assertNull(dragOutBadgeLabel(1))
        assertEquals("2", dragOutBadgeLabel(2))
        assertEquals("99", dragOutBadgeLabel(99))
        assertEquals("99+", dragOutBadgeLabel(100))
        assertEquals("99+", dragOutBadgeLabel(500))
    }
}
