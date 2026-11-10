package com.librestatic.lightforge.feature.viewer.sphere

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.mediastore.ByteSource
import com.librestatic.lightforge.core.mediastore.StereoLayout
import com.librestatic.lightforge.core.mediastore.SphericalVideoProbe
import java.io.FileInputStream
import java.nio.channels.FileChannel
import com.librestatic.lightforge.core.mediastore.PhotoSphereProbe
import com.librestatic.lightforge.core.mediastore.SphereCoverage
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the app gives the viewer to offer the 360 degree view: how to reach a photo's bytes (the same URI the
 * flat viewer decodes, so private-album items work unchanged) and the stored motion-control preference.
 */
class ViewerSphereSource(
    val uriOf: (ViewerMedia) -> Uri?,
    val gyroEnabled: Boolean,
    val onGyroChange: (Boolean) -> Unit,
)

/** What the sphere viewer shows: the part of the sphere covered, and for a 360 video its stereo packing. */
internal data class SphereTarget(
    val coverage: SphereCoverage,
    val video: Boolean = false,
    val stereo: StereoLayout = StereoLayout.Mono,
)

/** State of the sphere entry for the photo on screen: whether the chip shows and whether the sphere is open. */
@Stable
internal class ViewerSphere(
    val source: ViewerSphereSource?,
    val uri: Uri?,
    val target: SphereTarget?,
) {
    var open by mutableStateOf(false)

    /** True once the header scan found a GPano equirectangular description. */
    val available: Boolean get() = source != null && uri != null && target != null
}

/**
 * Looks for the GPano description of the photo on screen once its flat view is ready (a header scan of at
 * most [PhotoSphereProbe.HeaderBytes]; nothing is stored). Videos, a null [source] and unreadable files have none.
 */
@Composable
internal fun rememberViewerSphere(
    media: ViewerMedia,
    photoState: PhotoLoadState?,
    source: ViewerSphereSource?,
): ViewerSphere {
    val context = LocalContext.current
    val ready = photoState is PhotoLoadState.Ready
    var probed by remember(media.viewerId, source) { mutableStateOf<Pair<Uri, SphereTarget?>?>(null) }
    LaunchedEffect(media.viewerId, source, ready) {
        val isVideo = media.kind == MediaKind.Video
        if (source == null || (!isVideo && !ready)) return@LaunchedEffect
        val uri = source.uriOf(media) ?: return@LaunchedEffect
        probed = try {
            withContext(Dispatchers.IO) {
                uri to if (isVideo) probeVideo(context, uri) else {
                    context.contentResolver.openInputStream(uri)?.use(PhotoSphereProbe::probe)?.let { SphereTarget(it.coverage) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    val result = probed
    val sphere = remember(media.viewerId, source, result) { ViewerSphere(source, result?.first, result?.second) }
    return sphere
}

/** The open sphere viewer, drawn over the whole viewer; nothing when closed. */
@Composable
internal fun ViewerSphereHost(sphere: ViewerSphere) {
    val uri = sphere.uri
    val source = sphere.source
    if (sphere.open && sphere.available && uri != null && source != null) {
        SphereViewerRoute(
            uri = uri,
            target = sphere.target ?: return,
            gyroEnabled = source.gyroEnabled,
            onGyroChange = source.onGyroChange,
            onClose = { sphere.open = false },
        )
    }
}

private fun probeVideo(context: android.content.Context, uri: Uri): SphereTarget? {
    val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
    return pfd.use {
        FileInputStream(it.fileDescriptor).use { stream ->
            val channel: FileChannel = stream.channel
            val source = object : ByteSource {
                override val size: Long get() = channel.size()
                override fun read(offset: Long, length: Int): ByteArray {
                    val buffer = java.nio.ByteBuffer.allocate(length)
                    var position = offset
                    while (buffer.hasRemaining()) {
                        val n = channel.read(buffer, position)
                        if (n <= 0) break
                        position += n
                    }
                    return buffer.array().copyOf(buffer.position())
                }
            }
            SphericalVideoProbe.probe(source)?.let { SphereTarget(it.coverage, video = true, stereo = it.stereo) }
        }
    }
}
