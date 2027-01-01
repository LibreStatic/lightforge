package com.librestatic.lightforge.core.mediastore

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.GeoCoordinate
import java.io.File
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every in-place edit, and its undo, must leave the file with the time it had. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PreservedModifiedTimeTest {
    @get:Rule val folder = TemporaryFolder()

    private val taken = 1_500_000_000_000L

    private fun photo(): File = folder.newFile().also { file ->
        file.outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2017:07:14 02:40:00")
            saveAttributes()
        }
        assertTrue(file.setLastModified(taken))
    }

    private fun File.open(mode: String) =
        ParcelFileDescriptor.open(this, if (mode == "r") ParcelFileDescriptor.MODE_READ_ONLY else ParcelFileDescriptor.MODE_READ_WRITE)

    private fun assertTimeKept(file: File) {
        val drift = abs(file.lastModified() - taken)
        // Edits that keep the size move the time by two seconds each, so the system notices them.
        assertTrue("moved by $drift ms", drift <= 4_000)
    }

    @Test fun dateEditAndItsUndo() = runBlocking {
        val file = photo()
        val cache = folder.newFolder()
        val before = ExifDateWriter.read(file)
        val applied = ExifDateWriter.applyToDescriptor({ file.open(it) }, 1_717_236_000_000L, TimeZone.getTimeZone("UTC"), cache, file.path)
        assertTrue(applied is DateEditWriteResult.Written)
        assertTimeKept(file)
        assertTrue(ExifDateWriter.restoreToDescriptor({ file.open(it) }, before, cache, file.path) is DateEditWriteResult.Written)
        assertTimeKept(file)
    }

    @Test fun locationEditAndItsUndo() = runBlocking {
        val file = photo()
        val cache = folder.newFolder()
        val before = ExifGpsWriter.read(file)
        assertTrue(ExifGpsWriter.applyToDescriptor({ file.open(it) }, GeoCoordinate(1.0, 2.0), cache, file.path) is GeoEditWriteResult.Written)
        assertTimeKept(file)
        assertTrue(ExifGpsWriter.restoreToDescriptor({ file.open(it) }, before, cache, file.path) is GeoEditWriteResult.Written)
        assertTimeKept(file)
    }

    @Test fun labelsRatingAndDescription() = runBlocking {
        val file = photo()
        val result = XmpFileWriter.embedToDescriptor({ file.open(it) }, XmpAnnotations(4, listOf("beach"), "Holiday"), folder.newFolder(), file.path)
        assertTrue(result is XmpWriteResult.Written)
        assertTimeKept(file)
    }

    @Test fun anEditThatKeepsTheSizeIsStillVisibleToTheSystem() {
        assertEquals(taken, restoredModifiedMillis(taken, 10, 11))
        assertEquals(taken + 2_000, restoredModifiedMillis(taken, 10, 10))
    }
}
