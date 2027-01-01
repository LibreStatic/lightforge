package com.librestatic.lightforge.core.editing.video

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exports that are cut short many times must end up as the same video as one that is left alone. */
@RunWith(AndroidJUnit4::class)
class ResumedVideoExportDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "resumed-export-test")
    private lateinit var source: File

    @Before
    fun createSource() {
        folder.deleteRecursively()
        folder.mkdirs()
        source = File(folder, "source.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("counter_35s.mp4").use { input ->
            source.outputStream().use(input::copyTo)
        }
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun aVideoCutShortAgainAndAgainHasEveryPictureOfTheSourceOnce() = runBlocking {
        val recipe = VideoEditRecipe(colorGrade = VideoColorGrade(exposureEv = 0.02f))
        val made = exportCutShort(recipe)
        val original = track(source, "video/")
        val exported = track(made, "video/")
        assertEquals(original.times.size, exported.times.size)
        original.times.zip(exported.times).forEach { (before, after) -> assertTrue("$before became $after", abs(before - after) <= 1_500) }
        assertTrue(abs(track(source, "audio/").lastUs - track(made, "audio/").lastUs) < 60_000)
        // Around the joints and in the middle of a stretch the picture is the one the source has there.
        listOf(500, 9_800, 10_033, 10_300, 15_000, 19_967, 20_000, 20_100, 30_000, 34_500).forEach { millis ->
            assertTrue("Picture at $millis ms", difference(source, made, millis * 1_000L) < 14)
        }
    }

    @Test
    fun aSlowerVideoIsTheSameWithAndWithoutInterruptions() =
        sameWithAndWithoutInterruptions(VideoEditRecipe(speed = 0.5f, interpolateSlowMotion = false), listOf(9_900, 10_100, 40_000, 69_000))

    @Test
    fun aFasterVideoIsTheSameWithAndWithoutInterruptions() =
        sameWithAndWithoutInterruptions(VideoEditRecipe(speed = 1.5f), listOf(500, 9_900, 10_100, 22_000))

    private fun sameWithAndWithoutInterruptions(recipe: VideoEditRecipe, atMillis: List<Int>) = runBlocking {
        val whole = export(recipe, PartialWork.open(File(folder, "whole"), "x"))
        val resumed = exportCutShort(recipe)
        val expected = track(whole, "video/")
        val actual = track(resumed, "video/")
        assertEquals(expected.times.size, actual.times.size)
        expected.times.zip(actual.times).forEach { (first, second) -> assertTrue(abs(first - second) <= 1_500) }
        assertEquals(track(whole, "audio/").times, track(resumed, "audio/").times)
        atMillis.forEach { millis ->
            assertTrue("Picture at $millis ms", difference(whole, resumed, millis * 1_000L) < 14)
        }
    }

    @Test
    fun finishedStretchesAreNotMadeAgainAndOtherEditsDoNotUseThem() = runBlocking {
        val recipe = VideoEditRecipe(colorGrade = VideoColorGrade(exposureEv = 0.02f))
        val directory = File(folder, "parts")
        cutShort(recipe, directory, finished = 2)
        val finished = stretches(directory)
        assertTrue("Some stretches are finished, not all: $finished", finished.size in 1..3)

        var first = -1f
        export(recipe, PartialWork.open(directory, "x")) { progress ->
            if (first < 0 && progress.phase == VideoExportPhase.Rendering) first = progress.fraction ?: 0f
        }
        assertTrue("It started over at $first", first > 0.2f)

        cutShort(recipe, File(folder, "other"), finished = 1)
        assertFalse(stretches(File(folder, "other")).isEmpty())
        PartialWork.open(File(folder, "other"), "another edit")
        assertTrue(stretches(File(folder, "other")).isEmpty())
    }

    private suspend fun export(recipe: VideoEditRecipe, partial: PartialWork, onProgress: (VideoExportProgress) -> Unit = {}): File =
        Media3VideoExporter(context).export(
            VideoExportRequest(Uri.fromFile(source), File(folder, "unused.mp4"), recipe, partial = partial, onProgress = onProgress),
        ).output

    /**
     * Cancels the export in the middle of the stretch after the first [finished] ones; what is on disk is what a
     * killed process would leave. Returns the video if it was ready before that.
     */
    private suspend fun cutShort(recipe: VideoEditRecipe, directory: File, finished: Int): File? = coroutineScope {
        var made: File? = null
        val job = launch { made = export(recipe, PartialWork.open(directory, "x")) }
        while (job.isActive && stretches(directory).size < finished) delay(5)
        delay(40)
        job.cancelAndJoin()
        made
    }

    private suspend fun exportCutShort(recipe: VideoEditRecipe): File {
        val directory = File(folder, "resumed")
        val changes = HashMap<String, Long>()
        for (finished in 0..20) {
            val made = cutShort(recipe, directory, finished)
            if (made != null) {
                assertTrue("It was cut short $finished times", finished >= 2)
                return made
            }
            assertTrue(stretches(directory).size >= finished)
            stretches(directory).forEach { (name, changed) ->
                assertEquals("$name was made twice", changes.getOrPut(name) { changed }, changed)
            }
        }
        throw AssertionError("It never ends")
    }

    private fun stretches(directory: File): Map<String, Long> = directory.listFiles().orEmpty()
        .filter { it.name.startsWith("video-") && !it.name.endsWith(PartialWork.DraftSuffix) }
        .associate { it.name to it.lastModified() }

    private class Track(val times: List<Long>) { val lastUs get() = times.last() }

    private fun track(file: File, kind: String): Track {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            val index = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith(kind)
            }
            extractor.selectTrack(index)
            val times = ArrayList<Long>()
            while (extractor.sampleTrackIndex >= 0) {
                times += extractor.sampleTime
                extractor.advance()
            }
            return Track(times.sorted())
        } finally {
            extractor.release()
        }
    }

    /** Mean difference of each color, 0 to 255. */
    private fun difference(first: File, second: File, timeUs: Long): Double {
        val pictures = listOf(first, second).map { file ->
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(file.path)
                val frame = checkNotNull(retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST))
                Bitmap.createScaledBitmap(frame, 160, 90, true)
            }
        }
        var sum = 0L
        for (y in 0 until 90) for (x in 0 until 160) {
            val a = pictures[0].getPixel(x, y)
            val b = pictures[1].getPixel(x, y)
            sum += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
        }
        return sum / (3.0 * 160 * 90)
    }
}
