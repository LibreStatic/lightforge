package com.librestatic.lightforge.feature.importer

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySpacing

/**
 * A running import and how it ended. The count is always over the whole import, also after it was resumed.
 *
 * @param reachable whether a device that was disconnected is back, so the import can go on.
 * @param notifies whether a notification will tell the end.
 */
@Composable
fun ImportProgressContent(
    state: ImportProgressUiState,
    imported: ImportedThumbnailLoader,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    onRetry: () -> Unit,
    onViewPhotos: () -> Unit,
    modifier: Modifier = Modifier,
    onLeave: () -> Unit = onDone,
    reachable: Boolean = true,
    notifies: Boolean = true,
) {
    val cancel: @Composable (() -> Unit) -> Unit = { onClick ->
        TextButton(onClick, Modifier.testTag("importer-cancel")) { Text(stringResource(R.string.importer_cancel)) }
    }
    when (state) {
        is ImportProgressUiState.Running -> ImportPage(
            stringResource(R.string.importer_progress_title), onLeave, "importer-progress", modifier,
            actions = { cancel(onCancel) },
        ) { running(state, imported, notifies) }
        is ImportProgressUiState.Finished -> when (val result = state.result) {
            is ImportResult.Completed -> {
                val failed = state.run.total - state.copied
                ImportPage(
                    stringResource(R.string.importer_finished_title), null, "importer-finished", modifier,
                    actions = {
                        TextButton(onDone, Modifier.testTag("importer-done")) { Text(stringResource(R.string.importer_done)) }
                    },
                    action = when {
                        failed > 0 -> ImportPageAction(
                            pluralStringResource(R.plurals.importer_retry_missing, failed, failed),
                            GalleryIcons.Refresh, tag = "importer-retry-failed", onClick = onRetry,
                        )
                        state.run.recent.isNotEmpty() -> ImportPageAction(
                            stringResource(R.string.importer_view), GalleryIcons.PhotoLibrary, tag = "importer-view", onClick = onViewPhotos,
                        )
                        else -> null
                    },
                ) { completed(state, result, failed, imported, onViewPhotos) }
            }
            is ImportResult.SourceLost -> ImportPage(
                stringResource(R.string.importer_stopped_title), null, "importer-lost", modifier,
                actions = { cancel(onDone) },
                action = ImportPageAction(
                    stringResource(R.string.importer_resume), GalleryIcons.Play.takeIf { reachable },
                    enabled = reachable, tag = "importer-resume", onClick = onRetry,
                ),
            ) {
                // On a short screen the note is below the edge, so the hero is what says that the device is back.
                stopped(
                    state,
                    stringResId = if (reachable) R.string.importer_reconnected_title else R.string.importer_lost_title,
                    imported,
                    icon = if (reachable) GalleryIcons.Usb else GalleryIcons.UsbOff,
                ) {
                    ImportHeroText(stringResource(if (reachable) R.string.importer_reconnected_body else R.string.importer_kept))
                }
                if (!reachable) item {
                    ImportNote(
                        stringResource(R.string.importer_reconnect_title),
                        stringResource(R.string.importer_reconnect_body),
                        GalleryIcons.Usb,
                    )
                }
            }
            is ImportResult.NotEnoughSpace -> ImportPage(
                stringResource(R.string.importer_stopped_title), null, "importer-space", modifier,
                actions = { cancel(onDone) },
                action = ImportPageAction(
                    stringResource(R.string.importer_space_retry), GalleryIcons.Refresh, tag = "importer-space-retry", onClick = onRetry,
                ),
            ) {
                val needed = maxOf(result.required, result.remainingBytes)
                stopped(state, stringResId = R.string.importer_space_title, imported) {
                    ImportHeroText(stringResource(R.string.importer_space_need, fileSize(needed)))
                }
                item {
                    ImportNote(
                        stringResource(R.string.importer_space_tip_title),
                        stringResource(
                            R.string.importer_space_tip, fileSize(result.available), fileSize((needed - result.available).coerceAtLeast(0)),
                        ),
                        GalleryIcons.Storage,
                    )
                }
            }
        }
    }
}

@Composable
private fun fileSize(bytes: Long): String = Formatter.formatFileSize(LocalContext.current, bytes)

