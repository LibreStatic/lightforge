package com.librestatic.lightforge.core.editing.image

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.EditRecipe
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A very large photo is drawn in bands. Being cut short must cost at most the band that was being drawn. */
@RunWith(AndroidJUnit4::class)
class ResumedTiledExportDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "resumed-tiles-test")
    private val source = File(folder, "source.jpg")
    private val recipe = EditRecipe.forSource(MediaKey("external", 1), 0)
        .append(EditOperation.Filter("mono")).append(EditOperation.Rotate(90))

    @Before
    fun createSource() {
        folder.deleteRecursively()
        folder.mkdirs()
        InstrumentationRegistry.getInstrumentation().context.assets.open("large_200mp.jpg").use { input ->
            source.outputStream().use(input::copyTo)
        }
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private suspend fun export(partial: PartialWork, onFraction: suspend (Float) -> Unit = {}): File {
        val outcome = PhotoImageRenderer(context.contentResolver, maxExportPixels = 8_000_000L)
            .export(Uri.fromFile(source), recipe, File(folder, "unused.png"), onFraction = onFraction, partial = partial)
        return (outcome as? PhotoExportOutcome.Completed ?: error("$outcome")).file
    }

    @Test
    fun aPhotoCutShortSeveralTimesGoesOnAndIsTheSamePhoto() = runBlocking {
        val whole = export(PartialWork.open(File(folder, "whole"), "x"))
        val directory = File(folder, "resumed")
        var reached = 0f
        val bands = ArrayList<Float>()
        listOf(0.2f, 0.4f, 0.65f, 0.9f, 2f).forEach { stopAt ->
            var first = -1f
            joinAll(launch {
                export(PartialWork.open(directory, "x")) { fraction ->
                    if (first < 0) {
                        first = fraction
                        assertTrue("It went back from $reached to $fraction", fraction >= reached - 0.001f)
                    }
                    if (fraction > (bands.lastOrNull() ?: 0f)) bands += fraction
                    reached = fraction
                    if (fraction >= stopAt) throw CancellationException("The app was closed")
                }
            })
        }
        assertEquals("No band is drawn twice", bands.size, bands.distinct().size)
        val resumed = File(directory, "tiled.png")
        assertEquals(whole.length(), resumed.length())
        assertArrayEquals(PartialHash.of(whole), PartialHash.of(resumed))
    }

    private object PartialHash {
        fun of(file: File): ByteArray = java.security.MessageDigest.getInstance("SHA-256").also { digest ->
            file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1_024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
        }.digest()
    }
}
