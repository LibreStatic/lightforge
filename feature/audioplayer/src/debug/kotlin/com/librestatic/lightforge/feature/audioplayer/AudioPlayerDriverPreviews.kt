package com.librestatic.lightforge.feature.audioplayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

// Debug-only, zero-argument entry points for tools/compose-driver: fake states in the real MiniPlayerBar.

private val folder = listOf(
    AudioTrack("1", "content://fake/1", "Morning walk", "Voice Recorder", 95_000),
    AudioTrack("2", "content://fake/2", "A long title that does not fit in the bar on any phone at all", "An artist with a long name", 254_000),
    AudioTrack("3", "content://fake/3", "PTT-20261230-WA0001.opus", null, 12_000),
)

/** A working bar: the buttons move through a queue of three files. */
@Composable
fun MiniPlayerPreview() {
    var state by remember { mutableStateOf<AudioPlayerState?>(AudioPlayerState(AudioQueue(folder, 0), AudioPlayerStatus.Playing, 38_000)) }
    Frame {
        state?.let { now ->
            Bar(
                now,
                onToggle = { state = now.copy(status = if (now.status == AudioPlayerStatus.Playing) AudioPlayerStatus.Paused else AudioPlayerStatus.Playing) },
                onPrevious = { state = AudioPlayerState(now.queue.previous(now.positionMillis), now.status) },
                onNext = { now.queue.next()?.let { state = AudioPlayerState(it, now.status) } },
                onClose = { state = null },
            )
        }
    }
}

/** Every look of the bar at once. */
@Composable
fun MiniPlayerStatesPreview() = Frame {
    Bar(AudioPlayerState(AudioQueue(folder, 0), AudioPlayerStatus.Loading))
    Bar(AudioPlayerState(AudioQueue(folder, 1), AudioPlayerStatus.Playing, 120_000))
    Bar(AudioPlayerState(AudioQueue(folder, 1), AudioPlayerStatus.Paused, 200_000))
    Bar(AudioPlayerState(AudioQueue(folder, 2), AudioPlayerStatus.Ended, 12_000))
    Bar(AudioPlayerState(AudioQueue(folder, 0), AudioPlayerStatus.Failed))
}

@Composable
private fun Bar(
    state: AudioPlayerState,
    onToggle: () -> Unit = {},
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onClose: () -> Unit = {},
) = MiniPlayerBar(state, onToggle, onPrevious, onNext, onClose, onOpen = {})

@Composable
private fun Frame(content: @Composable () -> Unit) = LightforgeTheme {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}
