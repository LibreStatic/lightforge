package com.librestatic.lightforge.feature.importer

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GallerySwitchSettingRow
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LocalShowVideoDuration
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaSelectionAffordance
import com.librestatic.lightforge.core.designsystem.MediaSelectionOverlay
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsMenuItem
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import com.librestatic.lightforge.core.designsystem.MediaTileStatusBadge
import com.librestatic.lightforge.core.designsystem.MediaTileStatusTone
import com.librestatic.lightforge.core.designsystem.MediaTileVisuals
import com.librestatic.lightforge.core.designsystem.TileBadgeFit
import com.librestatic.lightforge.core.designsystem.TileBadgeFontScale
import com.librestatic.lightforge.core.designsystem.headerInset
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.mediaTileShape
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.wholePictureRatio
import com.librestatic.lightforge.core.model.MediaKind
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Loads the thumbnail of a source item for a square of the given size in pixels; null while unavailable. Supplied by the host. */
typealias ImportThumbnailLoader = suspend (SourceItem, Int) -> ImageBitmap?

/** From this width the choices stand beside the photos instead of above and below them. */
private val TwoPaneWidth = 600.dp

/**
 * The import picker: the new photos and videos grouped by day, all chosen at first, and where they go.
 * Stateless; every change goes through [actions].
 */
