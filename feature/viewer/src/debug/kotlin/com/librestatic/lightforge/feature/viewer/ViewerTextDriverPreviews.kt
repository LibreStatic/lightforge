package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.QrPayloadParser
import com.librestatic.lightforge.feature.viewer.qr.QrChip
import com.librestatic.lightforge.feature.viewer.qr.QrViewerCode
import com.librestatic.lightforge.feature.viewer.qr.ViewerChipRow
import com.librestatic.lightforge.feature.viewer.text.TextChip
import com.librestatic.lightforge.feature.viewer.text.TextDetectedSheet

// Debug-only entry points for the Text chip and its sheet, built from the real components.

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

/** The sheet: selectable text with Copy, Share and Search for this text. */
@Preview
@Composable
fun ViewerTextSheetPreview() = LightforgeTheme {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        TextDetectedSheet(SampleText, onDismiss = {}, onSearch = {})
    }
}
