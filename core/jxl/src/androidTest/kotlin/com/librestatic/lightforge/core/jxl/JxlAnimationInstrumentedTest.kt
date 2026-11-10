package com.librestatic.lightforge.core.jxl

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** Needs a device. The sample is 3 frames (red, green, blue), 32x32, 200 ms each, looping forever. */
class JxlAnimationInstrumentedTest {
    private val buffer: ByteBuffer by lazy {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("animation3-rgb.jxl").use { it.readBytes() }
        ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); flip() }
    }

    @Test fun infoReportsAnimation() {
        assertTrue(JxlDecoder.readInfo(ByteArray(buffer.limit()).also { buffer.duplicate().get(it) })!!.hasAnimation)
    }

    @Test fun sourceYieldsThreeFramesThenEndsAndRewinds() {
        val source = JxlAnimationSource.open(buffer)!!
        val bitmap = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val colors = intArrayOf(Color.RED, Color.GREEN, Color.BLUE)
        repeat(2) {
            for ((index, expected) in colors.withIndex()) {
                val frame = source.next(bitmap) as JxlAnimationSource.Result.Frame
                assertEquals(200, frame.durationMs)
                assertEquals(index == 2, frame.isLast)
                assertTrue(Color.red(bitmap.getPixel(4, 4)) > 200 == (Color.red(expected) > 200))
            }
            assertEquals(JxlAnimationSource.Result.End, source.next(bitmap))
            assertTrue(source.rewind())
        }
        source.close()
    }
}
