package com.librestatic.lightforge.feature.importer

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingState
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GallerySwitchSettingRow
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.MediaSelectionOverlay
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Loads the thumbnail of a source item; null while unavailable. Supplied by the host. */
typealias ImportThumbnailLoader = suspend (SourceItem) -> ImageBitmap?

/**
 * The import picker: device in the top bar, the new photos and videos grouped by day, and a bottom
 * bar that starts the import. Stateless; every change goes through [actions].
 */
@Composable
fun ImportPickerContent(
    state: ImportPickerUiState,
    actions: ImportPickerActions,
    thumbnail: ImportThumbnailLoader,
    modifier: Modifier = Modifier,
) {
    val ready = state as? ImportPickerUiState.Ready
    var menuOpen by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GalleryTopAppBar(
                title = state.deviceLabel,
                subtitle = ready?.let {
                    pluralStringResource(R.plurals.importer_subtitle_new_of, it.tiles.size, it.newCount, it.tiles.size)
                },
                onBack = actions.onBack,
                navigationContentDescription = stringResource(R.string.importer_back),
                actions = {
                    if (ready != null) {
                        androidx.compose.material3.IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.testTag("importer-more"),
                        ) {
                            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.importer_more_options))
                        }
                        GalleryDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            GalleryMenuItem(
                                text = stringResource(R.string.importer_select_all),
                                icon = GalleryIcons.SelectAll,
                                onClick = { menuOpen = false; actions.onSelectAll() },
                                testTag = "importer-select-all",
                            )
                            GalleryMenuItem(
                                text = stringResource(R.string.importer_select_none),
                                icon = GalleryIcons.Close,
                                onClick = { menuOpen = false; actions.onSelectNone() },
                                testTag = "importer-select-none",
                            )
                            GalleryMenuItem(
                                text = stringResource(R.string.importer_options_open),
                                icon = GalleryIcons.Settings,
                                onClick = { menuOpen = false; actions.onOpenOptions() },
                                testTag = "importer-open-options",
                            )
                        }
                    }
                },
            )
        },
        bottomBar = { if (ready != null) ImportBottomBar(ready, actions) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state) {
                is ImportPickerUiState.Loading -> GalleryLoadingState(
                    title = stringResource(R.string.importer_loading_title, state.deviceLabel),
                    body = stringResource(R.string.importer_loading_body),
                    modifier = Modifier.fillMaxSize(),
                )
                is ImportPickerUiState.Empty -> GalleryEmptyState(
                    title = stringResource(R.string.importer_empty_title),
                    body = stringResource(R.string.importer_empty_body, state.deviceLabel),
                    modifier = Modifier.fillMaxSize(),
                    icon = GalleryIcons.PhotoLibrary,
                )
                is ImportPickerUiState.Disconnected -> GalleryErrorState(
                    title = stringResource(R.string.importer_disconnected_title),
                    body = stringResource(R.string.importer_disconnected_body, state.deviceLabel),
                    modifier = Modifier.fillMaxSize(),
                    retryLabel = stringResource(R.string.importer_retry),
                    onRetry = actions.onRetry,
                )
                is ImportPickerUiState.Ready -> ImportGrid(state, actions, thumbnail)
            }
        }
    }
    if (ready != null && ready.showOptions) ImportOptionsSheet(ready, actions)
    if (ready != null && ready.showDeleteConfirm) DeleteConfirmDialog(ready, actions)
}

@Composable
private fun ImportGrid(
    state: ImportPickerUiState.Ready,
    actions: ImportPickerActions,
    thumbnail: ImportThumbnailLoader,
) {
    val groups = remember(state.tiles) { groupTilesByDate(state.tiles) }
    val formatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = Modifier.fillMaxSize().testTag("importer-grid"),
        contentPadding = PaddingValues(horizontal = GallerySpacing.Xs, vertical = GallerySpacing.Xs),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((day, tiles) in groups) {
            item(key = "header-$day", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = day.format(formatter),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GallerySpacing.Sm, vertical = GallerySpacing.Md)
                        .semantics { heading() },
                )
            }
            items(tiles, key = { it.key }) { tile ->
                ImportTileCell(tile, selected = tile.key in state.selectedKeys, thumbnail = thumbnail) {
                    actions.onToggle(tile)
                }
            }
        }
    }
}

