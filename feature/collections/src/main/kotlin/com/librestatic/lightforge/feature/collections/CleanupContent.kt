package com.librestatic.lightforge.feature.collections

import android.text.format.Formatter
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.selected
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveButton
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.designsystem.GalleryGridMetrics
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage
import com.librestatic.lightforge.core.designsystem.GalleryProgressSlot
import com.librestatic.lightforge.core.designsystem.GalleryShapes

data class CleanupDuplicateGroupUi(
    val id: String,
    val members: List<MediaKey>,
    val keep: MediaKey,
    val memberCount: Long,
    val recoverableBytes: Long,
    /** Folder label of every member, so the user can tell which copy lives where. */
    val memberFolders: Map<MediaKey, String> = emptyMap(),
)

/** Last folder of a MediaStore relative path, falling back to the bucket name. */
fun cleanupFolderLabel(relativePath: String?, bucketDisplayName: String?): String? =
    relativePath?.trim('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: bucketDisplayName?.takeIf { it.isNotBlank() }

/**
 * The folder that holds [relativePath], shown under the name so two folders called the same
 * (Pictures/Lightforge and Movies/Lightforge) can be told apart; null for a top-level folder.
 */
fun cleanupFolderParent(relativePath: String?): String? =
    relativePath?.trim('/')?.takeIf { '/' in it }?.substringBeforeLast('/')?.takeIf { it.isNotBlank() }

data class CleanupUiState(
    val loading: Boolean = true,
    val analysisEnabled: Boolean = false,
    val duplicateGroups: List<CleanupDuplicateGroupUi> = emptyList(),
    val duplicateGroupCount: Long = 0,
    val duplicateBytes: Long = 0,
    val largeVideos: List<MediaKey> = emptyList(),
    val largeVideoCount: Long = 0,
    val largeVideoBytes: Long = 0,
    val screenshots: List<MediaKey> = emptyList(),
    val screenshotCount: Long = 0,
    val screenshotBytes: Long = 0,
    val blurry: List<MediaKey> = emptyList(),
    val blurryCount: Long = 0,
    val blurryBytes: Long = 0,
    val storage: StorageBreakdownUi = StorageBreakdownUi(),
)

/** Sections that move every listed item to the trash in one select-all action. */
enum class CleanupSection { LargeVideos, Screenshots, Blurry }

/** The list an opened item belongs to, so the viewer pages through that same list. */
sealed interface CleanupList {
    data class DuplicateGroup(val groupId: String) : CleanupList
    data class Section(val section: CleanupSection) : CleanupList
}

private sealed interface CleanupTrashRequest {
    val count: Long
    val bytes: Long
    data class Copies(
        val groupId: String,
        val copies: List<MediaKey>,
        override val count: Long,
        override val bytes: Long,
    ) : CleanupTrashRequest
    data class Section(val section: CleanupSection, override val count: Long, override val bytes: Long) : CleanupTrashRequest
}

/**
 * Review surface for local cleanup analysis. Nothing is removed here: every action goes through
 * the shared select-all trash pipeline and its system confirmation.
 */
@Composable
fun CleanupContent(
    state: CleanupUiState,
    thumbnailLoader: ThumbnailLoader?,
    onBack: () -> Unit,
    onEnableAnalysis: () -> Unit,
    onOpen: (MediaKey, CleanupList) -> Unit,
    onChooseKeep: (groupId: String, key: MediaKey) -> Unit,
    onTrashDuplicateCopies: (groupId: String) -> Unit,
    onTrashSection: (CleanupSection) -> Unit,
    modifier: Modifier = Modifier,
    onOpenFolder: (StorageFolderUi) -> Unit = {},
) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    var request by remember { mutableStateOf<CleanupTrashRequest?>(null) }
    // Groups keep the position they first appeared at while this screen is open. Analysis keeps
    // re-ranking them by size, and a card sliding under the finger could trash the wrong group.
    val groupOrder = remember { HashMap<String, Int>() }
    val duplicateGroups = remember(state.duplicateGroups) {
        state.duplicateGroups.onEach { group -> groupOrder.getOrPut(group.id) { groupOrder.size } }
            .sortedBy { groupOrder.getValue(it.id) }
    }
    // LazyColumn's builder is not composable, so resolve section texts up front.
    val duplicatesTitle = stringResource(R.string.cleanup_duplicates_title)
    val duplicatesSummary = pluralStringResource(
        R.plurals.cleanup_duplicates_summary,
        state.duplicateGroupCount.toInt(),
        state.duplicateGroupCount,
        size(state.duplicateBytes),
    )
    val largeVideosTitle = stringResource(R.string.cleanup_large_videos_title)
    val largeVideosSummary = pluralStringResource(
        R.plurals.cleanup_large_videos_summary,
        state.largeVideoCount.toInt(),
        state.largeVideoCount,
        size(state.largeVideoBytes),
    )
    val screenshotsTitle = stringResource(R.string.cleanup_screenshots_title)
    val screenshotsSummary = pluralStringResource(
        R.plurals.cleanup_screenshots_summary,
        state.screenshotCount.toInt(),
        state.screenshotCount,
    )
    val blurryTitle = stringResource(R.string.cleanup_blurry_title)
    val blurrySummary = pluralStringResource(R.plurals.cleanup_blurry_summary, state.blurryCount.toInt(), state.blurryCount)
    val unknownFolder = stringResource(R.string.cleanup_folder_unknown)
    // Four identical "nothing found" rows read as noise; once checking has run and every section is
    // empty, one message says it for all of them.
    val allClear = state.analysisEnabled && !state.loading && duplicateGroups.isEmpty() &&
        state.largeVideos.isEmpty() && state.screenshots.isEmpty() && state.blurry.isEmpty()
    Column(modifier.fillMaxSize()) {
        GalleryTopAppBar(
            title = stringResource(R.string.cleanup_title),
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.cleanup_back),
            // The shell scaffold already pads this route below the status bar; applying the
            // inset again pushed the bar ~one status bar lower than every other screen.
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        val hint: @Composable () -> Unit = {
            Text(
                stringResource(R.string.cleanup_analysis_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (allClear) GalleryNoticePage(
            Modifier.fillMaxWidth().weight(1f).testTag("cleanup-screen"),
            PaddingValues(16.dp),
            spacing = 16.dp,
            header = {
                GalleryProgressSlot(false)
                if (state.storage.segments.isNotEmpty()) StorageUsageCard(state.storage, ::size, onOpenFolder)
                hint()
            },
        ) {
            GalleryEmptyState(
                title = stringResource(R.string.cleanup_all_clear_title),
                body = stringResource(R.string.cleanup_all_clear_body),
                modifier = Modifier.testTag("cleanup-all-clear"),
                icon = GalleryIcons.CheckCircle,
            )
        } else LazyColumn(
            Modifier.fillMaxWidth().weight(1f).testTag("cleanup-screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { GalleryProgressSlot(state.loading) }
            if (state.storage.segments.isNotEmpty()) item(key = "storage") {
                StorageUsageCard(state.storage, ::size, onOpenFolder)
            }
            if (!state.analysisEnabled) item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.cleanup_analysis_off))
                        GalleryExpressiveButton(onClick = onEnableAnalysis, modifier = Modifier.testTag("cleanup-enable")) {
                            Text(stringResource(R.string.cleanup_analysis_enable))
                        }
                    }
                }
            } else item { hint() }

            sectionHeader("duplicates", duplicatesTitle, duplicatesSummary)
            if (duplicateGroups.isEmpty()) item { GalleryInlineEmpty(stringResource(R.string.cleanup_empty), icon = GalleryIcons.CheckCircle) }
            items(duplicateGroups, key = { "group:${it.id}" }) { group ->
                Card(Modifier.fillMaxWidth().testTag("cleanup-group-${group.id}")) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            pluralStringResource(
                                R.plurals.cleanup_group_summary,
                                group.memberCount.toInt(),
                                group.memberCount,
                                size(group.recoverableBytes),
                            ),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.cleanup_keep_folder, group.memberFolders[group.keep] ?: unknownFolder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("cleanup-keeping-${group.id}"),
                        )
                        DuplicateThumbnailRow(
                            group,
                            thumbnailLoader,
                            unknownFolder,
                            onChooseKeep = { onChooseKeep(group.id, it) },
                            onOpen = { onOpen(it, CleanupList.DuplicateGroup(group.id)) },
                        )
                        val copies = group.memberCount - 1
                        OutlinedButton(onClick = {
                            request = CleanupTrashRequest.Copies(
                                group.id,
                                group.members.filter { it != group.keep },
                                copies,
                                group.recoverableBytes,
                            )
                        }, modifier = Modifier.testTag("cleanup-trash-copies-${group.id}")) {
                            Text(pluralStringResource(R.plurals.cleanup_trash_bulk, copies.toInt(), copies, size(group.recoverableBytes)))
                        }
                    }
                }
            }

            section(
                "large-videos",
                largeVideosTitle,
                largeVideosSummary,
                state.largeVideos,
                state.largeVideoCount,
                thumbnailLoader,
                onOpen = { onOpen(it, CleanupList.Section(CleanupSection.LargeVideos)) },
                bytes = state.largeVideoBytes,
                onTrash = { request = CleanupTrashRequest.Section(CleanupSection.LargeVideos, state.largeVideoCount, state.largeVideoBytes) },
            )
            section(
                "screenshots",
                screenshotsTitle,
                screenshotsSummary,
                state.screenshots,
                state.screenshotCount,
                thumbnailLoader,
                onOpen = { onOpen(it, CleanupList.Section(CleanupSection.Screenshots)) },
                bytes = state.screenshotBytes,
                onTrash = { request = CleanupTrashRequest.Section(CleanupSection.Screenshots, state.screenshotCount, state.screenshotBytes) },
            )
            section(
                "blurry",
                blurryTitle,
                blurrySummary,
                state.blurry,
                state.blurryCount,
                thumbnailLoader,
                onOpen = { onOpen(it, CleanupList.Section(CleanupSection.Blurry)) },
                bytes = state.blurryBytes,
                onTrash = { request = CleanupTrashRequest.Section(CleanupSection.Blurry, state.blurryCount, state.blurryBytes) },
            )
        }
    }
    request?.let { pending ->
        AlertDialog(
            onDismissRequest = { request = null },
            modifier = Modifier.testTag("cleanup-trash-dialog"),
            title = {
                Text(pluralStringResource(R.plurals.cleanup_trash_title, pending.count.toInt(), pending.count, size(pending.bytes)))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.cleanup_trash_body))
                    // Show exactly which copies go, so the confirmation names the group it acts on.
                    if (pending is CleanupTrashRequest.Copies) ThumbnailRow(pending.copies, thumbnailLoader, onOpen = null)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    request = null
                    when (pending) {
                        is CleanupTrashRequest.Copies -> onTrashDuplicateCopies(pending.groupId)
                        is CleanupTrashRequest.Section -> onTrashSection(pending.section)
                    }
                }, modifier = Modifier.testTag("cleanup-trash-confirm")) { Text(stringResource(R.string.cleanup_trash_confirm)) }
            },
            dismissButton = { TextButton(onClick = { request = null }) { Text(stringResource(R.string.cleanup_cancel)) } },
        )
    }
}

