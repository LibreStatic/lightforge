package com.librestatic.lightforge.feature.photoeditor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.DrawBrush
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.model.DrawPoint
import com.librestatic.lightforge.core.model.DrawShapeKind
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.RedactMode
import com.librestatic.lightforge.core.model.RedactRegion
import kotlin.math.PI
import kotlin.math.sin

// Debug-only, zero-argument entry points for the Draw tab (tools/compose-driver). The editor keeps the layers in
// local state here, standing in for the edit history, so drawing, selecting and undoing-by-delete all work.
// Layer ids are fixed so the driver can click `photo-draw-layer-<id>`.

private fun demoLayers(): List<DrawLayer> = listOf(
    DrawLayer.Stroke(
        id = "demo-pen", brush = DrawBrush.Pen, colorArgb = 0xFFFF3B30.toInt(), strokeWidth = 0.012f,
        points = List(40) { i -> DrawPoint(0.1f + i * 0.008f, 0.3f + 0.05f * sin(i * PI.toFloat() / 6f)) },
    ),
    DrawLayer.Stroke(
        id = "demo-marker", brush = DrawBrush.Highlighter, colorArgb = 0xFFFFD60A.toInt(), strokeWidth = 0.035f, opacity = 0.9f,
        points = listOf(DrawPoint(0.15f, 0.55f), DrawPoint(0.6f, 0.55f)),
    ),
    DrawLayer.Shape(
        id = "demo-arrow", kind = DrawShapeKind.Arrow, colorArgb = 0xFFFFFFFF.toInt(), strokeWidth = 0.01f,
        points = listOf(DrawPoint(0.85f, 0.2f), DrawPoint(0.62f, 0.42f)),
    ),
    DrawLayer.Redact(
        id = "demo-blur", mode = RedactMode.Mosaic, intensity = 0.6f,
        region = RedactRegion.Rect(DrawPoint(0.62f, 0.62f), DrawPoint(0.9f, 0.85f)),
    ),
    DrawLayer.Text(id = "demo-text", text = "Summer 2026", colorArgb = 0xFFFFFFFF.toInt(), sizeFraction = 0.08f, centerX = 0.4f, centerY = 0.8f),
    DrawLayer.Sticker(id = "demo-sticker", emoji = "🔥", centerX = 0.8f, centerY = 0.5f, sizeFraction = 0.12f),
)

@Composable
private fun DrawEditorAt(
    tool: PhotoDrawTool,
    initial: List<DrawLayer>,
    ui: PhotoEditorInitialUi = PhotoEditorInitialUi(),
) {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            val photo = remember { drawFakePhoto() }
            var layers by remember { mutableStateOf(initial) }
            CompositionLocalProvider(
                LocalPhotoEditorInitialUi provides ui.copy(tool = PhotoEditorTool.Draw, drawTool = tool),
            ) {
                PhotoEditorContent(
                    state = PhotoEditorContentState(
                        preview = photo, originalPreview = photo, isDirty = layers.isNotEmpty(), canUndo = layers.isNotEmpty(),
                        drawLayers = layers,
                    ),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = { operation -> if (operation is EditOperation.Draw) layers = operation.layers },
                    onUndo = {},
                    onRedo = {},
                    onPickDrawImage = { },
                    onOpenWith = {},
                )
            }
        }
    }
}

/** Draw tab with the pen: tool carousel, layer chips, colours and width, over a photo with every kind of layer. */
@Preview
@Composable
fun PhotoDrawPreview() = DrawEditorAt(PhotoDrawTool.Pen, demoLayers())

/** Draw tab, blur-area tool: intensity and the rectangle/oval choice. */
@Preview
@Composable
fun PhotoDrawRedactPreview() = DrawEditorAt(PhotoDrawTool.PixelateRegion, demoLayers())

/** Draw tab, emoji tool: the way into the full picker and the row of recent and common stickers. */
@Preview
@Composable
fun PhotoDrawEmojiPreview() = DrawEditorAt(PhotoDrawTool.Emoji, demoLayers())

/** Draw tab, text tool: pick `photo-draw-layer-demo-text` to see the edit and delete actions and the handles. */
@Preview
@Composable
fun PhotoDrawTextPreview() = DrawEditorAt(PhotoDrawTool.Text, demoLayers())

/** Draw tab with nothing drawn yet. */
@Preview
@Composable
fun PhotoDrawEmptyPreview() = DrawEditorAt(PhotoDrawTool.Highlighter, emptyList())

/** Tools hidden: the top row and the button that brings them back. */
@Preview
@Composable
fun PhotoDrawHiddenToolsPreview() =
    DrawEditorAt(PhotoDrawTool.Pen, demoLayers(), PhotoEditorInitialUi(visibility = PhotoToolsVisibility.Hidden))

/** The controls as they look while a stroke goes under them. */
@Preview
@Composable
fun PhotoDrawSeeThroughPreview() = DrawEditorAt(PhotoDrawTool.Pen, demoLayers(), PhotoEditorInitialUi(seeThrough = true))

/** Zoomed in and moved past the photo's top left corner, with the options folded. */
@Preview
@Composable
fun PhotoDrawPastTheEdgePreview() = DrawEditorAt(
    PhotoDrawTool.Pen,
    demoLayers(),
    PhotoEditorInitialUi(visibility = PhotoToolsVisibility.ToolsOnly, transform = CanvasTransform(3f, androidx.compose.ui.geometry.Offset(2900f, 1700f))),
)

private fun drawFakePhoto(): Bitmap = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).also { bitmap ->
    val paint = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, 900f, intArrayOf(0xFF1E3A5F.toInt(), 0xFFE07A5F.toInt(), 0xFFF2CC8F.toInt()), null, Shader.TileMode.CLAMP)
    }
    Canvas(bitmap).drawRect(0f, 0f, 1200f, 900f, paint)
}
