package com.librestatic.lightforge.feature.viewer.text

import com.librestatic.lightforge.core.model.RecognizedLine
import com.librestatic.lightforge.core.model.RecognizedText
import com.librestatic.lightforge.core.model.RecognizedWord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerDetectedTextTest {
    private fun word(text: String, line: Int) = RecognizedWord(text, 0f, 0f, 1f, 1f, line)

    @Test
    fun plainTextJoinsWordsAndLines() {
        val text = RecognizedText(listOf(RecognizedLine(listOf(word("Table", 0), word("7", 0))), RecognizedLine(listOf(word("Total", 1)))))
        assertEquals("Table 7\nTotal", text.plainText())
    }

    @Test
    fun normalizeTrimsLinesAndCollapsesBlankRuns() {
        assertEquals("Order 4471\n\nTotal 12", normalizeDetectedText("  Order 4471  \n\n\n\n Total 12 \n"))
    }

    @Test
    fun normalizeRejectsNoiseAndNull() {
        assertNull(normalizeDetectedText(null))
        assertNull(normalizeDetectedText(""))
        assertNull(normalizeDetectedText("  - |\n ."))
        assertNull(normalizeDetectedText("A1"))
        assertEquals("ABC", normalizeDetectedText("ABC"))
    }

    @Test
    fun storedTextWinsAndNeverScans() = runBlocking {
        var scans = 0
        val result = resolveDetectedText("Hello world") { scans++; "other" }
        assertEquals("Hello world", result)
        assertEquals(0, scans)
    }

    @Test
    fun indexedPhotoWithBlankTextIsReadAgainFromTheDecodedPhoto() = runBlocking {
        var scans = 0
        assertEquals("Hello world", resolveDetectedText("") { scans++; "Hello world" })
        assertEquals(1, scans)
        assertNull(resolveDetectedText("") { null })
        assertEquals(false, hasUsableStoredText(""))
        assertEquals(true, hasUsableStoredText("Hello world"))
    }

    @Test
    fun unindexedPhotoIsScannedAndNormalized() = runBlocking {
        assertEquals("Hello world", resolveDetectedText(null) { "  Hello world \n" })
        assertNull(resolveDetectedText(null) { null })
        assertNull(resolveDetectedText(null) { "." })
    }

    @Test
    fun replacementFrameScansTheDisplayedPhotoInsteadOfUsingStoredText() = runBlocking {
        var scans = 0
        assertEquals("Shown quietly", resolveDetectedText("Other frame", usePersisted = false) { scans++; "Shown quietly" })
        assertEquals(1, scans)
        assertNull(resolveDetectedText("Other frame", usePersisted = false) { scans++; null })
        assertEquals(2, scans)
    }

    @Test
    fun searchQueryIsSingleLineAndBounded() {
        assertEquals("Order 4471 Table 7", searchQueryFor("Order 4471\n\n Table 7 \n"))
        assertEquals(10, searchQueryFor("abcdefghij".repeat(20), maxChars = 10).length)
    }
}
