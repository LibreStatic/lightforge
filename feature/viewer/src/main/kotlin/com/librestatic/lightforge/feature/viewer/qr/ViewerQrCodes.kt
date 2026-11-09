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
 * a scan of the decoded photo once it has settled. The work is cancelled when the page changes and
 * nothing is stored. Videos, animated photos and a null [source] (the analysis switch is off) have none.
 */
@Composable
internal fun rememberViewerQrCodes(
    media: ViewerMedia,
    photoState: PhotoLoadState?,
    source: ViewerQrSource?,
): List<QrViewerCode> {
    val ready = photoState as? PhotoLoadState.Ready
    val drawable = ready?.drawable
    var codes by remember(media.viewerId, drawable, source) { mutableStateOf(emptyList<QrViewerCode>()) }
    LaunchedEffect(media.viewerId, drawable, source) {
        if (source == null || ready == null || ready.isAnimated || media.kind != MediaKind.Image) return@LaunchedEffect
        media.mediaKey?.let { key ->
            val stored = try {
                source.persisted(key).first()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            if (stored.isNotEmpty()) {
                codes = stored
                return@LaunchedEffect
            }
        }
        delay(QrScanSettleMillis)
        codes = try {
            source.scan(recognitionBitmap(ready.drawable))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }
    return codes
}
