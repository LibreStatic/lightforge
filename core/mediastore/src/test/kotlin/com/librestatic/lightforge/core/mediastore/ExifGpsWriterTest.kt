package com.librestatic.lightforge.core.mediastore

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.GeoEditSkipReason
import com.librestatic.lightforge.core.model.GeoEditTarget
import com.librestatic.lightforge.core.model.MediaKind
import java.io.File
import kotlin.math.abs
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
class ExifGpsWriterTest {
    @get:Rule val folder = TemporaryFolder()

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

    private val fullGps = arrayOf(
        ExifInterface.TAG_GPS_LATITUDE to "10/1,0/1,0/1000",
        ExifInterface.TAG_GPS_LATITUDE_REF to "N",
        ExifInterface.TAG_GPS_LONGITUDE to "20/1,0/1,0/1000",
        ExifInterface.TAG_GPS_LONGITUDE_REF to "E",
        ExifInterface.TAG_GPS_ALTITUDE to "120/1",
        ExifInterface.TAG_GPS_ALTITUDE_REF to "0",
        ExifInterface.TAG_GPS_TIMESTAMP to "10:20:30",
        ExifInterface.TAG_GPS_DATESTAMP to "2020:01:02",
        ExifInterface.TAG_GPS_PROCESSING_METHOD to "GPS",
        ExifInterface.TAG_GPS_AREA_INFORMATION to "Somewhere",
        ExifInterface.TAG_GPS_MAP_DATUM to "WGS-84",
    )

    @Test fun classifiesFormats() {
        assertEquals(GeoEditTarget.Exif, ExifGpsWriter.classify("image/jpeg", MediaKind.Image))
        assertEquals(GeoEditTarget.Exif, ExifGpsWriter.classify("image/webp", MediaKind.Image))
        assertEquals(GeoEditTarget.IndexOnly, ExifGpsWriter.classify("video/mp4", MediaKind.Video))
        assertEquals(GeoEditTarget.Skip(GeoEditSkipReason.UnsupportedFormat), ExifGpsWriter.classify("image/heic", MediaKind.Image))
    }

    @Test fun setWritesCoordinateAndRefsOnJpegWithoutGps() {
        val file = jpeg()
        val original = ExifGpsWriter.apply(file, GeoCoordinate(40.5, 3.25))
        assertTrue(original.isEmpty)
        val after = ExifGpsWriter.read(file)
        assertEquals("N", after.tags[ExifInterface.TAG_GPS_LATITUDE_REF])
        assertEquals("E", after.tags[ExifInterface.TAG_GPS_LONGITUDE_REF])
        val c = after.coordinate!!
        assertEquals(40.5, c.latitude, 1e-9)
        assertEquals(3.25, c.longitude, 1e-9)
    }

    @Test fun southernAndWesternHemispheres() {
        val file = jpeg()
        ExifGpsWriter.apply(file, GeoCoordinate(-33.8688, -151.2093))
        val after = ExifGpsWriter.read(file)
        assertEquals("S", after.tags[ExifInterface.TAG_GPS_LATITUDE_REF])
        assertEquals("W", after.tags[ExifInterface.TAG_GPS_LONGITUDE_REF])
        val c = after.coordinate!!
        assertTrue(abs(c.latitude + 33.8688) < 1e-5)
        assertTrue(abs(c.longitude + 151.2093) < 1e-5)
    }

    @Test fun secondsRoundingCarryIsStored() {
        val file = jpeg()
        ExifGpsWriter.apply(file, GeoCoordinate(10.0 + 29.0 / 60.0 + 59.9996 / 3600.0, 0.0))
        assertEquals("10/1,30/1,0/1000", ExifGpsWriter.read(file).tags[ExifInterface.TAG_GPS_LATITUDE])
    }

    @Test fun setKeepsOtherGpsTagsUntouched() {
        val file = jpeg(*fullGps)
        ExifGpsWriter.apply(file, GeoCoordinate(-1.5, -2.5))
        val after = ExifGpsWriter.read(file).tags
        assertEquals("120/1", after[ExifInterface.TAG_GPS_ALTITUDE])
        assertEquals("GPS", after[ExifInterface.TAG_GPS_PROCESSING_METHOD])
        assertEquals("2020:01:02", after[ExifInterface.TAG_GPS_DATESTAMP])
        assertEquals("S", after[ExifInterface.TAG_GPS_LATITUDE_REF])
    }

    @Test fun removeClearsEveryGpsTag() {
        val file = jpeg(*fullGps)
        val original = ExifGpsWriter.apply(file, null)
        assertEquals("120/1", original.tags[ExifInterface.TAG_GPS_ALTITUDE])
        assertTrue(ExifGpsWriter.read(file).isEmpty)
        assertNull(ExifGpsWriter.read(file).coordinate)
    }

    @Test fun removeOnFileWithoutGpsIsHarmless() {
        val file = jpeg()
        assertTrue(ExifGpsWriter.apply(file, null).isEmpty)
        assertTrue(ExifGpsWriter.read(file).isEmpty)
    }

