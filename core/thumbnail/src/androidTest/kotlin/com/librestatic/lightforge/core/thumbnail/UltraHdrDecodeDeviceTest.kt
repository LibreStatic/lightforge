package com.librestatic.lightforge.core.thumbnail

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Gainmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Builds an Ultra HDR JPEG on the device, so no binary fixture is checked in. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class UltraHdrDecodeDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun rotatedUltraHdrPreviewKeepsGainmapAndOrientation() {
        val file = writeUltraHdr("hdr_rotated.jpg", orientation = ExifInterface.ORIENTATION_ROTATE_90)
        try {
            val drawable = NativeImageDecoder(context.contentResolver)
                .screenDrawable(Uri.fromFile(file), targetWidth = 128, targetHeight = 128) as BitmapDrawable
            val bitmap = drawable.bitmap
            assertTrue("gain map was dropped", bitmap.hasGainmap())
            assertTrue("preview is not rotated: ${bitmap.width}x${bitmap.height}", bitmap.height > bitmap.width)
            assertTrue(bitmap.width <= 128 && bitmap.height <= 128)
            assertNotNull(bitmap.gainmap)
        } finally {
            file.delete()
        }
    }

    @Test
    fun plainJpegStaysSdr() {
        val file = File(context.cacheDir, "sdr.jpg")
        try {
            val base = Bitmap.createBitmap(256, 128, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
            file.outputStream().use { base.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val drawable = NativeImageDecoder(context.contentResolver)
                .screenDrawable(Uri.fromFile(file), targetWidth = 128, targetHeight = 128) as BitmapDrawable
            assertFalse(drawable.bitmap.hasGainmap())
            assertEquals(128, drawable.bitmap.width)
        } finally {
            file.delete()
        }
    }

    private fun writeUltraHdr(name: String, orientation: Int): File {
        val base = Bitmap.createBitmap(512, 256, Bitmap.Config.ARGB_8888)
        Canvas(base).drawColor(Color.rgb(200, 120, 60))
        val map = Bitmap.createBitmap(256, 128, Bitmap.Config.ALPHA_8)
        Canvas(map).drawColor(Color.argb(255, 0, 0, 0))
        base.gainmap = Gainmap(map).apply { setRatioMax(4f, 4f, 4f); setDisplayRatioForFullHdr(4f) }
        val file = File(context.cacheDir, name)
        file.outputStream().use { check(base.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        ExifInterface(file.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        return file
    }
}
