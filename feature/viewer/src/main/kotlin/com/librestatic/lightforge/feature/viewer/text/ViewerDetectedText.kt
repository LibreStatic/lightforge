package com.librestatic.lightforge.feature.viewer.text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.RecognizedText
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import com.librestatic.lightforge.feature.viewer.textselect.ViewerTextRecognizer
import com.librestatic.lightforge.feature.viewer.textselect.recognitionBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** How long a photo must stay on screen before its text is read, so a quick swipe through the pager costs nothing. */
internal const val TextScanSettleMillis = 400L

/** Fewer letters or digits than this is noise (a logo fragment, a stray mark), not text worth a chip. */
internal const val MinDetectedTextChars = 3

/** Where the viewer gets the text the background index already recognized, provided by the app. */
interface ViewerTextSource {
    /**
     * The raw recognized text stored for [key] (possibly blank once scanned), or null while the photo is not indexed
     * or the stored text was read from another [generationModified] or by an older model.
     */
    fun persisted(key: MediaKey, generationModified: Long): Flow<String?>
}

/** Plain reading order text of [text]: words joined by spaces within a line, lines by newlines. */
internal fun RecognizedText.plainText(): String =
    lines.joinToString("\n") { line -> line.words.joinToString(" ") { it.text } }

/** Trims every line and collapses blank runs; null when [raw] holds less than [MinDetectedTextChars] letters or digits. */
internal fun normalizeDetectedText(raw: String?): String? {
    if (raw == null) return null
    val cleaned = raw.lines().map(String::trim)
        .fold(mutableListOf<String>()) { acc, line ->
            if (line.isNotEmpty() || acc.lastOrNull()?.isNotEmpty() == true) acc.add(line)
            acc
        }
        .joinToString("\n").trim()
    return cleaned.takeIf { text -> text.count(Char::isLetterOrDigit) >= MinDetectedTextChars }
}

/**
 * Stored text wins when it holds something worth showing. A missing or blank result is not trusted (the index
 * reads a downscaled thumbnail and can miss text), so the decoded photo is read instead. Replacement images
 * pass [usePersisted] as false so the original's stored text never describes another displayed frame.
 */
internal suspend fun resolveDetectedText(
    stored: String?,
    usePersisted: Boolean = true,
    scan: suspend () -> String?,
): String? = if (usePersisted) normalizeDetectedText(stored) ?: normalizeDetectedText(scan()) else normalizeDetectedText(scan())

/** Whether the stored text is enough, so the viewer can skip the settle delay and the read. */
internal fun hasUsableStoredText(stored: String?): Boolean = normalizeDetectedText(stored) != null

/**
 * The text of the photo on screen: the indexed text when the background index has it, otherwise a read
 * of the decoded photo once it has settled, kept in memory only. Cancelled when the page changes.
 * Videos, animated photos and a null [source] (the analysis switch is off) have none.
 */
@Composable
internal fun rememberViewerDetectedText(
    media: ViewerMedia,
    photoState: PhotoLoadState?,
    source: ViewerTextSource?,
    recognizer: ViewerTextRecognizer?,
    displaySourceKey: Any? = null,
): String? {
    val ready = photoState as? PhotoLoadState.Ready
    val drawable = ready?.drawable
    val originalStill = displaySourceKey == null
    // Not keyed on the drawable: a sharper decode of the same photo keeps the text, and with it the open panel.
    var text by remember(media.viewerId, media.generationModified, source, displaySourceKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(media.viewerId, media.generationModified, drawable, source, displaySourceKey, recognizer) {
        if (ready?.isAnimated == true) text = null
        if (source == null || ready == null || ready.isAnimated || media.kind != MediaKind.Image) return@LaunchedEffect
        val stored = if (originalStill) media.mediaKey?.let { key ->
            try {
                source.persisted(key, media.generationModified).first()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        if (!hasUsableStoredText(stored)) delay(TextScanSettleMillis)
        val found = try {
            resolveDetectedText(stored, usePersisted = originalStill) {
                recognizer?.invoke(recognitionBitmap(ready.drawable))?.plainText()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        // A read that finds nothing does not take away what an earlier decode of this photo showed.
        text = found ?: text
    }
    return text
}
