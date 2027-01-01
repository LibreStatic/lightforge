package com.librestatic.lightforge.core.thumbnail

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.CancellationSignal
import android.provider.MediaStore
import android.util.Size
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The grid and the viewer show a cut picture as far as it goes, and say so when that is nothing. */
@RunWith(AndroidJUnit4::class)
class CutShortPictureDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val decoder = NativeImageDecoder(context.contentResolver)

    private fun jpeg(flat: Boolean = false): ByteArray {
        val width = 800
        val pixels = IntArray(width * 600) { index ->
            val x = index % width
            val y = index / width
            if (flat) Color.BLACK else Color.rgb((x * 255 / width + (y / 16 % 2) * 60) % 256, y * 255 / 600, (x / 16 + y / 16) * 37 % 256)
        }
        val bitmap = Bitmap.createBitmap(pixels, width, 600, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun published(bytes: ByteArray, check: (Uri) -> Unit) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "cut-${System.nanoTime()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/CutShortTest")
        }
        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            values,
        )!!
        try {
            context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            check(uri)
        } finally {
            context.contentResolver.delete(uri, null, null)
        }
    }

    private fun thumbnail(uri: Uri) = decoder.thumbnail(uri, Size(256, 256), CancellationSignal())

    private fun assertShows(bytes: ByteArray) = published(bytes) { uri ->
        assertTrue(thumbnail(uri).width > 0)
        assertTrue(decoder.screenPreview(uri, 1_440, 3_120).width > 0)
    }

    @Test fun missingLastBytes() = jpeg().let { assertShows(it.copyOf(it.size - 12)) }

    @Test fun cutAtNinetyPercent() = jpeg().let { assertShows(it.copyOf(it.size * 9 / 10)) }

    @Test fun aCompleteFlatPictureIsNotRefused() = assertShows(jpeg(flat = true))

    @Test fun headerOnlyIsRefused() = published(jpeg().copyOf(700)) { uri ->
        assertTrue(runCatching { thumbnail(uri) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { decoder.screenPreview(uri, 1_440, 3_120) }.exceptionOrNull() is IOException)
    }
}
