package com.librestatic.lightforge

import com.librestatic.lightforge.core.editing.image.PhotoExportWarning
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhotoSaveStepsTest {
    @get:Rule val folder = TemporaryFolder()

    private class Killed : Throwable()

    private enum class Kind(val raw: Boolean, val geometry: Boolean, val marks: Boolean, val cutOut: Boolean, val stages: List<String>) {
        Plain(false, false, false, false, listOf("render")),
        Raw(true, false, false, false, listOf("develop")),
        RawWithEdit(true, true, false, false, listOf("develop", "render")),
        Erased(false, false, true, false, listOf("whole", "erase")),
        CutOut(false, false, false, true, listOf("whole", "cutOut")),
        ErasedCutOut(false, false, true, true, listOf("whole", "erase", "cutOut")),
    }

    /** Writes what each stage was given, so the end result tells which files it was made of. */
    private class Tools(val done: MutableList<String>, val killAt: String? = null) : PhotoSaveTools {
        private fun make(stage: String, to: File, text: String): DrawnPhoto {
            if (stage == killAt) {
                to.writeText("half")
                throw Killed()
            }
            done += stage
            to.writeText(text)
            return DrawnPhoto(to, 4, 3, null, listOf(PhotoExportWarning.HdrMetadataNotCopied), "look")
        }

        override suspend fun develop(to: File) = make("develop", to, "developed")
        override suspend fun render(from: File?, to: File, bands: PartialWork) = make("render", to, "${from?.readText() ?: "original"}>rendered")
        override suspend fun renderWhole(to: File) { make("whole", to, "whole") }
        override suspend fun erase(from: File, to: File, lossless: Boolean) = make("erase", to, "${from.readText()}>erased:$lossless")
        override suspend fun cutOut(from: File, to: File) { make("cutOut", to, "${from.readText()}>cut") }
    }

    private fun parts(signature: String = "photo") = PartialWork.open(File(folder.root, "job"), signature)

    private suspend fun make(kind: Kind, parts: PartialWork, tools: PhotoSaveTools) =
        PhotoSaveSteps(parts, tools).make(kind.raw, kind.geometry, kind.marks, kind.cutOut, "image/webp", "webp")

    @Test
    fun beingKilledAtAnyStageRepeatsOnlyThatStage() = runBlocking {
        Kind.entries.forEach { kind ->
            parts().clear()
            val whole = make(kind, parts(), Tools(ArrayList())).file.readText()
            kind.stages.forEach { killed ->
                parts().clear()
                val done = ArrayList<String>()
                // Several times at the same stage, as a phone that keeps closing the app would do.
                repeat(4) {
                    val end = runCatching { make(kind, parts(), Tools(done, killAt = killed)) }
                    assertTrue(end.exceptionOrNull() is Killed)
                }
                val photo = make(kind, parts(), Tools(done))
                assertEquals("$kind killed at $killed", kind.stages, done)
                assertEquals(whole, photo.file.readText())
            }
        }
    }

    @Test
    fun aFinishedPictureIsNotMadeAgainAndKeepsWhatIsKnownAboutIt() = runBlocking {
        val first = make(Kind.RawWithEdit, parts(), Tools(ArrayList()))
        val done = ArrayList<String>()
        val second = make(Kind.RawWithEdit, parts(), Tools(done))
        assertTrue(done.isEmpty())
        assertEquals(first, second)
        assertEquals(listOf(PhotoExportWarning.HdrMetadataNotCopied), second.warnings)
        assertEquals("look", second.missingLookId)
    }

    @Test
    fun partsOfAnotherPhotoOrAnotherEditAreNotUsed() = runBlocking {
        runCatching { make(Kind.ErasedCutOut, parts("first"), Tools(ArrayList(), killAt = "cutOut")) }
        val done = ArrayList<String>()
        make(Kind.ErasedCutOut, parts("second"), Tools(done))
        assertEquals(Kind.ErasedCutOut.stages, done)
    }

    @Test
    fun aDamagedPictureIsMadeAgain() = runBlocking {
        make(Kind.Plain, parts(), Tools(ArrayList())).file.appendText("x")
        val done = ArrayList<String>()
        make(Kind.Plain, parts(), Tools(done))
        assertEquals(listOf("render"), done)
    }

    @Test
    fun earlierStepsGiveTheirRoomBackOnceThePictureExists() = runBlocking {
        val photo = make(Kind.ErasedCutOut, parts(), Tools(ArrayList()))
        assertEquals("image/png", photo.mimeType)
        assertNull(photo.missingLookId)
        assertFalse(File(folder.root, "job/whole").exists())
        assertFalse(File(folder.root, "job/erased.png").exists())
        assertTrue(photo.file.isFile)
    }

    @Test
    fun aPictureMadeInBandsStaysWhereItsBandsAre() = runBlocking {
        val parts = parts()
        val tools = object : PhotoSaveTools by Tools(ArrayList()) {
            override suspend fun render(from: File?, to: File, bands: PartialWork) =
                DrawnPhoto(bands.part("tiled.png") { it.writeText("bands") }, 9, 9, "image/png")
        }
        assertEquals("tiled.png", make(Kind.Plain, parts, tools).file.name)
        val again = make(Kind.Plain, parts(), Tools(ArrayList(), killAt = "render"))
        assertEquals("bands", again.file.readText())
        assertEquals("image/png", again.mimeType)
    }
}
