package com.librestatic.lightforge.feature.cast

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CastSourcesTest {
    private val files = mutableListOf<File>()

    @After fun cleanUp() = files.forEach { it.delete() }

    private fun tempFile(text: String = "data"): File = File.createTempFile("cast", ".bin").also {
        it.writeText(text)
        files += it
    }

    /** A source that builds a new temp file on every prepare, like a converted photo does. */
    private class Converting(val made: MutableList<File>) : PreparedSource("image/jpeg") {
        override suspend fun create(): CastSource {
            val f = File.createTempFile("conv", ".jpg").also { it.writeText("jpeg"); made += it }
            return FileCastSource(f, "image/jpeg")
        }
    }

    @Test fun previousOnAConvertedItemServesAFreshFileNotADeletedOne() = runBlocking {
        val made = mutableListOf<File>()
        val source = Converting(made)
        // Next -> Previous: the session prepares, releases when moving on, and prepares again.
        source.prepare()
        val first = made.single()
        assertEquals("jpeg", source.openStream(0, null).use { String(it.readBytes()) })
        source.release()
        assertFalse(first.exists())
        source.prepare()
        assertEquals(2, made.size)
        assertNotEquals(first, made[1])
        assertEquals("jpeg", source.openStream(0, null).use { String(it.readBytes()) })
        source.release()
        made.forEach { it.delete() }
    }

    @Test fun preparingTwiceWithoutReleaseReusesTheBuiltSource() = runBlocking {
        val made = mutableListOf<File>()
        val source = Converting(made)
        source.prepare()
        source.prepare()
        assertEquals(1, made.size)
        source.release()
    }

    @Test fun aReleasedSourceIsNotServableUntilPreparedAgain() = runBlocking {
        val source = Converting(mutableListOf())
        source.prepare()
        source.release()
        try {
            source.openStream(0, null)
            fail("expected Not prepared")
        } catch (_: IOException) {
        }
        assertNull(source.length)
        assertEquals("image/jpeg", source.mimeType)
    }

    // --- Location-safe video

    private fun stripper(failFor: Set<File> = emptySet()): (File) -> Unit = { f ->
        if (f in failFor) throw IOException("cannot strip")
        f.writeText("stripped:" + f.readText())
    }

    @Test fun aStrippableCopyIsServed() = runBlocking {
        val copy = tempFile("orig")
        var transcoded = false
        val safe = LocationSafeVideo({ copy }, { transcoded = true; tempFile("t") }, stripper())
        assertSame(copy, safe.passthrough())
        assertEquals("stripped:orig", copy.readText())
        assertFalse(transcoded)
    }

    @Test fun aCopyThatCannotBeStrippedIsDeletedAndTheVideoIsTranscodedInstead() = runBlocking {
        val copy = tempFile("orig")
        val out = tempFile("transcoded")
        val safe = LocationSafeVideo({ copy }, { out }, stripper(failFor = setOf(copy)))
        val served = safe.passthrough()
        assertSame(out, served)
        assertFalse("the unstripped copy must be gone", copy.exists())
        assertEquals("stripped:transcoded", out.readText())
    }

    @Test fun aCopyThatCannotBeMadeFallsBackToTranscoding() = runBlocking {
        val out = tempFile("transcoded")
        val safe = LocationSafeVideo({ throw IOException("Not enough free space") }, { out }, stripper())
        assertSame(out, safe.passthrough())
    }

    @Test fun ifTranscodingFailsTooNothingIsServed() = runBlocking {
        val copy = tempFile("orig")
        val safe = LocationSafeVideo({ copy }, { throw TranscodeFailedException("encoder died") }, stripper(failFor = setOf(copy)))
        try {
            safe.passthrough()
            fail("expected TranscodeFailedException")
        } catch (e: TranscodeFailedException) {
            assertEquals("encoder died", e.message)
        }
        assertFalse(copy.exists())
    }

    @Test fun aTranscodeWhoseLocationCannotBeRemovedFailsTheCastAndIsDeleted() = runBlocking {
        val out = tempFile("transcoded")
        val safe = LocationSafeVideo({ tempFile() }, { out }, stripper(failFor = setOf(out)))
        try {
            safe.transcoded()
            fail("expected TranscodeFailedException")
        } catch (_: TranscodeFailedException) {
        }
        assertFalse("an unstripped transcode must never stay around to be served", out.exists())
    }

    @Test fun aStrippedTranscodeIsServed() = runBlocking {
        val out = tempFile("transcoded")
        assertSame(out, LocationSafeVideo({ tempFile() }, { out }, stripper()).transcoded())
        assertEquals("stripped:transcoded", out.readText())
    }

    // --- Cache space

    @Test fun aCopyNeedsTheFileSizePlusAMargin() {
        val margin = 64L * 1024 * 1024
        assertTrue(CastCache.hasEnoughSpace(usableBytes = 1_000L + margin, neededBytes = 1_000L))
        assertFalse(CastCache.hasEnoughSpace(usableBytes = 1_000L + margin - 1, neededBytes = 1_000L))
        assertFalse(CastCache.hasEnoughSpace(usableBytes = 10, neededBytes = 0))
    }
}
