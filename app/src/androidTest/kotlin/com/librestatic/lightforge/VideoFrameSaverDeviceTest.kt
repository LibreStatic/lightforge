package com.librestatic.lightforge

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoFrameSaverDeviceTest {
    @Test fun savePublishesStillWithExifDateNameAndReadableJpeg() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        val token = UUID.randomUUID().toString()
        val sourceName = "video-frame-$token.mp4"
        val video = File(context.cacheDir, sourceName)
        val positionMs = 1_250L
        val sourceDateTaken = 1_700_000_000_123L
        val expectedDateTaken = sourceDateTaken + positionMs
        val relativePath = "Pictures/Lightforge/"
        val expectedName = "video-frame-${token}_frame_00-00-01-250.jpg"
        var saved: VideoFrameSaveResult.Saved? = null
        try {
            instrumentation.context.assets.open("motion_fixture.mp4").use { input ->
                video.outputStream().use { output -> input.copyTo(output) }
            }
            val sourceUri = Uri.fromFile(video)
            val source = VideoFrameSource(
                uri = sourceUri,
                displayName = sourceName,
                volumeName = MediaStore.VOLUME_EXTERNAL_PRIMARY,
                relativePath = relativePath,
                dateTakenMillis = sourceDateTaken,
            )
            val result = VideoFrameSaver(context).save(source, positionMs)
            val published = when (result) {
                is VideoFrameSaveResult.Saved -> result
                is VideoFrameSaveResult.Failed -> throw AssertionError(
                    "Saving the frame failed: ${result.reason}",
                    result.reason,
                )
            }
            saved = published
            assertEquals(expectedName, published.displayName)
            assertEquals(expectedDateTaken, published.dateTakenMillis)

            val columns = arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.IS_PENDING,
                MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
            )
            resolver.query(published.uri, columns, null, null, null)?.use { cursor ->
                assertTrue("Published MediaStore row is missing", cursor.moveToFirst())
                assertEquals(expectedName, cursor.getString(0))
                assertEquals("image/jpeg", cursor.getString(1))
                assertEquals(relativePath, cursor.getString(2))
                assertEquals(0, cursor.getInt(3))
                assertEquals(context.packageName, cursor.getString(4))
                assertFalse("Published URI returned more than one row", cursor.moveToNext())
            } ?: throw AssertionError("Could not query published frame ${published.uri}")

            val exif = resolver.openInputStream(published.uri)?.use { ExifInterface(it) }
                ?: throw AssertionError("Published frame could not be opened")
            val date = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
            val subSecond = exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL)
            assertNotNull("EXIF date is missing", date)
            assertNotNull("EXIF UTC offset is missing", offset)
            assertNotNull("EXIF sub-second time is missing", subSecond)
            assertEquals(expectedDateTaken, exifDateTimeMillis(date!!, offset!!, subSecond!!))

            val expectedSize = expectedFrameSize(context, sourceUri)
            val bitmap = resolver.openInputStream(published.uri)?.use { BitmapFactory.decodeStream(it) }
            assertNotNull("Published JPEG is not readable", bitmap)
            val frame = bitmap!!
            try {
                assertTrue("JPEG width must be positive", frame.width > 0)
                assertTrue("JPEG height must be positive", frame.height > 0)
                assertEquals(expectedSize.first, frame.width)
                assertEquals(expectedSize.second, frame.height)
            } finally {
                frame.recycle()
            }
        } finally {
            try {
                saved?.let { published ->
                    val deleted = resolver.delete(
                        published.uri,
                        "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=?",
                        arrayOf(context.packageName),
                    )
                    check(deleted == 1) { "Could not delete own frame ${published.uri}" }
                }
            } finally {
                if (video.exists() && !video.delete()) error("Could not delete video fixture ${video.path}")
            }
        }
    }

    private fun exifDateTimeMillis(date: String, offset: String, subSecond: String): Long {
        val wall = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }.parse(date)?.time ?: error("Unreadable EXIF date: $date")
        val parts = Regex("^([+-])(\\d{2}):(\\d{2})$").matchEntire(offset)
            ?: error("Unreadable EXIF offset: $offset")
        val offsetMinutes = (parts.groupValues[2].toInt() * 60 + parts.groupValues[3].toInt()) *
            if (parts.groupValues[1] == "-") -1 else 1
        check(subSecond.length == 3 && subSecond.all(Char::isDigit)) {
            "Unreadable EXIF sub-second: $subSecond"
        }
        return wall - offsetMinutes * 60_000L + subSecond.toLong()
    }

    private fun expectedFrameSize(context: android.content.Context, uri: Uri): Pair<Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                ?: error("Fixture width is unavailable")
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                ?: error("Fixture height is unavailable")
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation % 180 == 0) width to height else height to width
        } finally {
            retriever.release()
        }
    }
}
