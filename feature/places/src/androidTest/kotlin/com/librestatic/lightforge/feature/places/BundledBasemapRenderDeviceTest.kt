package com.librestatic.lightforge.feature.places

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class BundledBasemapRenderDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun bundledBasemapRendersThroughMapLibre() = runBlocking {
        val file = BundledBasemap.file(context)
        assertEquals(BundledBasemap.pack.bytes, file.length())
        val request =
            PlaceMapRequest(
                BundledBasemap.pack,
                file,
                latitude = 48.8566,
                longitude = 2.3522,
                widthPx = 600,
                heightPx = 400,
                pixelRatio = 1f,
                dark = false,
                pinColor = 0xff3366cc.toInt(),
                pinTextColor = 0xffffffff.toInt(),
            )
        val bitmap =
            withTimeout(30_000) { renderWithMapLibre(context, request) }
        assertNotNull(bitmap)
        val pixels = bitmap!!.asAndroidBitmap().let { b ->
            IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        }
        assertTrue("bitmap is uniform", pixels.toSet().size > 1)
    }
}