private fun LazyListScope.fromTo(run: ImportRun) = item {
    Text(
        "${run.deviceLabel} › ${run.destination}",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun LazyListScope.running(state: ImportProgressUiState.Running, imported: ImportedThumbnailLoader, notifies: Boolean) {
    val progress = state.progress
    fromTo(state.run)
    item(key = "count") {
        ImportHero(stringResource(R.string.importer_hero_running)) {
            ImportHeroNumber(state.copied, state.run.total)
            ImportHeroText(stringResource(R.string.importer_checked), strong = true)
            val fraction = runFraction(state)
            GalleryProgressIndicator(
                { fraction },
                Modifier.padding(vertical = GallerySpacing.Sm),
                color = LocalContentColor.current,
                trackColor = LocalContentColor.current.copy(alpha = 0.24f),
            )
            timeLeft(state.millisLeft)?.let { ImportHeroText(it) }
        }
    }
    val current = state.current
    if (current != null) {
        item(key = "now-title") { ImportHeading(stringResource(R.string.importer_now_title)) }
        item(key = "now") {
            Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(104.dp).clip(GalleryShapes.Card).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    // Not every camera offers a small picture; that does not mean the file is damaged.
                    ImportPicture(current.picture, current.isVideo, failed = false)
                }
                Surface(
                    Modifier.weight(1f),
                    GalleryShapes.Card,
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(Modifier.padding(GallerySpacing.Lg), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) {
                        val number = (state.run.before + progress.done + 1).coerceAtMost(state.run.total)
                        Text(
                            stringResource(
                                if (current.isVideo) R.string.importer_item_video else R.string.importer_item_photo, number, state.run.total,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            current.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Text(
                            stringResource(R.string.importer_progress_bytes, fileSize(progress.bytesCopied), fileSize(progress.totalBytes)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    if (state.run.recent.isNotEmpty() && state.copied > 0) {
        item(key = "recent-title") { ImportHeading(stringResource(R.string.importer_recent_title)) }
        item(key = "recent") { ImportedPictures(state.run.recent.take(4), 4, imported, checked = true) }
    }
    item(key = "phone") {
        ImportNote(
            stringResource(R.string.importer_use_phone_title),
            stringResource(if (notifies) R.string.importer_use_phone_notify else R.string.importer_use_phone_body),
            if (notifies) GalleryIcons.Notifications else GalleryIcons.Info,
        )
    }
    item(key = "keep") {
        Text(
            stringResource(R.string.importer_progress_keep_connected),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** How much of the whole import is done; by size inside this run, so a long video moves the bar too. */
internal fun runFraction(state: ImportProgressUiState.Running): Float {
    val total = state.run.total.coerceAtLeast(1)
    val before = state.run.before.toFloat() / total
    val progress = state.progress
    val now = when {
        progress.totalBytes > 0 -> progress.bytesCopied.toFloat() / progress.totalBytes
        progress.total > 0 -> progress.done.toFloat() / progress.total
        else -> 0f
    }
    return (before + (1f - before) * now.coerceIn(0f, 1f)).coerceIn(0f, 1f)
}

@Composable
private fun timeLeft(millis: Long?): String? {
    if (millis == null) return null
    if (millis < 60_000) return stringResource(R.string.importer_left_moment)
    val minutes = ((millis + 59_999) / 60_000).toInt()
    return pluralStringResource(R.plurals.importer_left_minutes, minutes, minutes)
}

private fun LazyListScope.stopped(
    state: ImportProgressUiState.Finished,
    stringResId: Int,
    imported: ImportedThumbnailLoader,
    icon: ImageVector = GalleryIcons.Storage,
    detail: @Composable () -> Unit,
) {
    fromTo(state.run)
    item {
        val left = state.run.total - state.copied
        ImportHero(
            stringResource(stringResId),
            ImportTone.Attention,
            listOf(icon),
        ) {
            ImportHeroNumber(state.copied, state.run.total)
            ImportHeroText(stringResource(R.string.importer_already_checked), strong = true)
            ImportHeroText(pluralStringResource(R.plurals.importer_remaining, left, left), strong = true)
            detail()
        }
    }
    if (state.run.recent.isNotEmpty() && state.copied > 0) {
        item { ImportHeading(stringResource(R.string.importer_arrived_title)) }
        item { ImportedPictures(state.run.recent.take(3), 3, imported, checked = true) }
    }
}

private fun LazyListScope.completed(
    state: ImportProgressUiState.Finished,
    result: ImportResult.Completed,
    failed: Int,
    imported: ImportedThumbnailLoader,
    onViewPhotos: () -> Unit,
) {
    val run = state.run
    item {
        ImportHero(
            if (failed == 0) pluralStringResource(R.plurals.importer_result_imported, state.copied, state.copied)
            else stringResource(R.string.importer_partial, state.copied, run.total),
            if (failed == 0) ImportTone.Done else ImportTone.Attention,
            listOf(if (failed == 0) GalleryIcons.Check else GalleryIcons.Warning),
        ) {
            if (state.copied > 0) ImportHeroText(stringResource(R.string.importer_checked_phone), strong = true)
            if (failed > 0) ImportHeroText(pluralStringResource(R.plurals.importer_not_imported, failed, failed))
            else if (run.before > 0) ImportHeroText(stringResource(R.string.importer_resumed, run.before, state.copied - run.before))
            if (result.deletedFromSource > 0) {
                ImportHeroText(pluralStringResource(R.plurals.importer_result_deleted, result.deletedFromSource, result.deletedFromSource))
            }
            ImportHeroText(stringResource(R.string.importer_folder_is, run.destination))
        }
    }
    if (run.recent.isNotEmpty() && state.copied > 0) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ImportHeading(stringResource(R.string.importer_photos_title), Modifier.weight(1f))
                if (failed > 0) {
                    TextButton(onViewPhotos, Modifier.testTag("importer-view")) { Text(stringResource(R.string.importer_view_short)) }
                }
            }
        }
        item { ImportedPictures(run.recent.take(6), 3, imported) }
    }
    if (failed == 0) {
        item {
            ImportNote(
                stringResource(R.string.importer_ready_title), stringResource(R.string.importer_ready_body, run.destination), GalleryIcons.Folder,
            )
        }
    } else {
        item {
            ImportNote(
                pluralStringResource(R.plurals.importer_unread, failed, failed),
                stringResource(R.string.importer_failed_list_hint),
                GalleryIcons.Info,
                ImportTone.Attention,
            )
        }
        items(result.failed) { name ->
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
        }
    }
}
