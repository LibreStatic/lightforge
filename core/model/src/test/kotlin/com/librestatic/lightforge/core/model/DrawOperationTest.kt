package com.librestatic.lightforge.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawOperationTest {
    private val layers = listOf(
        DrawLayer.Stroke(
            id = "s", brush = DrawBrush.Highlighter, points = listOf(DrawPoint(0.1f, 0.2f), DrawPoint(0.3f, 0.4f)),
            colorArgb = 0xFFFFEB3B.toInt(), strokeWidth = 0.03f, opacity = 0.8f,
            transform = DrawTransform(0.01f, -0.02f, 1.5f, 0.5f, 33f),
        ),
        DrawLayer.Shape(
            id = "h", kind = DrawShapeKind.Arrow, points = listOf(DrawPoint(0.1f, 0.1f), DrawPoint(0.9f, 0.8f)),
            colorArgb = -65536, filled = false,
        ),
        DrawLayer.Redact("r1", RedactMode.Blur, RedactRegion.Brush(listOf(DrawPoint(0.5f, 0.5f)), 0.05f), 0.9f),
        DrawLayer.Redact("r2", RedactMode.Mosaic, RedactRegion.Rect(DrawPoint(0.1f, 0.1f), DrawPoint(0.4f, 0.3f))),
        DrawLayer.Redact("r3", RedactMode.Mosaic, RedactRegion.Oval(DrawPoint(0.2f, 0.2f), DrawPoint(0.6f, 0.9f)), 0f),
        DrawLayer.Image("i", "content://media/external/images/media/42?a=1,2", 0.5f, 0.4f, 0.3f, 1.5f, 12f, 0.5f),
        DrawLayer.Text("t", "Hola, mundo\nsegunda línea; 100%", -1, 0.08f, 0.5f, 0.9f, -5f, bold = false),
        DrawLayer.Sticker("e", "😀", 0.7f, 0.2f, 0.2f, 90f),
    )

    @Test
    fun codecRoundTripsEveryLayerKind() {
        val operation = EditOperation.Draw(layers)
        val encoded = EditOperationCodec.encode(operation)
        assertTrue(encoded.startsWith("draw,1,"))
        assertEquals(3, encoded.split(',').size)
        assertEquals(operation, EditOperationCodec.decode(encoded))
    }

    @Test
    fun codecRejectsUnknownVersionAndCorruptPayload() {
        runCatching { EditOperationCodec.decode("draw,2,AAAA") }.also { assertTrue(it.isFailure) }
        runCatching { EditOperationCodec.decode("draw,1,AAAAAQAAAAEJ") }.also { assertTrue(it.isFailure) }
    }

    @Test
    fun historyUndoRedoAndSingleSlot() {
        val base = EditHistory(emptyList(), EditRecipe.ephemeral("x"))
        val drawn = base.apply(EditOperation.Draw(layers.take(1)))
        val more = drawn.apply(EditOperation.Draw(layers.take(2)))
        assertEquals(1, more.present.operations.count { it is EditOperation.Draw })
        assertEquals(EditOperation.Draw(layers.take(1)), more.undo().present.operations.single())
        assertEquals(more.present, more.undo().redo().present)
    }

    @Test
    fun emptyDrawClearsTheSlotAndSurvivesGeometryChanges() {
        val history = EditHistory(emptyList(), EditRecipe.ephemeral("x"))
            .apply(EditOperation.Draw(layers.take(1)))
            .apply(EditOperation.Rotate(90))
            .apply(EditOperation.Crop(100, 100, 900, 900))
        assertEquals(1, history.present.operations.count { it is EditOperation.Draw })
        assertTrue(history.present.operations.contains(EditOperation.Rotate(90)))
        val cleared = history.apply(EditOperation.Draw(emptyList()))
        assertFalse(cleared.present.operations.any { it is EditOperation.Draw })
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateLayerIdsAreRejected() {
        EditOperation.Draw(listOf(layers[0], layers[0]))
    }

    @Test(expected = IllegalArgumentException::class)
    fun strokeNeedsPoints() {
        DrawLayer.Stroke(brush = DrawBrush.Pen, points = emptyList(), colorArgb = 0)
    }

    @Test
    fun transformIdentity() {
        assertTrue(DrawTransform().isIdentity)
        assertFalse(DrawTransform(rotationDegrees = 1f).isIdentity)
    }
}