private fun LazyListScope.sectionHeader(key: String, title: String, summary: String) {
    item(key = "$key-header") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun LazyListScope.section(
    key: String,
    title: String,
    summary: String,
    items: List<MediaKey>,
    count: Long,
    loader: ThumbnailLoader?,
    onOpen: (MediaKey) -> Unit,
    bytes: Long,
    onTrash: () -> Unit,
) {
    sectionHeader(key, title, summary)
    item(key = "$key-items") {
        if (items.isEmpty()) GalleryInlineEmpty(stringResource(R.string.cleanup_empty), icon = GalleryIcons.CheckCircle)
        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ThumbnailRow(items, loader, onOpen = onOpen)
            OutlinedButton(onClick = onTrash, enabled = count > 0, modifier = Modifier.testTag("cleanup-trash-$key")) {
                Text(
                    pluralStringResource(
                        R.plurals.cleanup_trash_bulk,
                        count.toInt(),
                        count,
                        Formatter.formatShortFileSize(LocalContext.current, bytes),
                    ),
                )
            }
        }
    }
}

@Composable
private fun ThumbnailRow(
    items: List<MediaKey>,
    loader: ThumbnailLoader?,
    onOpen: ((MediaKey) -> Unit)?,
) {
    val openLabel = stringResource(R.string.cleanup_open_item)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(GalleryGridMetrics.Gap)) {
        items(items, key = { "${it.volumeName}:${it.mediaStoreId}" }) { key ->
            Box(
                Modifier.size(96.dp).clip(GalleryShapes.Thumbnail)
                    .then(
                        if (onOpen == null) Modifier
                        else Modifier.semantics { contentDescription = openLabel }.clickable { onOpen(key) },
                    ),
            ) {
                PersonThumbnail(key, loader, Modifier.fillMaxSize())
            }
        }
    }
}

