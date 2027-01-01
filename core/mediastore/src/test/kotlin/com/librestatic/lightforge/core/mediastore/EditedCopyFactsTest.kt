package com.librestatic.lightforge.core.mediastore

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditedCopyFactsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun jpeg(vararg tags: Pair<String, String>): File {
        val file = folder.newFile()
        file.outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (tags.isNotEmpty()) ExifInterface(file).apply {
            tags.forEach { (tag, value) -> setAttribute(tag, value) }
            saveAttributes()
        }
        return file
    }

    private fun open(file: File): ParcelFileDescriptor? = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)

    @Test fun readsTheCaptureDateOfACopy() {
        val file = jpeg(
            ExifInterface.TAG_DATETIME_ORIGINAL to "2024:06:01 12:00:00",
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "+02:00",
        )
        assertEquals(1_717_236_000_000L, EditedCopyFacts.exactCaptureMillis { open(file) })
    }

    @Test fun aCopyWithoutCaptureDateHasNone() {
        assertNull(EditedCopyFacts.exactCaptureMillis { open(jpeg()) })
        assertNull(EditedCopyFacts.exactCaptureMillis { open(jpeg(ExifInterface.TAG_DATETIME to "2024:06:01 12:00:00")) })
        assertNull(EditedCopyFacts.exactCaptureMillis { throw FileNotFoundException() })
    }

    @Test fun aCaptureDateWithoutItsTimeZoneIsNotExact() {
        val date = ExifInterface.TAG_DATETIME_ORIGINAL to "2024:06:01 12:00:00"
        assertNull(EditedCopyFacts.exactCaptureMillis { open(jpeg(date)) })
        assertNull(EditedCopyFacts.exactCaptureMillis { open(jpeg(date, ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "local")) })
    }

    @Test fun locationIsWithheldOnlyWhenTheSystemRefusesTheOriginal() {
        assertTrue(EditedCopyFacts.isLocationWithheld { throw UnsupportedOperationException("Caller must hold ACCESS_MEDIA_LOCATION") })
        assertTrue(EditedCopyFacts.isLocationWithheld { throw SecurityException() })
        assertFalse(EditedCopyFacts.isLocationWithheld { open(jpeg()) })
        assertFalse(EditedCopyFacts.isLocationWithheld { throw FileNotFoundException() })
    }
}
