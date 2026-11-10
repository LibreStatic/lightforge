package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.feature.viewer.shared.AbLoopActions
import com.librestatic.lightforge.feature.viewer.shared.AbLoopChip
import com.librestatic.lightforge.feature.viewer.shared.PlaybackSpeedChip
import com.librestatic.lightforge.feature.viewer.shared.PlaybackSpeedSheet

// Debug-only, zero-argument entry points for tools/compose-driver: the real speed sheet and seek
// bar fed with a fake A-B loop. The sheet buttons edit the fake state with the controller's rules.

private val PreviewLoop = AbLoop(startMillis = 12_300, endMillis = 41_800)

/** The speed sheet with an A-B loop set; the buttons work against a fake playhead at 0:25.0. */
@OptIn(ExperimentalMaterial3Api::class)
@Preview
@Composable
fun ViewerAbLoopSheetPreview() = LightforgeTheme {
    var loop by remember { mutableStateOf(PreviewLoop) }
    val actions = remember {
        AbLoopActions(
            onSetA = { loop = loop.withStartAt(25_000, 90_000) },
            onSetB = { loop = loop.withEndAt(25_000, 90_000) },
            onNudgeA = { loop = loop.nudgeStart(it) },
            onNudgeB = { loop = loop.nudgeEnd(it, 90_000) },
            onClear = { loop = AbLoop.None },
        )
    }
    PlaybackSpeedSheet(current = 1f, onSelect = {}, onDismiss = {}, abLoop = loop, abLoopActions = actions)
}

/** The same sheet with nothing set yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Preview
@Composable
fun ViewerAbLoopEmptySheetPreview() = LightforgeTheme {
    val actions = remember { AbLoopActions({}, {}, {}, {}, {}) }
    PlaybackSpeedSheet(current = 1f, onSelect = {}, onDismiss = {}, abLoop = AbLoop.None, abLoopActions = actions)
}

/** The legacy seek bar with the A and B markers and the chips that show while the loop runs. */
@Preview
@Composable
fun ViewerAbLoopSeekBarPreview() = LightforgeTheme {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxWidth().padding(bottom = 32.dp)) {
            VideoScrubberRow(
                positionMillis = 20_000,
                durationMillis = 90_000,
                showSeekBar = true,
                abLoop = PreviewLoop,
                onScrub = {},
                onScrubFinished = {},
                muteButton = {
                    AbLoopChip(onClick = {})
                    PlaybackSpeedChip(speed = 1.5f, onClick = {})
                },
            )
        }
    }
}

/** The default frame filmstrip scrubber with the loop's brackets and shaded span. */
@Preview
@Composable
fun ViewerAbLoopFilmstripPreview() = LightforgeTheme {
    val frames = remember {
        List(8) { index ->
            android.graphics.Bitmap.createBitmap(48, 64, android.graphics.Bitmap.Config.ARGB_8888)
                .also { it.eraseColor(android.graphics.Color.rgb(40 + index * 20, 60 + index * 15, 90)) }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.BottomCenter) {
        VideoFrameScrubber(
            config = VideoFilmstripConfig(
                uri = android.net.Uri.parse("content://preview/video"),
                durationMillis = 90_000,
                positionMillis = 20_000,
                framesState = VideoFramesState.Ready(frames),
                onScrubStart = {},
                onScrub = {},
                onScrubFinished = {},
                onClose = {},
                abLoop = PreviewLoop,
            ),
            modifier = Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 16.dp),
        )
    }
}