/**
 * Thumbnails of one duplicate group. The kept copy opens the viewer; tapping any other copy makes it
 * the kept one, and a small open button on those still reaches the viewer.
 */
@Composable
private fun DuplicateThumbnailRow(
    group: CleanupDuplicateGroupUi,
    loader: ThumbnailLoader?,
    unknownFolder: String,
    onChooseKeep: (MediaKey) -> Unit,
    onOpen: (MediaKey) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(group.members, key = { "${it.volumeName}:${it.mediaStoreId}" }) { key ->
            val kept = key == group.keep
            val folder = group.memberFolders[key] ?: unknownFolder
            val description = if (kept) stringResource(R.string.cleanup_keep_selected, folder)
            else stringResource(R.string.cleanup_copy_in_folder, folder)
            val openCopy = stringResource(R.string.cleanup_open_copy)
            Column(Modifier.width(96.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier.size(96.dp).clip(GalleryShapes.Thumbnail)
                        .semantics(mergeDescendants = false) {
                            contentDescription = description
                            selected = kept
                        }
                        .testTag("cleanup-copy-${group.id}-${key.mediaStoreId}")
                        .clickable(
                            onClickLabel = if (kept) stringResource(R.string.cleanup_open_item)
                            else stringResource(R.string.cleanup_keep_change_hint),
                        ) { if (kept) onOpen(key) else onChooseKeep(key) },
                ) {
                    PersonThumbnail(key, loader, Modifier.fillMaxSize())
                    if (kept) Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
                    ) {
                        Text(
                            stringResource(R.string.cleanup_keep),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    } else IconButton(
                        onClick = { onOpen(key) },
                        modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(32.dp)
                            .semantics { contentDescription = openCopy }
                            .testTag("cleanup-open-${group.id}-${key.mediaStoreId}"),
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) { Icon(GalleryIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp)) }
                }
                Text(
                    folder,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (kept) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