@Composable
fun ImportPickerContent(
    state: ImportPickerUiState,
    actions: ImportPickerActions,
    thumbnail: ImportThumbnailLoader,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.importer_pick_title)
    when (state) {
        is ImportPickerUiState.Loading -> ImportPage(
            title, actions.onBack, "importer-loading", modifier,
            actions = {
                TextButton(actions.onBack, Modifier.testTag("importer-cancel")) { Text(stringResource(R.string.importer_cancel)) }
            },
        ) { loading(state.deviceLabel) }
        is ImportPickerUiState.Empty -> {
            val hero: @Composable () -> Unit = {
                ImportHero(stringResource(R.string.importer_empty_title), icons = listOf(GalleryIcons.PhotoLibrary)) {
                    ImportHeroText(stringResource(R.string.importer_empty_body, state.deviceLabel))
                }
            }
            if (state.isCamera) ImportNoticePage(
                title, actions.onBack, "importer-empty", modifier,
                action = ImportPageAction(
                    stringResource(R.string.importer_try_again), GalleryIcons.Refresh, tag = "importer-try-again", onClick = actions.onRetry,
                ),
                header = { DeviceName(state.deviceLabel) },
            ) { hero() }
            else ImportPage(
                title, actions.onBack, "importer-empty", modifier,
                action = ImportPageAction(
                    stringResource(R.string.importer_other_folder), GalleryIcons.Folder,
                    tag = "importer-choose-folder", onClick = actions.onChooseFolder,
                ),
            ) {
                item { DeviceName(state.deviceLabel) }
                item { hero() }
                item { ImportHeading(stringResource(R.string.importer_empty_tip_title)) }
                item {
                    Text(
                        stringResource(R.string.importer_empty_tip_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        is ImportPickerUiState.Disconnected -> ImportNoticePage(
            title, actions.onBack, "importer-disconnected", modifier,
            action = ImportPageAction(
                stringResource(R.string.importer_try_again), GalleryIcons.Refresh, tag = "importer-try-again", onClick = actions.onRetry,
            ),
            header = { DeviceName(state.deviceLabel) },
        ) {
            ImportHero(stringResource(R.string.importer_disconnected_title), ImportTone.Attention, listOf(GalleryIcons.UsbOff)) {
                ImportHeroText(stringResource(R.string.importer_disconnected_body, state.deviceLabel))
            }
        }
        is ImportPickerUiState.Ready -> {
            ReadyPicker(title, state, actions, thumbnail, modifier)
            if (state.showOptions) ImportOptionsSheet(state, actions)
        }
    }
}

@Composable
private fun DeviceName(label: String) {
    Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

private fun LazyListScope.loading(deviceLabel: String) {
    item { DeviceName(deviceLabel) }
    item {
        ImportHero(stringResource(R.string.importer_searching_title)) {
            ImportHeroText(stringResource(R.string.importer_searching_body))
            GalleryIndeterminateProgressIndicator(
                Modifier.padding(top = GallerySpacing.Sm),
                color = LocalContentColor.current,
                trackColor = LocalContentColor.current.copy(alpha = 0.24f),
            )
        }
    }
    // Where the photos will be.
    items(4) {
        Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
            repeat(3) {
                Box(
                    Modifier.weight(1f).aspectRatio(1f).clip(GalleryShapes.Plate)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) { Icon(GalleryIcons.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun ReadyPicker(
    title: String,
    state: ImportPickerUiState.Ready,
    actions: ImportPickerActions,
    thumbnail: ImportThumbnailLoader,
    modifier: Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val twoPanes = maxWidth >= TwoPaneWidth
        val sideWidth = if (maxWidth >= 720.dp) 340.dp else 280.dp
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                GalleryTopAppBar(
                    title = title,
                    onBack = actions.onBack,
                    navigationContentDescription = stringResource(R.string.importer_back),
                    actions = {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("importer-more")) {
                            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.importer_more_options))
                        }
                        GalleryDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            GalleryMenuItem(
                                text = stringResource(R.string.importer_options_title),
                                icon = GalleryIcons.Settings,
                                onClick = { menuOpen = false; actions.onOpenOptions() },
                                testTag = "importer-open-options",
                            )
                            MediaTileDetailsMenuItem(onDone = { menuOpen = false })
                        }
                    },
                )
            },
            bottomBar = {
                if (!twoPanes) ImportBottomArea { SelectionSummary(state, actions) }
            },
        ) { padding ->
            if (twoPanes) {
                Row(Modifier.padding(padding).fillMaxSize()) {
                    SidePane(state, actions, Modifier.width(sideWidth).fillMaxHeight())
                    ImportGrid(state, actions, thumbnail, header = false, Modifier.weight(1f))
                }
            } else {
                ImportGrid(state, actions, thumbnail, header = true, Modifier.padding(padding))
            }
        }
    }
}

/** Everything but the photos, for a wide window. */
@Composable
private fun SidePane(state: ImportPickerUiState.Ready, actions: ImportPickerActions, modifier: Modifier) {
    val days = remember(state.tiles) { groupTilesByDate(state.tiles).filter { (_, tiles) -> tiles.any { !it.alreadyImported } } }
    Column(modifier.navigationBarsPadding().padding(horizontal = GallerySpacing.Lg)) {
        LazyColumn(
            Modifier.weight(1f).testTag("importer-side"),
            contentPadding = PaddingValues(vertical = GallerySpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            item { DeviceSummary(state) }
            item { EverythingNew(state, actions) }
            if (days.size > 1) {
                item { ImportHeading(stringResource(R.string.importer_by_day)) }
                items(days, key = { (day, _) -> day.toString() }) { (day, tiles) ->
                    val fresh = tiles.filter { !it.alreadyImported }
                    val chosen = fresh.count { it.key in state.selectedKeys }
                    ChoiceCard(
                        dayTitle(day),
                        stringResource(R.string.importer_progress_count, chosen, fresh.size),
                        checkState(chosen, fresh.size),
                        "importer-day-$day",
                        { actions.onToggleAll(tiles) },
                    )
                }
            }
        }
        Column(
            Modifier.padding(vertical = GallerySpacing.Md),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) { SelectionSummary(state, actions) }
    }
}

@Composable
private fun DeviceSummary(state: ImportPickerUiState.Ready) {
    Column {
        DeviceName(state.deviceLabel)
        val fresh = pluralStringResource(R.plurals.importer_new_count, state.newCount, state.newCount)
        val old = state.importedCount.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.importer_already_count, it, it) }
        Text(
            listOfNotNull(fresh, old).joinToString(" · "),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun checkState(chosen: Int, total: Int) = when (chosen) {
    0 -> ToggleableState.Off
    total -> ToggleableState.On
    else -> ToggleableState.Indeterminate
}

@Composable
private fun EverythingNew(state: ImportPickerUiState.Ready, actions: ImportPickerActions) {
    if (state.newCount == 0) return
    ChoiceCard(
        stringResource(R.string.importer_all_new),
        null,
        checkState(state.selectedCount, state.newCount),
        "importer-select-all",
        { actions.onToggleAll(state.tiles) },
    ) {
        TextButton(actions.onSelectNone, Modifier.testTag("importer-select-none"), enabled = state.selectedCount > 0) {
            Text(stringResource(R.string.importer_none))
        }
    }
}

@Composable
private fun ChoiceCard(
    title: String,
    detail: String?,
    checked: ToggleableState,
    tag: String,
    onToggle: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Surface(
        Modifier.fillMaxWidth(),
        GalleryShapes.Card,
        MaterialTheme.colorScheme.surfaceContainerHigh,
        MaterialTheme.colorScheme.onSurface,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).testTag(tag)
                    .triStateToggleable(checked, role = Role.Checkbox, onClick = onToggle)
                    .heightIn(min = 56.dp)
                    .padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Lg),
            ) {
                TriStateCheckbox(checked, onClick = null)
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (detail != null) {
                        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            trailing()
        }
    }
}

/** What will be imported, where it goes, and the button. */
@Composable
private fun SelectionSummary(state: ImportPickerUiState.Ready, actions: ImportPickerActions) {
    val count = state.selectedCount
    Text(
        pluralStringResource(R.plurals.importer_selected_count, count, count) + " · " +
            Formatter.formatShortFileSize(LocalContext.current, state.selectedBytes),
        Modifier.testTag("importer-summary"),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
    DestinationCard(stringResource(R.string.importer_save_in), state.options.destination, actions.onOpenOptions)
    if (state.options.deleteAfterImport) {
        Text(
            stringResource(R.string.importer_will_delete),
            Modifier.testTag("importer-will-delete"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
    ImportMainButton(
        ImportPageAction(
            pluralStringResource(R.plurals.importer_import_action, count, count),
            GalleryIcons.Download,
            enabled = count > 0,
            tag = "importer-import",
            onClick = actions.onImport,
        ),
    )
}

@Composable
private fun DestinationCard(label: String, destination: String, onChange: () -> Unit) {
    Surface(
        onChange,
        Modifier.fillMaxWidth().testTag("importer-change-destination"),
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
        ) {
            Icon(GalleryIcons.Folder, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(destination, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            Text(stringResource(R.string.importer_change), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** "Today, 29 Dec", or the weekday and the date. */
@Composable
private fun dayTitle(day: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val today = LocalDate.now()
    val near = day == today || day == today.minusDays(1)
    val skeleton = if (near) "dMMM" else if (day.year == today.year) "EEEEdMMM" else "EEEEdMMMy"
    val text = remember(day, locale, skeleton) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(day)
            .replaceFirstChar { it.titlecase(locale) }
    }
    return when (day) {
        today -> stringResource(R.string.importer_today, text)
        today.minusDays(1) -> stringResource(R.string.importer_yesterday, text)
        else -> text
    }
}

@Composable
private fun ImportGrid(
    state: ImportPickerUiState.Ready,
    actions: ImportPickerActions,
    thumbnail: ImportThumbnailLoader,
    header: Boolean,
    modifier: Modifier,
) {
    val groups = remember(state.tiles) { groupTilesByDate(state.tiles) }
    val density = LocalDensity.current.density
    AdaptiveMediaGrid(
        modifier = modifier.fillMaxSize(),
        gridModifier = Modifier.testTag("importer-grid"),
        topPadding = GallerySpacing.Xs,
        bottomPadding = GallerySpacing.Xs,
        details = LocalThumbnailTileSettings.current.showDetails,
    ) { layout ->
        val sizePx = layout.cellSizePx(density)
        val inset = layout.headerInset
        if (header) {
            item(key = "device", span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    Modifier.padding(start = inset, end = inset, bottom = GallerySpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
                ) {
                    DeviceSummary(state)
                    EverythingNew(state, actions)
                }
            }
        }
        for ((day, tiles) in groups) {
            item(key = "header-$day", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = inset, vertical = GallerySpacing.Md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
                ) {
                    Text(
                        dayTitle(day),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    val fresh = tiles.count { !it.alreadyImported }
                    if (fresh > 0) {
                        Text(
                            pluralStringResource(R.plurals.importer_day_new, fresh, fresh),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(tiles, key = { it.key }) { tile ->
                ImportTileCell(tile, selected = tile.key in state.selectedKeys, sizePx = sizePx, thumbnail = thumbnail) {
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
    sizePx: Int,
    thumbnail: ImportThumbnailLoader,
    onToggle: () -> Unit,
) {
    // A camera that offers no small picture of a file says nothing about the file, so it is not shown as damaged.
    val picture by produceState(MediaTilePicture(null), tile.key, sizePx) {
        thumbnail(tile.primary, sizePx)?.let { value = MediaTilePicture(it.asAndroidBitmap()) }
    }
    val importedState = stringResource(R.string.importer_state_imported)
    val selectedState = stringResource(
        if (selected) R.string.importer_state_selected else R.string.importer_state_not_selected,
    )
    val videoLabel = stringResource(R.string.importer_badge_video)
    val rawLabel = stringResource(R.string.importer_badge_raw_jpeg)
    val size = Formatter.formatShortFileSize(LocalContext.current, tile.items.sumOf { it.sizeBytes })
    val description = mediaTileDescription(
        listOfNotNull(
            tile.primary.name,
            if (tile.isRawPair) rawLabel else null,
            if (tile.isVideo) videoLabel else null,
        ).joinToString(", "),
        isFavorite = false,
        // The RAW+JPEG label already says the type of a pair.
        displayName = tile.primary.name.takeIf { !tile.isRawPair },
        isVideo = tile.isVideo,
        supportingText = size,
    )
    val press = rememberMediaTilePress()
    MediaTileFrame(
        title = tile.primary.name,
        pictureRatio = wholePictureRatio(picture.bitmap),
        press = press,
        modifier = Modifier
            .testTag("importer-tile-${tile.primary.name}")
            .clearAndSetSemantics {
                contentDescription = description
                stateDescription = if (tile.alreadyImported) importedState else selectedState
                role = Role.Checkbox
                toggleableState = ToggleableState(selected)
                if (tile.alreadyImported) disabled() else onClick { onToggle(); true }
            }
            .toggleable(
                value = selected,
                interactionSource = press.source,
                indication = press.indication,
                enabled = !tile.alreadyImported,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            ),
        supporting = {
            Text(
                size,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    ) {
        // The length of a video on the device is not known: its badge is only the play mark.
        CompositionLocalProvider(LocalShowVideoDuration provides false) {
            MediaTileVisuals(
                mediaKey = null,
                kind = if (tile.isVideo) MediaKind.Video else MediaKind.Image,
                displayName = tile.primary.name.takeIf { !tile.isRawPair },
                isFavorite = false,
                durationMillis = 0L,
                bitmap = picture.bitmap,
                sizePx = sizePx,
                cropToFill = LocalThumbnailTileSettings.current.cropToFill,
                imageAlpha = { if (tile.alreadyImported) ImportedAlpha else 1f },
                placeholderIcon = if (tile.isVideo) GalleryIcons.Video else GalleryIcons.Image,
                status = if (tile.alreadyImported) {
                    {
                        MediaTileStatusBadge(
                            stringResource(R.string.importer_badge_imported),
                            tone = MediaTileStatusTone.Info,
                            compactIcon = GalleryIcons.Check,
                        )
                    }
                } else {
                    null
                },
            )
        }
        if (tile.isRawPair) {
            // Almost as wide as the room beside the selection mark, so it keeps its size with large text.
            TileBadgeFontScale(maxScale = 1f) {
                TileBadgeFit(
                    Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 6.dp, end = 36.dp),
                    optional = true,
                    compact = { RawBadge("RAW") },
                ) { RawBadge(rawLabel) }
            }
        }
        MediaSelectionOverlay(selected = selected, shape = mediaTileShape())
        // The picker is a checklist: a photo that can still be chosen shows an empty circle.
        MediaSelectionAffordance(visible = !selected && !tile.alreadyImported)
    }
}

/** How strongly the picture of an already imported photo shows. */
private const val ImportedAlpha = 0.45f

@Composable
private fun RawBadge(text: String) {
    Surface(
        shape = androidx.compose.foundation.shape.CircleShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.clearAndSetSemantics { },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportOptionsSheet(state: ImportPickerUiState.Ready, actions: ImportPickerActions) {
    // Nothing changes until Apply.
    var destination by rememberSaveable { mutableStateOf(state.options.destination) }
    var delete by rememberSaveable { mutableStateOf(state.options.deleteAfterImport) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = actions.onDismissOptions,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = GallerySpacing.Lg, end = GallerySpacing.Lg, bottom = GallerySpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.importer_options_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(actions.onDismissOptions) {
                    Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.importer_close))
                }
            }
            if (editing) {
                OutlinedTextField(
                    value = destination,
                    onValueChange = { destination = it },
                    label = { Text(stringResource(R.string.importer_destination_label)) },
                    supportingText = {
                        Text(
                            stringResource(
                                R.string.importer_destination_supporting, sanitizeDestination(destination, state.deviceLabel),
                            ),
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("importer-destination"),
                )
            } else {
                DestinationCard(stringResource(R.string.importer_destination_label), destination) { editing = true }
            }
            Surface(
                Modifier.fillMaxWidth(),
                GalleryShapes.Card,
                MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.colorScheme.onSurface,
            ) {
                GallerySwitchSettingRow(
                    title = stringResource(R.string.importer_delete_after),
                    supportingText = stringResource(R.string.importer_delete_after_supporting),
                    checked = delete,
                    onCheckedChange = { on -> if (on) confirming = true else delete = false },
                    modifier = Modifier.testTag("importer-delete-after"),
                )
            }
            ImportMainButton(
                ImportPageAction(stringResource(R.string.importer_apply), tag = "importer-apply") {
                    actions.onApplyOptions(ImportOptions(sanitizeDestination(destination, state.deviceLabel), delete))
                },
            )
        }
    }
    if (confirming) {
        DeleteConfirmDialog(onKeep = { confirming = false }, onDelete = { confirming = false; delete = true })
    }
}

@Composable
private fun DeleteConfirmDialog(onKeep: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        icon = { Icon(GalleryIcons.Trash, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.importer_confirm_title), textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
                Text(stringResource(R.string.importer_confirm_checked), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.importer_confirm_rest))
            }
        },
        confirmButton = {
            Button(
                onDelete,
                Modifier.testTag("importer-confirm-delete"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(stringResource(R.string.importer_confirm_action)) }
        },
        dismissButton = {
            OutlinedButton(onKeep, Modifier.testTag("importer-keep-originals")) { Text(stringResource(R.string.importer_confirm_cancel)) }
        },
    )
}
