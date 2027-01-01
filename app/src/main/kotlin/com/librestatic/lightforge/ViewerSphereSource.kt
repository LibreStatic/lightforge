package com.librestatic.lightforge

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.feature.remotealbums.RemoteMedia
import com.librestatic.lightforge.feature.viewer.sphere.ViewerSphereSource

/**
 * The 360 degree view's access to the photo on screen: the same URI the flat viewer decodes (library items,
 * including private-album ones, and external grants) and the stored motion-control preference.
 */
@Composable
internal fun rememberViewerSphereSource(viewModel: GalleryViewModel, serverAddress: Uri? = null): ViewerSphereSource {
    val gyro = viewModel.gallerySettings.collectAsState().value.playback.sphereGyro
    return remember(viewModel, gyro, serverAddress) {
        ViewerSphereSource(
            uriOf = { media ->
                when (media) {
                    is TimelineMedia -> viewModel.mediaUri(media)
                    is GalleryViewModel.ExternalMedia -> media.uri
                    // The one on screen; null until the file can be read.
                    is RemoteMedia -> serverAddress
                    else -> null
                }
            },
            gyroEnabled = gyro,
            onGyroChange = { enabled ->
                viewModel.updateGallerySettings { it.copy(playback = it.playback.copy(sphereGyro = enabled)) }
            },
        )
    }
}
