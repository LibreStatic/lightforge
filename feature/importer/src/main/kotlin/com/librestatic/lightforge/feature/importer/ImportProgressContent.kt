package com.librestatic.lightforge.feature.importer

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar

/**
 * Progress of a running import and its outcome. Cancel (running) and Done (finished) live in the
 * top bar; resume and retry sit inside the state that explains why they are offered.
 */
@Composable
fun ImportProgressContent(
    state: ImportProgressUiState,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val running = state is ImportProgressUiState.Running
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GalleryTopAppBar(
                title = stringResource(
                    when {
                        running -> R.string.importer_progress_title
                        (state as ImportProgressUiState.Finished).result is ImportResult.Completed ->
                            R.string.importer_complete_title
                        else -> R.string.importer_stopped_title
                    },
                ),
                subtitle = state.deviceLabel,
                actions = {
                    if (running) {
                        TextButton(onClick = onCancel, modifier = Modifier.testTag("importer-cancel")) {
                            Text(stringResource(R.string.importer_cancel))
                        }
                    } else {
                        TextButton(onClick = onDone, modifier = Modifier.testTag("importer-done")) {
                            Text(stringResource(R.string.importer_done))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state) {
                is ImportProgressUiState.Running -> RunningBody(state.progress)
                is ImportProgressUiState.Finished -> when (val result = state.result) {
                    is ImportResult.Completed -> CompletedBody(result, onRetry)
                    is ImportResult.SourceLost -> GalleryErrorState(
                        title = stringResource(R.string.importer_lost_title),
                        body = pluralStringResource(
                            R.plurals.importer_lost_body, result.remaining, result.imported, result.remaining,
                        ),
                        modifier = Modifier.fillMaxSize(),
                        retryLabel = stringResource(R.string.importer_resume),
                        onRetry = onRetry,
                    )
                    is ImportResult.NotEnoughSpace -> {
                        val context = LocalContext.current
                        GalleryErrorState(
                            title = stringResource(R.string.importer_space_title),
                            body = stringResource(
                                R.string.importer_space_body,
                                result.itemName,
                                Formatter.formatFileSize(context, result.required),
                                Formatter.formatFileSize(context, result.available),
                            ),
                            modifier = Modifier.fillMaxSize(),
                            retryLabel = stringResource(R.string.importer_space_retry),
                            onRetry = onRetry,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RunningBody(progress: ImportProgress) {
    val context = LocalContext.current
    val fraction = if (progress.totalBytes > 0) {
        (progress.bytesCopied.toFloat() / progress.totalBytes).coerceIn(0f, 1f)
    } else if (progress.total > 0) {
        progress.done.toFloat() / progress.total
    } else 0f
    Column(
        Modifier.fillMaxSize().padding(GallerySpacing.Xxl).testTag("importer-progress"),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md, Alignment.CenterVertically),
    ) {
        Text(
            stringResource(R.string.importer_progress_count, progress.done, progress.total),
            style = MaterialTheme.typography.displaySmall,
        )
        GalleryProgressIndicator(progress = { fraction })
        if (progress.currentName.isNotEmpty()) {
            Text(
                stringResource(R.string.importer_progress_current, progress.currentName),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            stringResource(
                R.string.importer_progress_bytes,
                Formatter.formatFileSize(context, progress.bytesCopied),
                Formatter.formatFileSize(context, progress.totalBytes),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.importer_progress_keep_connected),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CompletedBody(result: ImportResult.Completed, onRetry: () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().testTag("importer-summary-list"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(GallerySpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(GallerySpacing.Lg), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) {
                    Text(
                        pluralStringResource(R.plurals.importer_result_imported, result.imported, result.imported),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (result.deletedFromSource > 0) {
                        Text(
                            pluralStringResource(
                                R.plurals.importer_result_deleted, result.deletedFromSource, result.deletedFromSource,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
        if (result.failed.isNotEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(start = GallerySpacing.Lg, top = GallerySpacing.Sm, bottom = GallerySpacing.Sm, end = GallerySpacing.Sm), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            pluralStringResource(R.plurals.importer_result_failed, result.failed.size, result.failed.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRetry, modifier = Modifier.testTag("importer-retry-failed")) {
                            Text(stringResource(R.string.importer_failed_retry))
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.importer_failed_list_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() },
                )
            }
            items(result.failed) { name ->
                Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
