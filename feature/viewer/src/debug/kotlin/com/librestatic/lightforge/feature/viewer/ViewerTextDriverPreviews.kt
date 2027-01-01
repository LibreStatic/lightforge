package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.QrPayloadParser
import com.librestatic.lightforge.feature.viewer.qr.QrChip
import com.librestatic.lightforge.feature.viewer.qr.QrViewerCode
import com.librestatic.lightforge.feature.viewer.qr.ViewerChipRow
import com.librestatic.lightforge.feature.viewer.text.TextChip
import com.librestatic.lightforge.feature.viewer.text.BlockBox
import com.librestatic.lightforge.feature.viewer.text.TextBlock
import com.librestatic.lightforge.feature.viewer.text.TextInPhotoContent
import com.librestatic.lightforge.feature.viewer.text.blocksFromPlainText

// Debug-only entry points for the Text chip and its panel, built from the real components.

private const val SampleText = "Order 4471\nTable 7\n2 x Flat white   7.40\n1 x Cheesecake   4.90\nTotal 12.30 EUR"

/** The Text chip next to a QR chip, as the viewer lays them out above the action pill. */
@Preview
@Composable
fun ViewerTextChipRowPreview() = LightforgeTheme {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim), contentAlignment = Alignment.BottomCenter) {
        ViewerChipRow(visible = true) {
            TextChip(onClick = {})
            QrChip(QrViewerCode(QrPayloadParser.parse("https://www.example.com/menu"), 0.4f, 0.35f, 0.55f, 0.55f), onClick = {})
        }
    }
}

/**
 * The text panel over a sample receipt. Render it at w360dp (bottom panel), w800dp-h360dp (tabs beside the photo)
 * and w900dp-h900dp (two panes); tap blocks with `click tag=viewerTextBlock-1`.
 */
@Preview
@Composable
fun ViewerTextPanelPreview() = LightforgeTheme {
    val photo = remember { sampleReceiptPhoto() }
    TextInPhotoContent(photo, SampleBlocks, onDismiss = {}, onSearch = {}, confirmCopy = true)
}

/** The same panel when the photo could not be read again: blocks come from the stored text and carry no outlines. */
@Preview
@Composable
fun ViewerTextPanelPlainPreview() = LightforgeTheme {
    val photo = remember { sampleReceiptPhoto() }
    TextInPhotoContent(photo, blocksFromPlainText(SampleText), onDismiss = {}, onSearch = null, confirmCopy = true)
}

/**
 * A wide photo of a table: many small blocks, one per cell. Render it at the foldable's inner size to see the text
 * go below the photo, and check that the badges stay smaller than the cells they mark.
 */
@Preview
@Composable
fun ViewerTextPanelTablePreview() = LightforgeTheme {
    val photo = remember { sampleTablePhoto() }
    TextInPhotoContent(photo, TableBlocks, onDismiss = {}, onSearch = {}, confirmCopy = true)
}

private const val TableColumns = 4
private const val TableRows = 7
private val TableCells = listOf("Item", "Date", "Ref", "Amount")

private val TableBlocks: List<TextBlock> = buildList {
    for (row in 0 until TableRows) for (column in 0 until TableColumns) {
        val text = when {
            row == 0 -> TableCells[column]
            column == 0 -> "Order ${row * 7}"
            column == 1 -> "${10 + row}/12/2026"
            column == 2 -> "0000 ${1000 + row * 37} 55${row}1"
            else -> "$ ${row * 1250 + 40}.00"
        }
        val left = 0.04f + column * 0.24f
        val top = 0.08f + row * 0.125f
        add(TextBlock(size, text, BlockBox(left, top, left + 0.2f, top + 0.06f)))
    }
}

/** A 1600x900 photo of a printed table, with each cell's text written where its block is. */
private fun sampleTablePhoto(): ImageBitmap {
    val bitmap = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0xFFEDE8DC.toInt()
    canvas.drawRect(0f, 0f, 1600f, 900f, paint)
    paint.color = 0xFF222222.toInt()
    paint.textAlign = Paint.Align.LEFT
    paint.textSize = 30f
    TableBlocks.forEach { block ->
        val box = block.box ?: return@forEach
        canvas.drawText(block.text, box.left * 1600f, box.bottom * 900f - 6f, paint)
    }
    return bitmap.asImageBitmap()
}

/** Only clock times, which are not worth a chip: the values row must be absent and the panel must still make sense. */
@Preview
@Composable
fun ViewerTextPanelTimesOnlyPreview() = LightforgeTheme {
    val photo = remember { sampleReceiptPhoto() }
    val blocks = listOf(
        TextBlock(0, "2:35", BlockBox(0.20f, 0.12f, 0.80f, 0.18f)),
        TextBlock(1, "1:52 PM", BlockBox(0.25f, 0.23f, 0.75f, 0.28f)),
        TextBlock(2, "Hello there", BlockBox(0.28f, 0.33f, 0.72f, 0.43f)),
    )
    TextInPhotoContent(photo, blocks, onDismiss = {}, onSearch = {}, confirmCopy = true)
}

private val SampleBlocks = listOf(
    TextBlock(0, "Comprobante de pago", BlockBox(0.20f, 0.12f, 0.80f, 0.18f)),
    TextBlock(1, "21 dic 2026 · 11:18", BlockBox(0.25f, 0.23f, 0.75f, 0.28f)),
    TextBlock(2, "$ 30.000", BlockBox(0.28f, 0.33f, 0.72f, 0.43f)),
    TextBlock(3, "Lina Prado", BlockBox(0.33f, 0.49f, 0.67f, 0.54f)),
    TextBlock(4, "0000 0000 0000", BlockBox(0.27f, 0.59f, 0.73f, 0.64f)),
    TextBlock(5, "Gracias por tu compra", BlockBox(0.22f, 0.70f, 0.78f, 0.75f)),
)

/** A 600x800 photo of a paper receipt on a table, with the sample blocks written where their boxes are. */
private fun sampleReceiptPhoto(): ImageBitmap {
    val bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0xFF8B6B4A.toInt()
    canvas.drawRect(0f, 0f, 600f, 800f, paint)
    paint.color = 0xFFF1EBDD.toInt()
    canvas.drawRect(60f, 50f, 540f, 760f, paint)
    paint.color = 0xFF222222.toInt()
    paint.textAlign = Paint.Align.CENTER
    SampleBlocks.forEach { block ->
        val box = block.box ?: return@forEach
        paint.textSize = (box.bottom - box.top) * 800f * 0.6f
        canvas.drawText(block.text, (box.left + box.right) / 2f * 600f, box.bottom * 800f - (box.bottom - box.top) * 800f * 0.25f, paint)
    }
    return bitmap.asImageBitmap()
}
