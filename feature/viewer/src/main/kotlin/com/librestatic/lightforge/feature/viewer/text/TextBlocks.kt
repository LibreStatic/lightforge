package com.librestatic.lightforge.feature.viewer.text

import com.librestatic.lightforge.core.model.RecognizedLine
import com.librestatic.lightforge.core.model.RecognizedText
import kotlin.math.max
import kotlin.math.min

/** Where a block sits on the photo, as fractions (0..1) of the photo's width and height. */
internal data class BlockBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** A run of lines that belong together on the photo. [box] is null when only the text is known. */
internal data class TextBlock(val id: Int, val text: String, val box: BlockBox?)

/** Lines whose gap is under this many line heights, and that overlap sideways, are one block. */
private const val MaxGapInLineHeights = 0.7f

/** A line this much taller or shorter than the one above it starts a new block (a heading, a total). */
private const val MaxHeightRatio = 1.5f

private fun RecognizedLine.box(): BlockBox? {
    if (words.isEmpty()) return null
    return BlockBox(words.minOf { it.left }, words.minOf { it.top }, words.maxOf { it.right }, words.maxOf { it.bottom })
}

private fun BlockBox.union(other: BlockBox) =
    BlockBox(min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom))

private fun BlockBox.joins(next: BlockBox, previousLine: BlockBox): Boolean {
    val lineHeight = previousLine.bottom - previousLine.top
    val nextHeight = next.bottom - next.top
    if (lineHeight <= 0f || nextHeight <= 0f) return false
    val gap = next.top - previousLine.bottom
    val ratio = max(lineHeight, nextHeight) / min(lineHeight, nextHeight)
    val overlapsSideways = next.left <= right && next.right >= left
    return gap <= MaxGapInLineHeights * lineHeight && ratio <= MaxHeightRatio && overlapsSideways
}

/** Groups the recognized lines (already in reading order) into blocks, each with the box that wraps its lines. */
internal fun groupTextBlocks(recognized: RecognizedText): List<TextBlock> {
    val blocks = mutableListOf<TextBlock>()
    var lines = mutableListOf<String>()
    var box: BlockBox? = null
    var previousLine: BlockBox? = null

    fun flush() {
        val wrapped = box
        if (wrapped != null && lines.isNotEmpty()) blocks += TextBlock(blocks.size, lines.joinToString("\n"), wrapped)
        lines = mutableListOf()
        box = null
        previousLine = null
    }

    for (line in recognized.lines) {
        val lineBox = line.box() ?: continue
        val text = line.words.joinToString(" ") { it.text }.trim()
        if (text.isEmpty()) continue
        val current = box
        val before = previousLine
        if (current != null && before != null && !current.joins(lineBox, before)) flush()
        box = box?.union(lineBox) ?: lineBox
        lines += text
        previousLine = lineBox
    }
    flush()
    return blocks
}

/** Blocks without positions, for when the photo could not be read again: paragraphs, or lines when there is one paragraph. */
internal fun blocksFromPlainText(text: String): List<TextBlock> {
    val paragraphs = text.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
    val parts = if (paragraphs.size > 1) paragraphs else text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    return parts.mapIndexed { index, part -> TextBlock(index, part, null) }
}

/** The text of the [selected] blocks in reading order, or of every block when nothing is selected. */
internal fun textOfBlocks(blocks: List<TextBlock>, selected: Set<Int>): String =
    blocks.filter { selected.isEmpty() || it.id in selected }.joinToString("\n") { it.text }

/**
 * The ids of [next] that hold a line picked in [previous]. The two lists number and group the text differently, so
 * lines are matched by their words, and by order among equal lines. A line read differently drops out of the pick.
 */
internal fun remapSelection(previous: List<TextBlock>, next: List<TextBlock>, selected: Set<Int>): Set<Int> {
    fun keys(blocks: List<TextBlock>): List<Pair<Int, Pair<String, Int>>> {
        val seen = mutableMapOf<String, Int>()
        return blocks.flatMap { block ->
            block.text.lines().map { line ->
                val words = line.trim().lowercase().split(Regex("\\s+")).joinToString(" ")
                val nth = seen.merge(words, 1, Int::plus)!!
                block.id to (words to nth)
            }
        }
    }
    val picked = keys(previous).filter { it.first in selected }.mapTo(mutableSetOf()) { it.second }
    return keys(next).filter { it.second in picked }.mapTo(mutableSetOf()) { it.first }
}
