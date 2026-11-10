package com.librestatic.lightforge.feature.viewer.sphere

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.feature.viewer.qr.ViewerChipRow
import com.librestatic.lightforge.feature.viewer.text.TextChip

// Debug-only entry points for the 360 degree view. The GL surface cannot run headless, so the screen is
// rendered with a stand-in surface; the controls on top are the production ones.

@Composable
private fun SurfacePlaceholder() {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(scheme.primaryContainer, scheme.tertiaryContainer))),
        contentAlignment = Alignment.Center,
    ) {
        Text("GL surface placeholder", color = scheme.onPrimaryContainer)
    }
}

@Composable
private fun SphereScreenFrame(load: SphereLoad, gyroAvailable: Boolean = true, gyroInitially: Boolean = false, video: Boolean = false) = LightforgeTheme {
    var gyro by remember { mutableStateOf(gyroInitially) }
    SphereViewerScreen(
        load = load,
        gyroAvailable = gyroAvailable,
        gyroEnabled = gyro,
        onGyroChange = { gyro = it },
        onReset = {},
        onClose = {},
        playback = if (video) SpherePlayback(true, 42_000, 120_000, {}, {}) else null,
    ) {
        if (load == SphereLoad.Ready) SurfacePlaceholder()
    }
}

/** The chip row of a photo sphere that also holds text: the 360 degree chip sits first. */
@Preview
@Composable
fun SphereChipRowPreview() = LightforgeTheme {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim), contentAlignment = Alignment.BottomCenter) {
        ViewerChipRow(visible = true) {
            SphereChip(onClick = {})
            TextChip(onClick = {})
        }
    }
}

/** The sphere viewer with its controls: close, motion control (off) and reset. */
@Preview
@Composable
fun SphereViewerReadyPreview() = SphereScreenFrame(SphereLoad.Ready)

/** Motion control switched on (click tag=sphereGyro toggles it). */
@Preview
@Composable
fun SphereViewerGyroOnPreview() = SphereScreenFrame(SphereLoad.Ready, gyroInitially = true)

/** A phone without a rotation-vector sensor: no motion toggle. */
@Preview
@Composable
fun SphereViewerNoGyroPreview() = SphereScreenFrame(SphereLoad.Ready, gyroAvailable = false)

/** While the picture decodes. */
@Preview
@Composable
fun SphereViewerLoadingPreview() = SphereScreenFrame(SphereLoad.Loading)

/** When the picture cannot be opened. */
@Preview
@Composable
fun SphereViewerFailedPreview() = SphereScreenFrame(SphereLoad.Failed)

/** A 360 video: the same controls plus play/pause and a seek bar. */
@Preview
@Composable
fun SphereViewerVideoPreview() = SphereScreenFrame(SphereLoad.Ready, video = true)
