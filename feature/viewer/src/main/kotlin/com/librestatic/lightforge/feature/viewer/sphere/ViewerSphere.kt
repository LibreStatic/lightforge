package com.librestatic.lightforge.feature.viewer.sphere

import android.media.MediaDataSource
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import com.librestatic.lightforge.feature.viewer.ownVideo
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

/**
 * State of the sphere entry for the photo on screen: whether the chip shows and whether the sphere is open.
 * One instance lives as long as its photo: a new [source] (the motion-control switch makes one) or a new
 * header scan updates it in place, so an open sphere stays open.
 */
@Stable
internal class ViewerSphere {
    var source by mutableStateOf<ViewerSphereSource?>(null)
        internal set
    var uri by mutableStateOf<Uri?>(null)
        private set
    var target by mutableStateOf<SphereTarget?>(null)
        private set
    var open by mutableStateOf(false)

    fun found(uri: Uri?, target: SphereTarget?) {
        this.uri = uri
        this.target = target
    }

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
    val sphere = remember(media.viewerId) { ViewerSphere() }
    SideEffect { sphere.source = source }
    // A video of a server has no address until it is ready.
    LaunchedEffect(sphere, source?.uriOf(media), ready) {
        val isVideo = media.kind == MediaKind.Video
        if (source == null || (!isVideo && !ready)) return@LaunchedEffect
        val uri = source.uriOf(media) ?: return@LaunchedEffect
        val probed = try {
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
        sphere.found(probed?.first, probed?.second)
    }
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
    context.ownVideo(uri)?.let { own ->
        return try {
            SphericalVideoProbe.probe(own.asByteSource())?.let { SphereTarget(it.coverage, video = true, stereo = it.stereo) }
        } finally {
            own.close()
        }
    }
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

private fun MediaDataSource.asByteSource(): ByteSource {
    val source = this
    return object : ByteSource {
        override val size: Long get() = source.size

        override fun read(offset: Long, length: Int): ByteArray {
            val bytes = ByteArray(length)
            var filled = 0
            while (filled < length) {
                val read = source.readAt(offset + filled, bytes, filled, length - filled)
                if (read <= 0) break
                filled += read
            }
            return bytes.copyOf(filled)
        }
    }
}
