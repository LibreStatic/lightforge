package com.librestatic.lightforge.core.data

import android.media.MediaDataSource
import android.media.MediaExtractor
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.model.ExifLoadResult
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FileDetailsTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var database: GalleryDatabase
    private lateinit var metadata: MediaMetadataRepository

    @Before
    fun open() {
        val context = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(context, GalleryDatabase::class.java).build()
        metadata = MediaMetadataRepository(context.contentResolver, database)
    }

    @After fun close() = database.close()

    @Test
    @Config(shadows = [FilesOfTheComputer::class])
    fun aPhotoThatIsNotInTheLibraryTellsItsDateCameraAndPlace() = runBlocking {
        val photo = folder.newFile("photo.jpg").apply { writeBytes(Base64.getDecoder().decode(SmallJpeg)) }
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2024:05:06 07:08:09")
            setAttribute(ExifInterface.TAG_MODEL, "Camera 1")
            setLatLong(-34.5, -58.25)
            saveAttributes()
        }

        val exif = metadata.fileDetails(Uri.fromFile(photo), "image/jpeg").exif as ExifLoadResult.Ready

        assertEquals("2024:05:06 07:08:09", exif.details.dateTimeOriginal)
        assertEquals("Camera 1", exif.details.model)
        assertEquals(-34.5, exif.details.location!!.latitude, 0.001)
        assertEquals(-58.25, exif.details.location!!.longitude, 0.001)
    }

    @Test
    fun aPhotoThatCannotBeReadIsNotCalledDamaged() = runBlocking {
        val details = metadata.fileDetails(Uri.fromFile(File(folder.root, "gone.jpg")), "image/jpeg")

        assertNull(details.exif)
        assertNull(details.technical)
    }

    @Test
    @Config(shadows = [ReadingExtractor::class])
    fun aVideoThatFailsLeavesTheRestAndIsClosed() = runBlocking {
        val video = Source { throw IOException("The server went away") }

        val details = metadata.fileDetails(Uri.EMPTY, "video/mp4", video)

        assertEquals(ExifLoadResult.NotAnImage, details.exif)
        assertTrue(video.closed.await(5, TimeUnit.SECONDS))
    }

    /** The same way out as [MediaMetadataRepository.fileDetails] uses, with a read that only ends when it is closed. */
    @Test
    @Config(shadows = [ReadingExtractor::class])
    fun leavingClosesTheVideoInTheMiddleOfARead() = runBlocking {
        lateinit var video: Source
        val reading = CountDownLatch(1)
        video = Source {
            reading.countDown()
            video.closed.await()
            -1
        }
        val panel = launch(Dispatchers.Default) { metadata.fileDetails(Uri.EMPTY, "video/mp4", video) }
        assertTrue(reading.await(5, TimeUnit.SECONDS))

        withTimeout(10_000) { panel.cancelAndJoin() }

        assertTrue(video.closed.await(5, TimeUnit.SECONDS))
    }

    /** Robolectric's own one takes the video without reading any of it. */
    @Implements(MediaExtractor::class)
    class ReadingExtractor {
        @Implementation
        fun setDataSource(source: MediaDataSource) {
            if (source.readAt(0, ByteArray(1), 0, 1) < 0) throw IOException("Nothing to read")
        }
    }

    /** Robolectric leaves these empty, and the reader of the photo's data opens the file with them. */
    @Implements(Os::class)
    class FilesOfTheComputer {
        companion object {
            @JvmStatic
            @Implementation
            fun dup(file: FileDescriptor): FileDescriptor = file

            @JvmStatic
            @Implementation
            fun lseek(file: FileDescriptor, offset: Long, whence: Int): Long {
                val channel = FileInputStream(file).channel
                if (whence == OsConstants.SEEK_SET) channel.position(offset)
                return channel.position()
            }
        }
    }

    private class Source(private val read: () -> Int) : MediaDataSource() {
        val closed = CountDownLatch(1)

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int) = read()

        override fun getSize() = 1_000L

        override fun close() = closed.countDown()
    }

    private companion object {
        /** One grey pixel. */
        const val SmallJpeg =
            "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////" +
                "wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA="
    }
}
