package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Debug-only entry point for tools/compose-driver and Android Studio previews.

/** The drag shadow of a media drag out: one item, a few, and the capped "99+" badge. */
@OptIn(ExperimentalLayoutApi::class)
@Preview
@Composable
fun MediaDragShadowPreview() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Shadow(1)
                    Shadow(3)
                    Shadow(99)
                    Shadow(240)
                }
                Text("Shadow with no thumbnail yet", style = MaterialTheme.typography.labelLarge)
                Shadow(2, thumbnail = false)
            }
        }
    }
}

@Composable
private fun Shadow(count: Int, thumbnail: Boolean = true) {
    val measurer = rememberTextMeasurer()
    val bitmap = remember(thumbnail) { if (thumbnail) sampleThumbnail() else null }
    val placeholder = MaterialTheme.colorScheme.surfaceContainerHighest
    val badge = MaterialTheme.colorScheme.primaryContainer
    val onBadge = MaterialTheme.colorScheme.onPrimaryContainer
    val style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp)
    Canvas(
        Modifier
            .size(96.dp)
            .testTag("drag-shadow-$count")
            .semantics { contentDescription = "Drag shadow, $count item(s), badge ${dragOutBadgeLabel(count) ?: "none"}" },
    ) {
        drawMediaDragShadow(bitmap, count, placeholder, badge, onBadge, measurer, style)
    }
}

private fun sampleThumbnail(): ImageBitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(160, 120, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.rgb(0x3A, 0x6E, 0xA5))
    val paint = android.graphics.Paint().apply { color = android.graphics.Color.rgb(0xF2, 0xC1, 0x4E) }
    canvas.drawCircle(120f, 36f, 18f, paint)
    paint.color = android.graphics.Color.rgb(0x2E, 0x7D, 0x4F)
    canvas.drawRect(0f, 84f, 160f, 120f, paint)
    return bitmap.asImageBitmap()
}
