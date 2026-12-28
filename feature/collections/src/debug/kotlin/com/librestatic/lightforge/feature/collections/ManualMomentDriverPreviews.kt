package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryFoldInfo
import com.librestatic.lightforge.core.designsystem.GalleryFoldOrientation
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalGalleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.designsystem.galleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake photos (drawn
// gradients) into the real memory review; reordering, removing and typing work when driven.
internal fun photos(count: Int) = (1..count).map { index ->
    TimelineMedia(MediaKey("external_primary", index.toLong()), MediaKind.Image, 1, index * 1_000L, 1200, 900, 0,
        displayName = "photo_$index.jpg")
}

internal fun picture(media: TimelineMedia, size: Int): ImageBitmap {
    val hue = (media.key.mediaStoreId * 47 % 360).toFloat()
    val bitmap = ImageBitmap(size, size)
    val brush = Brush.linearGradient(
        listOf(Color.hsv(hue, 0.35f, 0.95f), Color.hsv((hue + 40f) % 360f, 0.7f, 0.45f)), Offset.Zero, Offset(size.toFloat(), size.toFloat()))
    val paint = Paint().also { brush.applyTo(Size(size.toFloat(), size.toFloat()), it, 1f) }
    Canvas(bitmap).apply {
        drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        drawCircle(Offset(size * 0.65f, size * 0.35f), size * 0.12f, Paint().apply { color = Color.White.copy(alpha = 0.7f) })
    }
    return bitmap
}

@Composable
private fun Review(count: Int = 15, error: Boolean = false) = LightforgeTheme {
    ManualMomentScreen("preview", photos(count), busy = false, error = error, onCreate = { _, _, _, _ -> }, onCancel = {},
        special = setOf(MediaKey("external_primary", 4)), onAdd = {}, loadImage = ::picture)
}

@Preview
@Composable
fun ManualMomentPreview() = Review()

@Preview
@Composable
fun ManualMomentErrorPreview() = Review(count = 1, error = true)

/** Half-folded on a table: use a window of about 920 × 820 dp. */
@Preview
@Composable
fun ManualMomentTabletopPreview() {
    val fold = GalleryFoldInfo(GalleryFoldOrientation.Horizontal, isSeparating = true, left = 0.dp, top = 402.dp, right = 920.dp, bottom = 418.dp)
    CompositionLocalProvider(LocalGalleryAdaptiveLayoutInfo provides galleryAdaptiveLayoutInfo(920.dp, fold, 820.dp)) { Review() }
}

private val sampleCover = picture(photos(1).first(), 256)

@Composable
private fun Recovery(state: ManualMomentRecoveryState, photos: Int? = 30, title: String = "Weekend") = LightforgeTheme {
    // The main window needs a size of its own; the dialog is a separate root (shoot it by its tag).
    Surface(Modifier.fillMaxSize()) {}
    ManualMomentRecoveryDialog(state, title, photos, sampleCover, busy = false, error = false, onContinue = {}, onDiscard = {}, onLater = {})
}

@Preview
@Composable
fun ManualMomentRecoveryPreview() = Recovery(ManualMomentRecoveryState.Unavailable)

@Preview
@Composable
fun ManualMomentRecoveryConflictPreview() = Recovery(ManualMomentRecoveryState.Conflict)

@Preview
@Composable
fun ManualMomentRecoveryMissingPreview() = Recovery(ManualMomentRecoveryState.Missing, title = "")

@Preview
@Composable
fun ManualMomentRecoveryCommittedPreview() = Recovery(ManualMomentRecoveryState.Committed)

/** The four cases one below the other, without their sheet (the driver crops sheets wrongly). Use a window about 1600 dp high. */
@Preview
@Composable
fun ManualMomentRecoveryCasesPreview() = LightforgeTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column {
            ManualMomentRecoveryState.entries.forEach { state ->
                ManualMomentRecoveryContent(state, "Weekend", 30, sampleCover, busy = false, error = false,
                    onContinue = {}, onDiscard = {}, onLater = {}, modifier = Modifier.padding(24.dp))
            }
        }
    }
}
