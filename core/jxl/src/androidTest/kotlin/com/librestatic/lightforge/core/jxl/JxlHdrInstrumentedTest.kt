package com.librestatic.lightforge.core.jxl

import android.graphics.Bitmap
import android.graphics.ColorSpace
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Needs a device. hdr-pq.jxl is a 64x32 Rec.2100 PQ gradient. */
class JxlHdrInstrumentedTest {
    private fun asset(name: String) =
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }

    @Test fun pqStillDecodesToTaggedHalfFloatBitmap() {
        val bitmap = JxlDecoder.decodeHdrToBitmap(asset("hdr-pq.jxl"))
        assertNotNull(bitmap)
        bitmap!!
        assertEquals(Bitmap.Config.RGBA_F16, bitmap.config)
        assertEquals(ColorSpace.get(ColorSpace.Named.BT2020_PQ), bitmap.colorSpace)
        assertEquals(64, bitmap.width)
        assertEquals(32, bitmap.height)
        assertTrue(JxlDecoder.readInfo(asset("hdr-pq.jxl"))!!.isHdr)
    }

    @Test fun sdrStillIsLeftToTheSrgbPath() {
        assertNull(JxlDecoder.decodeHdrToBitmap(asset("orientation6-gradient.jxl")))
    }
}
