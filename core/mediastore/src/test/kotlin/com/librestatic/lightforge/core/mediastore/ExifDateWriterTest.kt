package com.librestatic.lightforge.core.mediastore

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.MediaKind
import java.io.File
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class ExifDateWriterTest {
    @get:Rule val folder = TemporaryFolder()

    private val utc = TimeZone.getTimeZone("UTC")
    private val madrid = TimeZone.getTimeZone("Europe/Madrid")
    // 2024-06-01 10:00:00 UTC
    private val newMillis = 1_717_236_000_000L

    private fun jpeg(vararg tags: Pair<String, String>): File {
        val file = folder.newFile()
        file.outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (tags.isNotEmpty()) {
            val exif = ExifInterface(file)
            tags.forEach { (tag, value) -> exif.setAttribute(tag, value) }
            exif.saveAttributes()
        }
        return file
    }

    private fun descriptor(file: File, mode: String) =
        ParcelFileDescriptor.open(file, if (mode == "r") ParcelFileDescriptor.MODE_READ_ONLY else ParcelFileDescriptor.MODE_READ_WRITE)

    @Test fun classifiesFormats() {
        assertEquals(DateEditTarget.Exif, ExifDateWriter.classify("image/jpeg", MediaKind.Image))
        assertEquals(DateEditTarget.Exif, ExifDateWriter.classify("image/PNG", MediaKind.Image))
        assertEquals(DateEditTarget.Exif, ExifDateWriter.classify("image/webp", MediaKind.Image))
        for (mime in listOf("image/heic", "image/heif", "image/avif", "image/gif", "image/x-adobe-dng", "image/x-canon-cr2")) {
            assertEquals(mime, DateEditTarget.Skip(DateEditSkipReason.UnsupportedFormat), ExifDateWriter.classify(mime, MediaKind.Image))
        }
        assertEquals(DateEditTarget.IndexOnly, ExifDateWriter.classify("video/mp4", MediaKind.Video))
    }

    @Test fun jpegWithoutExifGetsOriginalAndFallbackOffset() {
        val file = jpeg()
        val original = ExifDateWriter.apply(file, newMillis, madrid)
        assertEquals(ExifDateSnapshot(null, null, null, null, null, null), original)
        val after = ExifDateWriter.read(file)
        assertEquals("2024:06:01 12:00:00", after.dateTimeOriginal)
        assertEquals("+02:00", after.offsetTimeOriginal)
        assertNull(after.dateTimeDigitized)
        // ExifInterface itself stamps DateTime on save, so only the other optional tags are asserted absent.
        assertNull(after.offsetTimeDigitized)
    }

    @Test fun existingOffsetIsKeptAndUsedForWallClock() {
        val file = jpeg(
            ExifInterface.TAG_DATETIME_ORIGINAL to "2020:01:01 00:00:00",
            ExifInterface.TAG_DATETIME_DIGITIZED to "2020:01:01 00:00:00",
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "-03:00",
            ExifInterface.TAG_OFFSET_TIME_DIGITIZED to "-03:00",
        )
        ExifDateWriter.apply(file, newMillis, madrid)
        val after = ExifDateWriter.read(file)
        assertEquals("2024:06:01 07:00:00", after.dateTimeOriginal)
        assertEquals("2024:06:01 07:00:00", after.dateTimeDigitized)
        assertEquals("-03:00", after.offsetTimeOriginal)
        assertEquals("-03:00", after.offsetTimeDigitized)
        assertNull(after.offsetTime)
    }

    @Test fun malformedOffsetFallsBackToDeviceZone() {
        val file = jpeg(ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "bogus")
        ExifDateWriter.apply(file, newMillis, utc)
        val after = ExifDateWriter.read(file)
        assertEquals("2024:06:01 10:00:00", after.dateTimeOriginal)
        assertEquals("+00:00", after.offsetTimeOriginal)
    }

    @Test fun onlyDateTimePresentStillGetsOriginal() {
        val file = jpeg(ExifInterface.TAG_DATETIME to "2020:01:01 00:00:00")
        ExifDateWriter.apply(file, newMillis, utc)
        val after = ExifDateWriter.read(file)
        assertEquals("2024:06:01 10:00:00", after.dateTimeOriginal)
        assertEquals("2024:06:01 10:00:00", after.dateTime)
        assertNull(after.dateTimeDigitized)
    }

    @Test fun restoreReturnsIdenticalTagValues() {
        val file = jpeg(
            ExifInterface.TAG_DATETIME_ORIGINAL to "2020:01:01 00:00:00",
            ExifInterface.TAG_DATETIME to "2020:01:02 00:00:00",
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "+01:00",
        )
        val original = ExifDateWriter.read(file)
        assertEquals(original, ExifDateWriter.apply(file, newMillis, utc))
        ExifDateWriter.restore(file, original)
        assertEquals(original, ExifDateWriter.read(file))
    }

    @Test fun restoreRemovesTagsThatWereAbsent() {
        val file = jpeg()
        val original = ExifDateWriter.apply(file, newMillis, utc)
        ExifDateWriter.restore(file, original)
        assertEquals(ExifDateSnapshot(null, null, null, null, null, null), ExifDateWriter.read(file))
    }

    @Test fun applyToDescriptorRewritesFileAndLeavesNoTemporaries() = runBlocking {
        val file = jpeg(ExifInterface.TAG_DATETIME_ORIGINAL to "2020:01:01 00:00:00")
        val cache = folder.newFolder("cache")
        val before = ExifDateWriter.read(file)
        val result = ExifDateWriter.applyToDescriptor({ descriptor(file, it) }, newMillis, utc, cache)
        assertEquals(DateEditWriteResult.Written(before), result)
        assertEquals("2024:06:01 10:00:00", ExifDateWriter.read(file).dateTimeOriginal)
        assertTrue(cache.listFiles()!!.isEmpty())
        // The rewritten file is still a decodable JPEG of the same size.
        val restored = ExifDateWriter.restoreToDescriptor({ descriptor(file, it) }, before, cache)
        assertTrue(restored is DateEditWriteResult.Written)
        assertEquals(before, ExifDateWriter.read(file))
    }

    @Test fun unreadableFileFailsAndLeavesOriginalUntouched() = runBlocking {
        val file = folder.newFile().apply { writeText("not an image at all") }
        val bytes = file.readBytes()
        val result = ExifDateWriter.applyToDescriptor({ descriptor(file, it) }, newMillis, utc, folder.newFolder("cache"))
        assertTrue(result is DateEditWriteResult.Failed)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }

    @Test fun readOnlyTargetFails() = runBlocking {
        val file = jpeg()
        val bytes = file.readBytes()
        val result = ExifDateWriter.applyToDescriptor({ mode -> if (mode == "r") descriptor(file, mode) else null }, newMillis, utc, folder.newFolder("cache"))
        assertEquals(DateEditWriteResult.Failed(DateEditSkipReason.ReadOnly), result)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }

    @Test fun deniedOriginalReadFailsWithLocationAccessAndWritesNothing() = runBlocking {
        val file = jpeg()
        val bytes = file.readBytes()
        val deny: (String) -> ParcelFileDescriptor? = { mode -> if (mode == "r") throw SecurityException("no ACCESS_MEDIA_LOCATION") else descriptor(file, mode) }
        val applied = ExifDateWriter.applyToDescriptor(deny, newMillis, utc, folder.newFolder("cache"))
        assertEquals(DateEditSkipReason.LocationAccess, (applied as DateEditWriteResult.Failed).reason)
        val restored = ExifDateWriter.restoreToDescriptor(deny, ExifDateWriter.read(file), folder.newFolder("cache2"))
        assertEquals(DateEditSkipReason.LocationAccess, (restored as DateEditWriteResult.Failed).reason)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }

    /** MediaProvider refuses the unredacted original with this exception, not with a SecurityException. */
    @Test fun originalWithheldByTheSystemFailsWithLocationAccess() = runBlocking {
        val file = jpeg()
        val bytes = file.readBytes()
        val withheld: (String) -> ParcelFileDescriptor? = { mode ->
            if (mode == "r") throw UnsupportedOperationException("Caller must hold ACCESS_MEDIA_LOCATION permission to access original")
            else descriptor(file, mode)
        }
        val applied = ExifDateWriter.applyToDescriptor(withheld, newMillis, utc, folder.newFolder("cache"))
        assertEquals(DateEditSkipReason.LocationAccess, (applied as DateEditWriteResult.Failed).reason)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }

    @Test fun invalidDateIsRejectedWithoutTouchingFile() = runBlocking {
        val file = jpeg()
        val bytes = file.readBytes()
        val result = ExifDateWriter.applyToDescriptor({ descriptor(file, it) }, 0L, utc, folder.newFolder("cache"))
        assertTrue(result is DateEditWriteResult.Failed)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }
}
