package com.librestatic.lightforge.feature.places

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import java.io.File

// Debug-only entry points for tools/compose-driver. MapLibre's snapshotter needs its native
// renderer, which does not exist under Robolectric, so a fake renderer returns a generated bitmap
// and the frame, attribution chip and sizing of the real PlaceMapPreview can be checked.

private val fakeRenderer = PlaceMapRenderer { request ->
    Bitmap.createBitmap(request.widthPx, request.heightPx, Bitmap.Config.ARGB_8888)
        .apply {
            eraseColor(if (request.dark) Color.rgb(0x20, 0x3f, 0x55) else Color.rgb(0xd5, 0xe1, 0xc4))
        }
        .asImageBitmap()
}

private val failingRenderer = PlaceMapRenderer { null }

@Composable
private fun PlaceMapPreviewFrame(render: PlaceMapRenderer) {
    LightforgeTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.padding(16.dp)) {
                PlaceMapPreview(
                    latitude = -34.6037,
                    longitude = -58.3816,
                    packs = emptyList(),
                    fileOf = { File(it.fileName) },
                    render = render,
                )
            }
        }
    }
}

/** The rendered map with its attribution chip. */
@Preview
@Composable
fun PlaceMapPreviewDriverPreview() = PlaceMapPreviewFrame(fakeRenderer)

/** Rendering failed: the preview collapses to nothing. */
@Preview
@Composable
fun PlaceMapPreviewFailedDriverPreview() = PlaceMapPreviewFrame(failingRenderer)
