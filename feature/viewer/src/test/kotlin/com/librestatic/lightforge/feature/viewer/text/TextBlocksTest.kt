package com.librestatic.lightforge.feature.viewer.text

import com.librestatic.lightforge.core.model.RecognizedLine
import com.librestatic.lightforge.core.model.RecognizedText
import com.librestatic.lightforge.core.model.RecognizedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TextBlocksTest {
    private fun line(text: String, index: Int, left: Float, top: Float, right: Float, bottom: Float): RecognizedLine {
        val parts = text.split(" ")
        val step = (right - left) / parts.size
        return RecognizedLine(parts.mapIndexed { i, part -> RecognizedWord(part, left + step * i, top, left + step * (i + 1), bottom, index) })
    }

    @Test
    fun closeLinesOfTheSameSizeFormOneBlock() {
        val recognized = RecognizedText(
            listOf(
                line("2 x Flat white", 0, 0.1f, 0.10f, 0.6f, 0.14f),
                line("1 x Cheesecake", 1, 0.1f, 0.15f, 0.6f, 0.19f),
            ),
        )
        val block = groupTextBlocks(recognized).single()
        assertEquals("2 x Flat white\n1 x Cheesecake", block.text)
        assertEquals(BlockBox(0.1f, 0.10f, 0.6f, 0.19f), block.box)
    }

    @Test
    fun farApartLinesFormSeparateBlocks() {
        val recognized = RecognizedText(
            listOf(
                line("Receipt", 0, 0.1f, 0.10f, 0.5f, 0.14f),
                line("Thank you", 1, 0.1f, 0.50f, 0.5f, 0.54f),
            ),
        )
        assertEquals(listOf("Receipt", "Thank you"), groupTextBlocks(recognized).map { it.text })
        assertEquals(listOf(0, 1), groupTextBlocks(recognized).map { it.id })
    }

    @Test
    fun aMuchBiggerLineStartsANewBlock() {
        val recognized = RecognizedText(
            listOf(
                line("Total", 0, 0.1f, 0.10f, 0.5f, 0.13f),
                line("30.000", 1, 0.1f, 0.135f, 0.5f, 0.21f),
            ),
        )
        assertEquals(2, groupTextBlocks(recognized).size)
    }

    @Test
    fun linesInSeparateColumnsAreNotJoined() {
        val recognized = RecognizedText(
            listOf(
                line("Left", 0, 0.05f, 0.10f, 0.30f, 0.14f),
                line("Right", 1, 0.60f, 0.15f, 0.90f, 0.19f),
            ),
        )
        assertEquals(2, groupTextBlocks(recognized).size)
    }

    @Test
    fun plainTextBlocksHaveNoPosition() {
        val blocks = blocksFromPlainText("Order 4471\n\nTotal 12.30 EUR\nThanks")
        assertEquals(listOf("Order 4471", "Total 12.30 EUR\nThanks"), blocks.map { it.text })
        blocks.forEach { assertNull(it.box) }
        assertEquals(listOf("Order 4471", "Table 7"), blocksFromPlainText("Order 4471\nTable 7").map { it.text })
    }

    @Test
    fun compactPanelHeightFollowsTheFractionInATallWindow() {
        assertEquals(400f, compactPanelHeight(2000f, 400f, 0f), 0.01f)
        assertEquals(900f, compactPanelHeight(2000f, 400f, 0.5f), 0.01f)
        assertEquals(1400f, compactPanelHeight(2000f, 400f, 1f), 0.01f)
        assertEquals(1400f, compactPanelHeight(2000f, 400f, 1.5f), 0.01f)
    }

    @Test
    fun compactPanelNeverShrinksBelowItsClosedHeightInASmallWindow() {
        assertEquals(250f, compactPanelHeight(300f, 250f, 0f), 0.01f)
        assertEquals(250f, compactPanelHeight(300f, 250f, 0.5f), 0.01f)
        assertEquals(250f, compactPanelHeight(300f, 250f, 1f), 0.01f)
    }

    @Test
    fun photoFrameFillsWhatTheBottomPanelLeaves() {
        val frame = compactPhotoFrame(900f, 2000f, compactPanelHeight(2000f, 400f, 0.5f))
        assertEquals(androidx.compose.ui.geometry.Rect(0f, 0f, 900f, 1100f), frame)
        assertEquals(0f, compactPhotoFrame(900f, 300f, 500f).height, 0f)
    }

    @Test
    fun selectedBlocksOrAllWhenNothingIsSelected() {
        val blocks = listOf(TextBlock(0, "A", null), TextBlock(1, "B", null), TextBlock(2, "C", null))
        assertEquals("A\nB\nC", textOfBlocks(blocks, emptySet()))
        assertEquals("A\nC", textOfBlocks(blocks, setOf(2, 0)))
        assertNotNull(blocks.first())
    }

    @Test
    fun selectionFollowsTheLinesWhenTheBlocksAreReplaced() {
        val textOnly = listOf(TextBlock(0, "Total", null), TextBlock(1, "10.00", null), TextBlock(2, "Tax", null), TextBlock(3, "10.00", null))
        val positioned = listOf(TextBlock(0, "Shop", null), TextBlock(1, "Total\n10.00", null), TextBlock(2, "Tax\n10.00", null))
        assertEquals(setOf(2), remapSelection(textOnly, positioned, setOf(3)))
        assertEquals(setOf(1), remapSelection(textOnly, positioned, setOf(0, 1)))
        assertEquals(emptySet<Int>(), remapSelection(textOnly, listOf(TextBlock(0, "Other", null)), setOf(2)))
    }
}
