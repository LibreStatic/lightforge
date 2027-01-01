package com.librestatic.lightforge.core.editing.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.EditRecipe
import com.librestatic.lightforge.core.model.MediaKey
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A photo that shows stays editable, however its file ends; one that shows nothing is neither opened nor copied. */
@RunWith(AndroidJUnit4::class)
class DamagedPhotoDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val renderer = PhotoImageRenderer(context.contentResolver)

    /** Coloured blocks over a gradient: compressible, and no large part of it is one flat colour. */
    private fun encoded(format: Bitmap.CompressFormat, width: Int = 800, height: Int = 600): ByteArray {
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            Color.rgb((x * 255 / width + (y / 16 % 2) * 60) % 256, y * 255 / height, (x / 16 + y / 16) * 37 % 256)
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(format, 90, it) }.toByteArray()
    }

    private val jpeg by lazy { encoded(Bitmap.CompressFormat.JPEG) }

    private fun cut(bytes: ByteArray, share: Double) = bytes.copyOf((bytes.size * share).toInt())

    /** The editor's preview, and the copy it would save, must be the same picture. */
    private fun assertEditable(bytes: ByteArray, renderer: PhotoImageRenderer = this.renderer) {
        val file = File(context.cacheDir, "photo.bin").apply { writeBytes(bytes) }
        val output = File(context.cacheDir, "copy.bin")
        try {
            runBlocking {
                val recipe = EditRecipe.forSource(MediaKey("external_primary", 1), 0).append(EditOperation.Rotate(180))
                val shown = renderer.renderPreview(Uri.fromFile(file), recipe, 4_096)
                val export = renderer.export(Uri.fromFile(file), recipe, output)
                assertTrue(export.toString(), export is PhotoExportOutcome.Completed)
                val saved = BitmapFactory.decodeFile(output.absolutePath)
                assertEquals(shown.width to shown.height, saved.width to saved.height)
                var total = 0L
                var samples = 0
                for (y in 0 until shown.height step 7) for (x in 0 until shown.width step 7) {
                    val a = shown.getPixel(x, y)
                    val b = saved.getPixel(x, y)
                    total += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) +
                        abs(Color.blue(a) - Color.blue(b))
                    samples += 3
                }
                assertTrue("copy differs from what was shown: " + total / samples, total / samples < 8)
            }
        } finally {
            file.delete()
            output.delete()
        }
    }

    private fun assertRefused(bytes: ByteArray) {
        val file = File(context.cacheDir, "photo.bin").apply { writeBytes(bytes) }
        val output = File(context.cacheDir, "copy.bin")
        try {
            runBlocking {
                val preview = runCatching { renderer.renderPreview(Uri.fromFile(file), EditRecipe.ephemeral("1"), 1_600) }
                assertTrue(preview.isFailure)
                val recipe = EditRecipe.forSource(MediaKey("external_primary", 1), 0).append(EditOperation.Rotate(90))
                val export = runCatching { renderer.export(Uri.fromFile(file), recipe, output) }.getOrNull()
                assertFalse(export is PhotoExportOutcome.Completed)
                assertFalse(output.exists())
            }
        } finally {
            file.delete()
            output.delete()
        }
    }

    @Test fun wholeJpeg() = assertEditable(jpeg)

    @Test fun jpegMissingItsLastBytes() = assertEditable(jpeg.copyOf(jpeg.size - 12))

    @Test fun jpegCutAtNinetyPercent() = assertEditable(cut(jpeg, 0.9))

    @Test fun jpegCutNearItsStartIsRefused() = assertRefused(cut(jpeg, 0.02))

    @Test fun headerOnlyIsRefused() = assertRefused(jpeg.copyOf(200))

    @Test fun completeJpegWithBytesAfterItsEnd() = assertEditable(jpeg + ByteArray(4_096) { (it % 251).toByte() })

    @Test fun motionPhoto() = assertEditable(
        jpeg + byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray() + ByteArray(12) + ByteArray(50_000) { it.toByte() },
    )

    @Test fun truncatedPng() = assertEditable(cut(encoded(Bitmap.CompressFormat.PNG), 0.7))

    /** Above the single-bitmap limit the copy is written in tiles by another decoder: it must still match. */
    @Test fun largeJpegCutAtNinetyPercent() = assertEditable(
        cut(encoded(Bitmap.CompressFormat.JPEG, 1_600, 1_200), 0.9),
        PhotoImageRenderer(context.contentResolver, maxExportPixels = 1_000_000),
    )
}
