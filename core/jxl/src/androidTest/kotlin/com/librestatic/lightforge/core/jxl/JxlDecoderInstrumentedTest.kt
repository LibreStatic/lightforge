package com.librestatic.lightforge.core.jxl

import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Needs a device: loads liblightforge_jxl. The sample is a 96x64 red-to-blue gradient with orientation 6. */
class JxlDecoderInstrumentedTest {
    private val bytes: ByteArray by lazy {
        InstrumentationRegistry.getInstrumentation().context.assets.open("orientation6-gradient.jxl").use { it.readBytes() }
    }

    @Test fun readsInfoWithOrientation() {
        val info = JxlDecoder.readInfo(bytes)!!
        assertEquals(96, info.width)
        assertEquals(6, info.orientation)
        assertEquals(64, info.orientedWidth)
        assertEquals(96, info.orientedHeight)
        assertEquals(JxlTransfer.Srgb, info.transfer)
    }

    @Test fun decodesOrientedFullSize() {
        val bitmap = JxlDecoder.decodeToBitmap(bytes)
        assertEquals(64, bitmap.width)
        assertEquals(96, bitmap.height)
        // Red at the top of the source ends up on the right after a 90-degree clockwise rotation.
        assertTrue(Color.blue(bitmap.getPixel(0, 48)) > 200)
        assertTrue(Color.red(bitmap.getPixel(63, 48)) > 200)
    }

    @Test fun decodesDownscaled() {
        val bitmap = JxlDecoder.decodeToBitmap(bytes, maxWidth = 16, maxHeight = 16)
        assertTrue(bitmap.width <= 16 && bitmap.height <= 16)
        assertEquals(2.0 / 3.0, bitmap.width.toDouble() / bitmap.height, 0.1)
    }
}