    @Test fun restoreRoundTripsExactly() {
        val file = jpeg(*fullGps)
        val before = ExifGpsWriter.read(file)
        ExifGpsWriter.apply(file, null)
        ExifGpsWriter.restore(file, before)
        assertEquals(before, ExifGpsWriter.read(file))
        ExifGpsWriter.apply(file, GeoCoordinate(-5.0, -6.0))
        ExifGpsWriter.restore(file, before)
        assertEquals(before, ExifGpsWriter.read(file))
    }

    @Test fun restoreRemovesTagsThatWereAbsent() {
        val file = jpeg()
        val before = ExifGpsWriter.read(file)
        ExifGpsWriter.apply(file, GeoCoordinate(1.0, 2.0))
        ExifGpsWriter.restore(file, before)
        assertTrue(ExifGpsWriter.read(file).isEmpty)
    }

    @Test fun otherExifTagsAreUntouched() {
        val file = jpeg(
            ExifInterface.TAG_DATETIME_ORIGINAL to "2020:01:01 00:00:00",
            ExifInterface.TAG_MAKE to "Acme",
            *fullGps,
        )
        ExifGpsWriter.apply(file, null)
        var exif = ExifInterface(file)
        assertEquals("2020:01:01 00:00:00", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("Acme", exif.getAttribute(ExifInterface.TAG_MAKE))
        ExifGpsWriter.apply(file, GeoCoordinate(3.0, 4.0))
        exif = ExifInterface(file)
        assertEquals("2020:01:01 00:00:00", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("Acme", exif.getAttribute(ExifInterface.TAG_MAKE))
    }

    @Test fun applyToDescriptorRewritesFileAndLeavesNoTemporaries() = runBlocking {
        val file = jpeg(*fullGps)
        val cache = folder.newFolder("cache")
        val before = ExifGpsWriter.read(file)
        val result = ExifGpsWriter.applyToDescriptor({ descriptor(file, it) }, GeoCoordinate(-12.5, 77.25), cache)
        assertEquals(GeoEditWriteResult.Written(before), result)
        assertEquals(-12.5, ExifGpsWriter.read(file).coordinate!!.latitude, 1e-5)
        assertTrue(cache.listFiles()!!.isEmpty())
        val restored = ExifGpsWriter.restoreToDescriptor({ descriptor(file, it) }, before, cache)
        assertTrue(restored is GeoEditWriteResult.Written)
        assertEquals(before, ExifGpsWriter.read(file))
    }

    @Test fun removeToDescriptorClearsGps() = runBlocking {
        val file = jpeg(*fullGps)
        val cache = folder.newFolder("cache")
        val result = ExifGpsWriter.applyToDescriptor({ descriptor(file, it) }, null, cache)
        assertTrue(result is GeoEditWriteResult.Written)
        assertTrue(ExifGpsWriter.read(file).isEmpty)
    }

    @Test fun readStepAndWriteStepCanOpenDifferentViews() = runBlocking {
        // The read step must see the unredacted original (stand-in for setRequireOriginal), not the write view.
        val original = jpeg(*fullGps)
        val redacted = jpeg()
        val target = folder.newFile().also { redacted.copyTo(it, overwrite = true) }
        val cache = folder.newFolder("cache")
        val result = ExifGpsWriter.applyToDescriptor(
            { mode -> if (mode == "r") descriptor(original, mode) else descriptor(target, mode) },
            GeoCoordinate(1.0, 2.0), cache,
        )
        assertTrue(result is GeoEditWriteResult.Written)
        assertEquals("120/1", ExifGpsWriter.read(target).tags[ExifInterface.TAG_GPS_ALTITUDE])
    }

    @Test fun unreadableFileFailsAndLeavesOriginalUntouched() = runBlocking {
        val file = folder.newFile().apply { writeText("not an image at all") }
        val bytes = file.readBytes()
        val result = ExifGpsWriter.applyToDescriptor({ descriptor(file, it) }, GeoCoordinate(1.0, 2.0), folder.newFolder("cache"))
        assertTrue(result is GeoEditWriteResult.Failed)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }

    @Test fun deniedOriginalReadFailsWithLocationAccessAndWritesNothing() = runBlocking {
        val file = jpeg()
        val bytes = file.readBytes()
        val deny: (String) -> ParcelFileDescriptor? = { mode -> if (mode == "r") throw SecurityException("no ACCESS_MEDIA_LOCATION") else descriptor(file, mode) }
        val applied = ExifGpsWriter.applyToDescriptor(deny, GeoCoordinate(1.0, 2.0), folder.newFolder("cache"))
        assertEquals(GeoEditFailReason.LocationAccess, (applied as GeoEditWriteResult.Failed).reason)
        val restored = ExifGpsWriter.restoreToDescriptor(deny, ExifGpsWriter.read(file), folder.newFolder("cache2"))
        assertEquals(GeoEditFailReason.LocationAccess, (restored as GeoEditWriteResult.Failed).reason)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }

    @Test fun readOnlyTargetFails() = runBlocking {
        val file = jpeg()
        val bytes = file.readBytes()
        val result = ExifGpsWriter.applyToDescriptor({ mode -> if (mode == "r") descriptor(file, mode) else null }, GeoCoordinate(1.0, 2.0), folder.newFolder("cache"))
        assertEquals(GeoEditWriteResult.Failed(GeoEditFailReason.ReadOnly), result)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }
}
