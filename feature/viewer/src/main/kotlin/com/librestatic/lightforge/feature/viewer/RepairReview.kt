package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// A wrong reference can produce gray blocks without raising any playback error.
// A monochrome scene can be genuine, so this is only a warning.
internal fun suspiciousFrame(frame: Bitmap): Boolean {
    // Some Android codecs fill most of a broken frame with green, leaving a thin strip of noise.
    val colors = IntArray(4096)
    var gray = 0
    var low = 255
    var high = 0
    for (i in 0 until 16) for (j in 0 until 16) {
        val pixel = frame.getPixel(i * frame.width / 16, j * frame.height / 16)
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        val bucket = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
        if (++colors[bucket] >= 205) return true
        if (maxOf(r, g, b) - minOf(r, g, b) <= 6) gray++
        val brightness = (r + 2 * g + b) / 4
        low = minOf(low, brightness)
        high = maxOf(high, brightness)
    }
    return gray >= 192 || high - low < 10
}

internal suspend fun reviewFrames(source: Mp4Repair.Source) = withContext(Dispatchers.IO) {
    val frames = mutableListOf<Bitmap>()
    try {
        MediaMetadataRetriever().use { reader ->
            reader.setDataSource(RepairPlayback(source, null).open())
            val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            if (duration > 0) for (percent in listOf(10, 50, 90)) {
                ensureActive()
                reader.getScaledFrameAtTime(
                    duration * 10L * percent, MediaMetadataRetriever.OPTION_CLOSEST, 320, 180,
                )?.let { frames.add(it) }
            }
        }
    } catch (e: Exception) {
        ensureActive()
        android.util.Log.w("VideoRepair", "Cannot check all frames", e)
    }
    frames.toList()
}

@Composable
internal fun RepairReview(source: Mp4Repair.Source, dismiss: () -> Unit, change: () -> Unit, save: () -> Unit) {
    val frames by produceState<List<Bitmap>?>(null, source) { value = reviewFrames(source) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.repair_check)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val pictures = frames
                if (pictures == null) CircularProgressIndicator()
                else {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        pictures.forEach { Image(it.asImageBitmap(), null, Modifier.weight(1f).heightIn(max = 120.dp)) }
                    }
                    if (pictures.size < 3) Text(stringResource(R.string.repair_unchecked))
                    if (remember(pictures) { pictures.any(::suspiciousFrame) }) {
                        Text(stringResource(R.string.repair_warning), style = MaterialTheme.typography.titleSmall)
                    }
                }
                Text(stringResource(R.string.repair_check_hint))
                TextButton(change) { Text(stringResource(R.string.repair_change)) }
            }
        },
        confirmButton = {
            if (frames != null) Button(save) { Text(stringResource(R.string.repair_save)) }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
