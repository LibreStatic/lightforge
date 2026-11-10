package com.librestatic.lightforge.feature.viewer.sphere

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.feature.viewer.R
import com.librestatic.lightforge.feature.viewer.qr.ViewerChip

/** The "360°" chip of the viewer chip row; tapping it opens the sphere viewer. */
@Composable
internal fun SphereChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ViewerChip(Icons.Filled.ViewInAr, stringResource(R.string.viewer_sphere_chip), onClick, modifier.testTag("viewerSphereChip"))
}

/** Minimal transport of a 360 video: play/pause and a seek bar. */
internal data class SpherePlayback(
    val isPlaying: Boolean,
    val positionMillis: Long,
    val durationMillis: Long,
    val onPlayPause: () -> Unit,
    val onSeek: (Long) -> Unit,
)

internal enum class SphereLoad { Loading, Ready, Failed }

/**
 * Full-screen frame of the sphere viewer: the picture surface ([surface], a GL view in the app and a
 * placeholder in the driver previews) with a close button, a reset button and, when the phone has the
 * sensor, the motion-control toggle on top. Stateless: [SphereViewerRoute] owns the camera.
 */
@Composable
internal fun SphereViewerScreen(
    load: SphereLoad,
    gyroAvailable: Boolean,
    gyroEnabled: Boolean,
    onGyroChange: (Boolean) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    playback: SpherePlayback? = null,
    surface: @Composable BoxScope.() -> Unit,
) {
    val description = stringResource(if (playback != null) R.string.viewer_sphere_description_video else R.string.viewer_sphere_description)
    Box(modifier.fillMaxSize().background(Color.Black).semantics { contentDescription = description }) {
        surface()
        when (load) {
            SphereLoad.Loading -> SphereMessage(Modifier.align(Alignment.Center)) {
                GalleryLoadingIndicator(color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(stringResource(if (playback != null) R.string.viewer_sphere_loading_video else R.string.viewer_sphere_loading), style = MaterialTheme.typography.bodyMedium)
            }
            SphereLoad.Failed -> SphereMessage(Modifier.align(Alignment.Center)) {
                Text(stringResource(if (playback != null) R.string.viewer_sphere_error_video else R.string.viewer_sphere_error), style = MaterialTheme.typography.bodyMedium)
            }
            SphereLoad.Ready -> Unit
        }
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = onClose, Modifier.testTag("sphereClose")) {
                Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.viewer_sphere_close))
            }
            Box(Modifier.weight(1f))
            if (gyroAvailable) {
                FilledTonalIconToggleButton(
                    checked = gyroEnabled,
                    onCheckedChange = onGyroChange,
                    modifier = Modifier.testTag("sphereGyro"),
                ) {
                    Icon(Icons.Filled.Sensors, contentDescription = stringResource(R.string.viewer_sphere_gyro))
                }
            }
            FilledTonalIconButton(onClick = onReset, Modifier.testTag("sphereReset")) {
                Icon(Icons.Filled.CenterFocusStrong, contentDescription = stringResource(R.string.viewer_sphere_reset))
            }
        }
        if (playback != null) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = playback.onPlayPause, Modifier.testTag("spherePlayPause")) {
                        Icon(
                            if (playback.isPlaying) GalleryIcons.Pause else GalleryIcons.Play,
                            contentDescription = stringResource(if (playback.isPlaying) R.string.viewer_pause else R.string.viewer_play),
                        )
                    }
                    val duration = playback.durationMillis.coerceAtLeast(1L).toFloat()
                    Slider(
                        value = playback.positionMillis.coerceIn(0L, playback.durationMillis.coerceAtLeast(1L)).toFloat(),
                        onValueChange = { playback.onSeek(it.toLong()) },
                        valueRange = 0f..duration,
                        modifier = Modifier.weight(1f).testTag("sphereSeek"),
                    )
                }
            }
        }
    }
}

@Composable
private fun SphereMessage(modifier: Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.padding(24.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}
