package com.librestatic.lightforge.core.mediastore

import android.content.ContentValues
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.model.AudioKind
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Needs no permission: MediaStore always lists the files this app added itself. */
class AudioStoreReaderDeviceTest {
    private val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
    private val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY

    @Test
    fun aNewFileIsReadByIdByChangeAndInTheListOfIds() {
        val reader = AudioStoreReader(resolver)
        val name = "lightforge-audio-${System.nanoTime()}.wav"
        val uri = checkNotNull(
            resolver.insert(
                MediaStore.Audio.Media.getContentUri(volume),
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "audio/x-wav")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Ringtones/LightforgeTest/")
                },
            ),
        )
        try {
            resolver.openOutputStream(uri)!!.use { it.write(oneSecondOfSilence()) }
            val id = uri.lastPathSegment!!.toLong()
            assertEquals(AudioKind.Ringtone, reader.readIdPage(volume, id - 1, 1).single().kind)
            waitForScan(uri)
            val record = reader.readIdPage(volume, id - 1, 1).single()
            assertEquals(id, record.key.mediaStoreId)
            assertEquals(name, record.displayName)
            assertEquals("Ringtones/LightforgeTest/", record.relativePath)
            assertEquals(AudioKind.Ringtone, record.kind)
            assertTrue(reader.readGenerationPage(volume, record.generationModified - 1, Long.MAX_VALUE, 1_000).any { it.key == record.key })
            assertFalse(reader.readGenerationPage(volume, record.generationModified, id, 1_000).any { it.key == record.key })
            assertTrue(id in reader.readIdsOnly(volume, id - 1, 10))
        } finally {
            resolver.delete(uri, null, null)
        }
        assertTrue(reader.readIdsOnly(volume, uri.lastPathSegment!!.toLong() - 1, 10).none { it == uri.lastPathSegment!!.toLong() })
    }

    /** The scan starts when the file is closed; it fills in what the file is for and changes its generation. */
    private fun waitForScan(uri: Uri) {
        val until = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < until) {
            val scanned = resolver.query(uri, arrayOf(MediaStore.Audio.AudioColumns.IS_RINGTONE), null, null, null)!!
                .use { it.moveToFirst() && !it.isNull(0) }
            if (scanned) return
            SystemClock.sleep(100)
        }
        fail("Android did not scan the new file")
    }

    private fun oneSecondOfSilence(): ByteArray {
        val rate = 8_000
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + rate * 2).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(rate * 2)
        return ByteArrayOutputStream().apply { write(header.array()); write(ByteArray(rate * 2)) }.toByteArray()
    }
}
