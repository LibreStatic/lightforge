package com.librestatic.lightforge.feature.viewer.qr

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import com.librestatic.lightforge.feature.viewer.textselect.recognitionBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** How long a photo must stay on screen before it is scanned, so a quick swipe through the pager costs nothing. */
internal const val QrScanSettleMillis = 400L

/**
 * The codes of the photo on screen: the stored ones when the background index has them, otherwise
 * a scan of the decoded photo once it has settled. Stored results describe the original still only;
 * when [displaySourceKey] identifies a replacement image such as a chosen motion-photo frame, the
 * displayed bitmap is always scanned in memory and rescanned when the key changes. The work is
 * cancelled when the page changes and nothing is stored. Videos, animated photos and a null
 * [source] (the analysis switch is off) have none.
 */
@Composable
internal fun rememberViewerQrCodes(
    media: ViewerMedia,
    photoState: PhotoLoadState?,
    source: ViewerQrSource?,
    displaySourceKey: Any? = null,
): List<QrViewerCode> {
    val ready = photoState as? PhotoLoadState.Ready
    val drawable = ready?.drawable
    val originalStill = displaySourceKey == null
    var codes by remember(media.viewerId, drawable, source, displaySourceKey) { mutableStateOf(emptyList<QrViewerCode>()) }
    LaunchedEffect(media.viewerId, drawable, source, displaySourceKey) {
        if (source == null || ready == null || ready.isAnimated || media.kind != MediaKind.Image) return@LaunchedEffect
        val stored = if (originalStill) media.mediaKey?.let { key ->
            try {
                source.persisted(key).first()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        if (stored == null) delay(QrScanSettleMillis)
        codes = try {
            resolveQrCodes(stored, usePersisted = originalStill) { source.scan(recognitionBitmap(ready.drawable)) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }
    return codes
}
