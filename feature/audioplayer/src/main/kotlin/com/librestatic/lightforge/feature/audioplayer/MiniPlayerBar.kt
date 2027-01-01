package com.librestatic.lightforge.feature.audioplayer

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** From this width on the bar has room for "previous" next to a readable title. */
private val PreviousFromWidth = 440.dp

/**
 * The audio that is playing, at the bottom of the screens that keep it in sight. The caller leaves it out
 * while [AudioPlayer.state] is null and handles the system bars around it.
 */
@Composable
fun MiniPlayerBar(
    state: AudioPlayerState,
    onTogglePlayback: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the full player; null while there is none, and the bar does not answer to taps then. */
    onOpen: (() -> Unit)? = null,
) {
    Surface(
        modifier.fillMaxWidth().testTag("mini-player"),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        BoxWithConstraints {
            val wide = maxWidth >= PreviousFromWidth
            Column {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f)
                            .then(
                                if (onOpen == null) Modifier.semantics(mergeDescendants = true) {}
                                else Modifier.clickable(onClickLabel = stringResource(R.string.audio_player_open), onClick = onOpen)
                            )
                            .heightIn(min = 64.dp)
                            .padding(start = 16.dp, end = 8.dp)
                            .testTag("mini-player-track"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(state.artwork)
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(state.track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val detail = if (state.status == AudioPlayerStatus.Failed) stringResource(R.string.audio_player_failed) else state.track.subtitle
                            if (!detail.isNullOrBlank()) {
                                Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (wide) Control(GalleryIcons.SkipPrevious, stringResource(R.string.audio_player_previous), "mini-player-previous", onPrevious)
                    // While it opens, the button already says what a tap does: stop it from playing.
                    val playing = state.status == AudioPlayerStatus.Playing || state.status == AudioPlayerStatus.Loading
                    Control(
                        if (playing) GalleryIcons.Pause else GalleryIcons.Play,
                        stringResource(if (playing) R.string.audio_player_pause else R.string.audio_player_play),
                        "mini-player-toggle",
                        onTogglePlayback,
                        enabled = state.status != AudioPlayerStatus.Failed,
                    )
                    Control(GalleryIcons.SkipNext, stringResource(R.string.audio_player_next), "mini-player-next", onNext, enabled = state.queue.hasNext)
                    Control(GalleryIcons.Close, stringResource(R.string.audio_player_close), "mini-player-close", onClose)
                }
                Progress(state)
            }
        }
    }
}

/** The cover of the file, or the icon of music while there is none. */
@Composable
private fun Cover(artwork: ByteArray?) {
    val picture by produceState<ImageBitmap?>(null, artwork) {
        value = artwork?.let { withContext(Dispatchers.Default) { smallCover(it) } }
    }
    when (val cover = picture) {
        null -> Icon(GalleryIcons.Music, null, Modifier.padding(end = 16.dp).size(24.dp))
        else -> Image(
            cover, null,
            Modifier.padding(end = 12.dp).size(40.dp).clip(MaterialTheme.shapes.small),
            contentScale = ContentScale.Crop,
        )
    }
}

/** Covers can be thousands of pixels wide. Null when it is not a picture that Android can read. */
private fun smallCover(artwork: ByteArray): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(artwork, 0, artwork.size, options)
    var sample = 1
    while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= CoverPixels) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    return BitmapFactory.decodeByteArray(artwork, 0, artwork.size, options)?.asImageBitmap()
}

private const val CoverPixels = 160

@Composable
private fun Control(icon: ImageVector, label: String, tag: String, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick, Modifier.testTag(tag), enabled = enabled) { Icon(icon, label) }
}

/** A thin line; the position is not announced again and again, the controls already say what matters. */
@Composable
private fun Progress(state: AudioPlayerState) {
    val line = Modifier.fillMaxWidth().clearAndSetSemantics { }
    val color = MaterialTheme.colorScheme.onSecondaryContainer
    val track = color.copy(alpha = 0.24f)
    val progress = state.progress
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp)) {
        if (state.status == AudioPlayerStatus.Loading) LinearProgressIndicator(line, color = color, trackColor = track)
        else LinearProgressIndicator({ progress ?: 0f }, line, color = color, trackColor = track, drawStopIndicator = {})
    }
}
