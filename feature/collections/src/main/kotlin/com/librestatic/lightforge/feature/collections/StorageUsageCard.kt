package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Fill of a segment: Material roles only, so every theme (light, dark, dynamic) supplies the pair. */
@Composable
private fun StorageKind.color(): Color = when (this) {
    StorageKind.Photos -> MaterialTheme.colorScheme.primary
    StorageKind.Videos -> MaterialTheme.colorScheme.tertiary
    StorageKind.Screenshots -> MaterialTheme.colorScheme.secondary
    StorageKind.Raw -> MaterialTheme.colorScheme.onPrimaryContainer
    StorageKind.Documents -> MaterialTheme.colorScheme.outline
    StorageKind.Trash -> MaterialTheme.colorScheme.error
}

private fun ltr(text: String) = "\u2066$text\u2069"

@Composable
private fun StorageKind.label(): String = stringResource(
    when (this) {
        StorageKind.Photos -> R.string.cleanup_storage_photos
        StorageKind.Videos -> R.string.cleanup_storage_videos
        StorageKind.Screenshots -> R.string.cleanup_storage_screenshots
        StorageKind.Raw -> R.string.cleanup_storage_raw
        StorageKind.Documents -> R.string.cleanup_storage_documents
        StorageKind.Trash -> R.string.cleanup_storage_trash
    },
)

/**
 * Segmented bar and legend by type, the biggest folders and the device's used/total line.
 * [formatSize] formats bytes for the user; [onOpenFolder] opens the tapped folder.
 */
@Composable
fun StorageUsageCard(
    storage: StorageBreakdownUi,
    formatSize: (Long) -> String,
    onOpenFolder: (StorageFolderUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val segments = storage.segments.filter { it.bytes > 0 }
    if (segments.isEmpty()) return
    val percents = storagePercents(segments.map { it.bytes })
    val weights = storageBarWeights(segments.map { it.bytes })
    val labels = segments.map { it.kind.label() }
    // Numbers and sizes are isolated left-to-right (U+2066/U+2069) so "<1%" and "12 GB · 48%" keep their order in RTL.
    val percentText = percents.map { percent ->
        if (percent == 0) stringResource(R.string.cleanup_storage_percent_under_one)
        else stringResource(R.string.cleanup_storage_percent, percent)
    }
    val barDescription = stringResource(
        R.string.cleanup_storage_bar_description,
        segments.indices.joinToString(", ") { "${labels[it]} ${ltr(formatSize(segments[it].bytes))}, ${ltr(percentText[it])}" },
    )
    OutlinedCard(modifier.fillMaxWidth().testTag("cleanup-storage")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.cleanup_storage_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            val deviceTotal = storage.deviceTotalBytes
            val deviceUsed = storage.deviceUsedBytes
            if (deviceTotal != null && deviceUsed != null && deviceTotal > 0) {
                Text(
                    stringResource(R.string.cleanup_storage_device, formatSize(deviceUsed), formatSize(deviceTotal)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("cleanup-storage-device"),
                )
            }
            Row(
                Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp))
                    .testTag("cleanup-storage-bar")
                    .clearAndSetSemantics { contentDescription = barDescription },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                segments.forEachIndexed { index, segment ->
                    if (weights[index] > 0f) {
                        Box(Modifier.weight(weights[index]).height(16.dp).background(segment.kind.color()))
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                segments.forEachIndexed { index, segment ->
                    Row(
                        Modifier.fillMaxWidth().testTag("cleanup-storage-legend-${segment.kind.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(segment.kind.color()))
                        Text(labels[index], style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(
                            ltr("${formatSize(segment.bytes)} · ${percentText[index]}"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (storage.folders.isNotEmpty()) {
                Text(
                    stringResource(R.string.cleanup_storage_folders),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading() },
                )
                val fractions = storageFolderFractions(storage.folders.map { it.bytes })
                val unknown = stringResource(R.string.cleanup_folder_unknown)
                val openLabel = stringResource(R.string.cleanup_storage_open_folder)
                storage.folders.forEachIndexed { index, folder ->
                    val name = cleanupFolderLabel(folder.relativePath, folder.name) ?: unknown
                    val parent = cleanupFolderParent(folder.relativePath)
                    Column(
                        Modifier.fillMaxWidth()
                            .then(
                                if (folder.openable) Modifier.clickable(onClickLabel = openLabel, role = Role.Button) { onOpenFolder(folder) }
                                // Still one node for a screen reader: name, folder and size read together.
                                else Modifier.semantics(mergeDescendants = true) {},
                            )
                            .padding(vertical = 4.dp)
                            .testTag("cleanup-storage-folder-$index"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val nameContent: @Composable (Modifier) -> Unit = { m ->
                            Column(m) {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (parent != null) {
                                    Text(
                                        parent,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        val summaryContent: @Composable () -> Unit = {
                            Text(
                                pluralStringResource(
                                    R.plurals.cleanup_storage_folder_summary,
                                    folder.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                                    folder.count,
                                    formatSize(folder.bytes),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // With large text the name and the size no longer fit side by side: stack them, never break words.
                        if (LocalDensity.current.fontScale >= 1.5f) {
                            nameContent(Modifier.fillMaxWidth())
                            summaryContent()
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                nameContent(Modifier.weight(1f))
                                summaryContent()
                            }
                        }
                        LinearProgressIndicator(
                            progress = { fractions[index] },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics {},
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                }
            }
        }
    }
}