@Composable
private fun ImportTileCell(
    tile: ImportTile,
    selected: Boolean,
    thumbnail: ImportThumbnailLoader,
    onToggle: () -> Unit,
) {
    val bitmap by produceState<ImageBitmap?>(null, tile.key) { value = thumbnail(tile.primary) }
    val importedState = stringResource(R.string.importer_state_imported)
    val selectedState = stringResource(
        if (selected) R.string.importer_state_selected else R.string.importer_state_not_selected,
    )
    val videoLabel = stringResource(R.string.importer_badge_video)
    val rawLabel = stringResource(R.string.importer_badge_raw_jpeg)
    val description = buildString {
        append(tile.primary.name)
        if (tile.isRawPair) append(", ").append(rawLabel)
        if (tile.isVideo) append(", ").append(videoLabel)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .aspectRatio(1f)
            .testTag("importer-tile-${tile.primary.name}")
            .semantics(mergeDescendants = true) {
                contentDescription = description
                stateDescription = if (tile.alreadyImported) importedState else selectedState
            }
            .toggleable(
                value = selected,
                enabled = !tile.alreadyImported,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            ),
    ) {
        Box(Modifier.fillMaxSize()) {
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(if (tile.alreadyImported) 0.45f else 1f),
                )
            } else {
                Icon(
                    if (tile.isVideo) GalleryIcons.Video else GalleryIcons.Image,
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                )
            }
            if (tile.isRawPair) {
                TileBadge(
                    text = rawLabel,
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                )
            }
            if (tile.isVideo) {
                Surface(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(24.dp),
                ) {
                    Icon(GalleryIcons.Play, contentDescription = null, modifier = Modifier.padding(3.dp))
                }
            }
            if (tile.alreadyImported) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.importer_badge_imported),
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp).clearAndSetSemantics { },
                    )
                }
            }
            MediaSelectionOverlay(selected = selected)
        }
    }
}

@Composable
private fun TileBadge(
    text: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = androidx.compose.foundation.shape.CircleShape,
        color = container,
        contentColor = content,
        modifier = modifier.clearAndSetSemantics { },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ImportBottomBar(state: ImportPickerUiState.Ready, actions: ImportPickerActions) {
    val count = state.selectedCount
    val outcome = importTapOutcome(count, state.options)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.navigationBarsPadding().padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
        ) {
            Column(
                Modifier.weight(1f).clickable(onClick = actions.onOpenOptions).testTag("importer-summary"),
            ) {
                Text(
                    pluralStringResource(R.plurals.importer_selected_count, count, count),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(R.string.importer_summary_destination, state.options.destination),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = {
                    when (outcome) {
                        ImportTapOutcome.Start -> actions.onImport()
                        ImportTapOutcome.ConfirmDelete -> actions.onRequestDeleteConfirm()
                        ImportTapOutcome.Nothing -> Unit
                    }
                },
                enabled = outcome != ImportTapOutcome.Nothing,
                modifier = Modifier.testTag("importer-import"),
            ) {
                Text(
                    pluralStringResource(R.plurals.importer_import_action, count, count),
                    maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportOptionsSheet(state: ImportPickerUiState.Ready, actions: ImportPickerActions) {
    ModalBottomSheet(
        onDismissRequest = actions.onDismissOptions,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = GallerySpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = GallerySpacing.Lg, end = GallerySpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.importer_options_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = actions.onDismissOptions) { Text(stringResource(R.string.importer_options_done)) }
            }
            OutlinedTextField(
                value = state.options.destination,
                onValueChange = actions.onDestinationChange,
                label = { Text(stringResource(R.string.importer_destination_label)) },
                supportingText = {
                    Text(
                        stringResource(
                            R.string.importer_destination_supporting,
                            sanitizeDestination(state.options.destination, state.deviceLabel),
                        ),
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions.Default,
                modifier = Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.Lg).testTag("importer-destination"),
            )
            GallerySwitchSettingRow(
                title = stringResource(R.string.importer_delete_after),
                supportingText = stringResource(R.string.importer_delete_after_supporting),
                checked = state.options.deleteAfterImport,
                onCheckedChange = actions.onDeleteAfterChange,
                modifier = Modifier.testTag("importer-delete-after"),
            )
        }
    }
}

@Composable
private fun DeleteConfirmDialog(state: ImportPickerUiState.Ready, actions: ImportPickerActions) {
    AlertDialog(
        onDismissRequest = actions.onDismissDeleteConfirm,
        title = { Text(stringResource(R.string.importer_confirm_title)) },
        text = {
            Text(
                pluralStringResource(
                    R.plurals.importer_confirm_body, state.selectedCount, state.selectedCount, state.deviceLabel,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = actions.onImport, modifier = Modifier.testTag("importer-confirm-delete")) {
                Text(stringResource(R.string.importer_confirm_action))
            }
        },
        dismissButton = {
            TextButton(onClick = actions.onDismissDeleteConfirm) { Text(stringResource(R.string.importer_confirm_cancel)) }
        },
    )
}
