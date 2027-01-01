package com.librestatic.lightforge

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import kotlinx.coroutines.delay

private const val EndedMillis = 10_000L

/** What goes on after its screen was left: photo copies and creations. Videos being edited have their own card. */
@Composable
internal fun BackgroundWorkStatus(viewModel: GalleryViewModel) {
    val runs by viewModel.creationRuns.runs.collectAsState()
    val saves by viewModel.pendingEditorSaves.collectAsState()
    var hidden by remember { mutableStateOf(emptySet<Long>()) }
    StoppedWorkStatus(viewModel)
    saves.firstOrNull { it.completedKey == null && it.id !in hidden }?.let { save ->
        BackgroundWorkCard(
            title = R.string.background_work_photo, icon = GalleryIcons.Edit, percent = save.progress.percent, ended = false,
            onOpen = null, onHide = { hidden = hidden + save.id },
        )
    }
    runs.filter { it.inBackground && it.id !in hidden }.forEach { run ->
        androidx.compose.runtime.key(run.id) {
            LaunchedEffect(run.ended) {
                if (!run.ended) return@LaunchedEffect
                if (run.uri != null) viewModel.creationGifExported()
                delay(EndedMillis)
                viewModel.creationRuns.dismiss(run.id)
            }
            BackgroundWorkCard(
                title = run.title(), icon = if (run.kind == CreationKind.MemoryVideo) GalleryIcons.Video else GalleryIcons.Image,
                percent = run.percent, ended = run.ended,
                onOpen = if (run.uri != null) ({ viewModel.openCreation(run) }) else null,
                onHide = { if (run.ended) viewModel.creationRuns.dismiss(run.id) else hidden = hidden + run.id },
            )
        }
    }
}

/** Closes the screen of a creation that is being made again without it, after the app was closed half way. */
@Composable
internal fun LeaveWhenMadeInBackground(viewModel: GalleryViewModel, kind: CreationKind, onLeave: () -> Unit) {
    val runs by viewModel.creationRuns.runs.collectAsState()
    val made = runs.any { it.kind == kind && it.inBackground }
    LaunchedEffect(made) { if (made) onLeave() }
}

@StringRes
private fun CreationRun.title(): Int = when (kind) {
    CreationKind.Gif -> if (uri != null) R.string.background_work_gif_done else R.string.background_work_gif
    CreationKind.Collage -> if (uri != null) R.string.background_work_collage_done else R.string.background_work_collage
    CreationKind.MemoryVideo -> if (uri != null) R.string.background_work_video_done else R.string.background_work_video
}

@Composable
internal fun BackgroundWorkCard(
    @StringRes title: Int,
    icon: ImageVector,
    percent: Int?,
    ended: Boolean,
    onOpen: (() -> Unit)?,
    onHide: () -> Unit,
) {
    val content: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(start = GallerySpacing.Lg, end = GallerySpacing.Sm, top = GallerySpacing.Sm, bottom = GallerySpacing.Md),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GallerySpacing.Md), Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, Modifier.size(24.dp))
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (ended) Text(
                        stringResource(R.string.background_work_open),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (!ended && percent != null) Text(stringResource(R.string.video_export_progress_percent, percent), style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = onHide) {
                    Icon(GalleryIcons.Close, stringResource(R.string.background_work_hide), Modifier.size(18.dp))
                }
            }
            if (!ended) {
                val track = LocalContentColor.current.copy(alpha = 0.2f)
                val bar = Modifier.fillMaxWidth().padding(end = GallerySpacing.Sm)
                if (percent == null) GalleryIndeterminateProgressIndicator(bar, color = LocalContentColor.current, trackColor = track)
                else GalleryProgressIndicator(progress = { percent / 100f }, modifier = bar, color = LocalContentColor.current, trackColor = track)
            }
        }
    }
    val modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().testTag("background-work")
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    val onColor = MaterialTheme.colorScheme.onSurface
    if (onOpen != null) Surface(onOpen, modifier, shape = MaterialTheme.shapes.large, color = color, contentColor = onColor, tonalElevation = 2.dp, content = content)
    else Surface(modifier, shape = MaterialTheme.shapes.large, color = color, contentColor = onColor, tonalElevation = 2.dp, content = content)
}
