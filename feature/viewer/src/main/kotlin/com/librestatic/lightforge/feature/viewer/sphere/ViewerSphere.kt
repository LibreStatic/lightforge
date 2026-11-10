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
import com.librestatic.lightforge.core.mediastore.PhotoSphereInfo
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

/** State of the sphere entry for the photo on screen: whether the chip shows and whether the sphere is open. */
@Stable
internal class ViewerSphere(
    val source: ViewerSphereSource?,
    val uri: Uri?,
    val info: PhotoSphereInfo?,
) {
    var open by mutableStateOf(false)

    /** True once the header scan found a GPano equirectangular description. */
    val available: Boolean get() = source != null && uri != null && info != null
    val coverage: SphereCoverage get() = info?.coverage ?: SphereCoverage.Full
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
    var probed by remember(media.viewerId, source) { mutableStateOf<Pair<Uri, PhotoSphereInfo?>?>(null) }
    LaunchedEffect(media.viewerId, source, ready) {
        if (source == null || !ready || media.kind != MediaKind.Image) return@LaunchedEffect
        val uri = source.uriOf(media) ?: return@LaunchedEffect
        probed = try {
            withContext(Dispatchers.IO) {
                uri to context.contentResolver.openInputStream(uri)?.use(PhotoSphereProbe::probe)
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
            coverage = sphere.coverage,
            gyroEnabled = source.gyroEnabled,
            onGyroChange = source.onGyroChange,
            onClose = { sphere.open = false },
        )
    }
}
