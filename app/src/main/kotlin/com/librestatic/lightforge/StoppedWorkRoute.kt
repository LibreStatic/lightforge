package com.librestatic.lightforge

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing

/** What could not be made for a real reason and waits for the person, one at a time. Hiding it only lasts this session. */
@Composable
internal fun StoppedWorkStatus(viewModel: GalleryViewModel) {
    val stopped by viewModel.pendingWork.stopped.collectAsState()
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    val work = stopped.firstOrNull { it.key !in hidden } ?: return
    StoppedWorkCard(
        work = work,
        onRetry = { viewModel.retryStoppedWork(work) },
        onDiscard = { viewModel.discardStoppedWork(work) },
        onHide = { hidden = hidden + work.key },
    )
}

@Composable
internal fun StoppedWorkCard(work: StoppedWork, onRetry: () -> Unit, onDiscard: () -> Unit, onHide: () -> Unit) {
    var confirming by remember(work.key) { mutableStateOf(false) }
    Surface(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().testTag("stopped-work"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 2.dp,
    ) {
        Column(Modifier.padding(start = GallerySpacing.Lg, end = GallerySpacing.Sm, top = GallerySpacing.Sm, bottom = GallerySpacing.Xs)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GallerySpacing.Md), Alignment.Top) {
                Icon(work.kind.icon(), contentDescription = null, Modifier.padding(top = GallerySpacing.Md).size(24.dp))
                Column(
                    Modifier.weight(1f).padding(top = GallerySpacing.Md).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
                ) {
                    Text(stringResource(work.kind.failedTitle()), style = MaterialTheme.typography.titleSmall)
                    Text(workFailureText(LocalContext.current, work), style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = onHide) {
                    Icon(GalleryIcons.Close, stringResource(R.string.background_work_hide), Modifier.size(18.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.End) {
                TextButton(onClick = { confirming = true }) { Text(stringResource(R.string.pending_work_discard)) }
                TextButton(onClick = onRetry) { Text(stringResource(R.string.pending_work_retry)) }
            }
        }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(R.string.pending_work_discard_title)) },
        text = { Text(stringResource(R.string.pending_work_discard_text)) },
        confirmButton = {
            TextButton(onClick = { confirming = false; onDiscard() }) { Text(stringResource(R.string.pending_work_discard)) }
        },
        dismissButton = {
            TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.pending_work_keep)) }
        },
    )
}

private fun PendingWorkKind.icon() = when (this) {
    PendingWorkKind.Photo -> GalleryIcons.Edit
    PendingWorkKind.Video, PendingWorkKind.MemoryVideo -> GalleryIcons.Video
    PendingWorkKind.Gif, PendingWorkKind.Collage -> GalleryIcons.Image
}

@StringRes
private fun PendingWorkKind.failedTitle(): Int = when (this) {
    PendingWorkKind.Photo -> R.string.pending_work_photo_title
    PendingWorkKind.Video -> R.string.pending_work_video_title
    PendingWorkKind.Gif -> R.string.pending_work_gif_title
    PendingWorkKind.Collage -> R.string.pending_work_collage_title
    PendingWorkKind.MemoryVideo -> R.string.pending_work_memory_title
}
