package com.librestatic.lightforge.core.designsystem

import android.content.ClipData
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DragOutPayloadDeviceTest {
    @Test
    fun theSystemDragCarriesThePayloadFlags() {
        val flags = View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
        val transfer = DragOutPayload(ClipData.newPlainText("", ""), flags, 1).transferData()
        assertEquals(flags, transfer.flags)
        assertNull(transfer.localState)
    }
}
