package com.librestatic.lightforge.feature.scheduledbackup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingState
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.remotestorage.RemoteFailure

/** Draws the picture of a copy, wherever it has to be read from. */
typealias ServerPicture = @Composable (ServerCopy, Modifier) -> Unit

/** The moments a server can bring back. [days] is null while it is being read. */
@Composable
fun ServerRestoreDaysContent(
    servers: List<ServerSummary>,
    current: ServerSummary,
    days: List<ServerCopyDay>?,
    problem: RemoteFailure?,
    picture: ServerPicture,
    onChooseServer: (String) -> Unit,
    onOpen: (ServerCopyDay) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
    /** Copies made with the earlier kind of backup, if this server has any. */
    onOlderCopies: (() -> Unit)? = null,
    /** The settings file kept beside the copies, if this server has one. */
    onRestoreSettings: (() -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    ServerPage(stringResource(R.string.server_restore), onBack, modifier) { padding ->
        val picker: @Composable () -> Unit = { ServerPicker(servers, current, onChooseServer, null) }
        val older: (@Composable () -> Unit)? =
            onOlderCopies?.let {
                {
                    ServerRow(
                        stringResource(R.string.server_older),
                        GalleryIcons.Archive,
                        it,
                        Modifier.testTag("server-older"),
                        detail = stringResource(R.string.server_older_body),
                    )
                }
            }
        val settings: (@Composable () -> Unit)? =
            onRestoreSettings?.let {
                {
                    ServerRow(
                        stringResource(R.string.server_restore_settings),
                        GalleryIcons.Settings,
                        it,
                        Modifier.testTag("server-restore-settings"),
                        detail = stringResource(R.string.server_restore_settings_body),
                    )
                }
            }
        if (problem != null || days.isNullOrEmpty()) {
            GalleryNoticePage(
                Modifier.testTag("server-restore-days"),
                padding,
                header = {
                    picker()
                    settings?.invoke()
                    older?.invoke()
                },
            ) {
                when {
                    problem != null ->
                        GalleryErrorState(
                            stringResource(R.string.server_folder_failed),
                            stringResource(problem.explanation()),
                            retryLabel = stringResource(R.string.server_retry),
                            onRetry = onRetry,
                        )
                    days == null -> GalleryLoadingState(stringResource(R.string.server_reading), stringResource(R.string.server_reading_body))
                    else ->
                        GalleryEmptyState(
                            stringResource(R.string.server_no_copies),
                            stringResource(R.string.server_no_copies_body),
                            icon = GalleryIcons.Server,
                        )
                }
            }
        } else {
            ServerList(padding, "server-restore-days") {
                item { picker() }
                if (settings != null) item { settings() }
                if (older != null) item { older() }
                item { ServerTitle(stringResource(R.string.server_pick_day), stringResource(R.string.server_pick_day_body), Modifier.padding(vertical = 8.dp)) }
                items(days, key = { it.epochDay }) { day ->
                    Surface(
                        onClick = { onOpen(day) },
                        modifier = Modifier.fillMaxWidth().testTag("server-day-${day.epochDay}"),
                        shape = GalleryShapes.Card,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val shown = day.copies.take(3)
                                shown.forEach { picture(it, Modifier.weight(1f).aspectRatio(1.25f).clip(GalleryShapes.Plate)) }
                                repeat(3 - shown.size) { Box(Modifier.weight(1f)) }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(dayText(day.epochDay, now), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        pluralStringResource(R.plurals.server_day_files, day.copies.size, day.copies.size),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(GalleryIcons.ChevronForward, null)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Which photos of that day come back and where they go. */
@Composable
fun ServerRestoreContent(
    serverName: String,
    day: ServerCopyDay,
    /** The folder already chosen on the phone, if any. */
    folderName: String?,
    picture: ServerPicture,
    onPickFolder: () -> Unit,
    onRestore: (List<ServerCopy>, toFolder: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    BackHandler(onBack = onBack)
    var some by rememberSaveable { mutableStateOf(false) }
    var toFolder by rememberSaveable { mutableStateOf(false) }
    var chosen by remember(day) { mutableStateOf(emptySet<String>()) }
    val picked = if (some) day.copies.filter { it.remoteName in chosen } else day.copies
    ServerPage(
        title = stringResource(R.string.server_restore),
        onBack = onBack,
        modifier = modifier,
        action =
            ServerPageAction(
                if (picked.isEmpty()) stringResource(R.string.server_restore)
                else pluralStringResource(R.plurals.server_restore_count, picked.size, picked.size),
                GalleryIcons.Download,
                enabled = picked.isNotEmpty() && (!toFolder || folderName != null),
                note =
                    if (picked.isEmpty()) stringResource(R.string.server_pick_photos)
                    else size(picked.sumOf { it.size }),
                onClick = { onRestore(picked, toFolder) },
            ),
    ) { padding ->
        PhotoGrid(padding, "server-restore-photos") {
            whole { ServerTitle(stringResource(R.string.server_copy_of, dayText(day.epochDay, now)), pluralStringResource(R.plurals.server_day_files, day.copies.size, day.copies.size) + " · " + serverName) }
            whole { ServerSection(stringResource(R.string.server_where)) }
            whole {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServerChoices(
                        listOf(stringResource(R.string.server_to_gallery), stringResource(R.string.server_to_folder)),
                        if (toFolder) 1 else 0,
                        {
                            toFolder = it == 1
                            if (toFolder && folderName == null) onPickFolder()
                        },
                        "server-where",
                    )
                    if (toFolder) {
                        ServerRow(
                            folderName ?: stringResource(R.string.server_pick_folder),
                            GalleryIcons.Folder,
                            onPickFolder,
                            detail = stringResource(R.string.server_pick_folder_change).takeIf { folderName != null },
                        )
                    }
                    ServerNote(stringResource(R.string.server_nothing_replaced), stringResource(if (toFolder) R.string.server_nothing_replaced_folder else R.string.server_nothing_replaced_body), GalleryIcons.CheckCircle)
                }
            }
            whole { ServerSection(stringResource(R.string.server_what_back)) }
            whole {
                ServerChoices(
                    listOf(stringResource(R.string.server_all), stringResource(R.string.server_choose_photos)),
                    if (some) 1 else 0,
                    { some = it == 1 },
                    "server-back",
                )
            }
            if (some) {
                whole {
                    SelectedRow(chosen.size, day.copies.size) { all -> chosen = if (all) day.copies.map { it.remoteName }.toSet() else emptySet() }
                }
            }
            items(day.copies, key = { it.remoteName }, contentType = { "photo" }) { copy ->
                PhotoCell(
                    copy.name,
                    copy.isVideo,
                    selected = if (some) copy.remoteName in chosen else null,
                    onToggle = { on -> chosen = if (on) chosen + copy.remoteName else chosen - copy.remoteName },
                ) {
                    picture(copy, it)
                }
            }
        }
    }
}

/** A photo on the phone that can be copied by hand. */
data class PhonePhoto(val id: Long, val name: String, val isVideo: Boolean, val size: Long, val takenAt: Long, val saved: Boolean)

/** Copies only what the person picks, now. [photos] is null while they are being read. */
@Composable
fun ServerPickContent(
    servers: List<ServerSummary>,
    current: ServerSummary,
    photos: List<PhonePhoto>?,
    picture: @Composable (PhonePhoto, Modifier) -> Unit,
    onChooseServer: (String) -> Unit,
    onCopy: (Set<Long>) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    BackHandler(onBack = onBack)
    var chosen by remember(current.profile.id) { mutableStateOf(emptySet<Long>()) }
    val days = remember(photos) { photos.orEmpty().groupBy { dayOf(it.takenAt) } }
    val picked = remember(photos, chosen) { photos.orEmpty().filter { it.id in chosen } }
    ServerPage(
        title = stringResource(R.string.server_copy_chosen),
        onBack = onBack,
        modifier = modifier,
        action =
            ServerPageAction(
                if (picked.isEmpty()) stringResource(R.string.server_copy_now)
                else pluralStringResource(R.plurals.server_copy_count, picked.size, picked.size, current.profile.name),
                GalleryIcons.Refresh,
                enabled = picked.isNotEmpty(),
                note = if (picked.isEmpty()) stringResource(R.string.server_pick_photos) else size(picked.sumOf { it.size }),
                onClick = { onCopy(chosen) },
            ),
    ) { padding ->
        val title: @Composable () -> Unit = {
            ServerTitle(stringResource(R.string.server_pick_title), stringResource(R.string.server_pick_body, current.profile.name), Modifier.padding(vertical = 8.dp))
        }
        if (photos.isNullOrEmpty()) {
            GalleryNoticePage(
                Modifier.testTag("server-pick"),
                padding,
                header = {
                    ServerPicker(servers, current, onChooseServer, null)
                    title()
                },
            ) {
                if (photos == null) GalleryLoadingState(stringResource(R.string.server_reading_phone), "")
                else GalleryEmptyState(stringResource(R.string.server_nothing_to_copy), stringResource(R.string.server_nothing_to_copy_body))
            }
        } else PhotoGrid(padding, "server-pick") {
            whole { ServerPicker(servers, current, onChooseServer, null) }
            whole { title() }
            days.forEach { (day, ofDay) ->
                item(key = "day-$day", span = { GridItemSpan(maxLineSpan) }, contentType = "day") {
                    val ids = ofDay.map { it.id }.toSet()
                    val all = chosen.containsAll(ids)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ServerSection(dayText(day, now), Modifier.weight(1f))
                        TextButton(onClick = { chosen = if (all) chosen - ids else chosen + ids }) {
                            Text(stringResource(if (all) R.string.server_select_none else R.string.server_select_all))
                        }
                    }
                }
                items(ofDay, key = { it.id }, contentType = { "photo" }) { photo ->
                    PhotoCell(
                        photo.name,
                        photo.isVideo,
                        selected = photo.id in chosen,
                        saved = photo.saved,
                        onToggle = { on -> chosen = if (on) chosen + photo.id else chosen - photo.id },
                    ) {
                        picture(photo, it)
                    }
                }
            }
        }
    }
}

@Composable
private fun size(bytes: Long): String = android.text.format.Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
private fun PhotoGrid(padding: PaddingValues, tag: String, content: LazyGridScope.() -> Unit) {
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp),
        Modifier.fillMaxSize().testTag(tag),
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

private fun LazyGridScope.whole(content: @Composable LazyGridItemScope.() -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun SelectedRow(selected: Int, total: Int, onAll: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            pluralStringResource(R.plurals.server_selected, selected, selected),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
        )
        TextButton(onClick = { onAll(selected < total) }) {
            Text(stringResource(if (selected < total) R.string.server_select_all else R.string.server_select_none))
        }
    }
}

/** [selected] is null when the photos cannot be chosen one by one. */
@Composable
private fun PhotoCell(
    name: String,
    isVideo: Boolean,
    selected: Boolean?,
    onToggle: (Boolean) -> Unit,
    saved: Boolean = false,
    picture: @Composable (Modifier) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val saidSaved = stringResource(R.string.server_already_there)
    Box(
        Modifier.aspectRatio(1f)
            .clip(GalleryShapes.Badge)
            .then(if (selected == null) Modifier else Modifier.toggleable(selected, role = Role.Checkbox, onValueChange = onToggle))
            .semantics { contentDescription = if (saved) "$name, $saidSaved" else name }
    ) {
        picture(Modifier.fillMaxSize())
        if (selected == true) Box(Modifier.fillMaxSize().border(3.dp, colors.primary, GalleryShapes.Badge))
        if (selected != null) {
            Surface(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp),
                shape = CircleShape,
                color = if (selected) colors.primary else colors.surface,
                contentColor = if (selected) colors.onPrimary else colors.onSurface,
                border = if (selected) null else androidx.compose.foundation.BorderStroke(2.dp, colors.outline),
            ) {
                if (selected) Icon(GalleryIcons.Check, null, Modifier.padding(4.dp))
            }
        }
        val badge =
            when {
                saved -> GalleryIcons.CheckCircle
                isVideo -> GalleryIcons.Video
                else -> null
            }
        if (badge != null) {
            Surface(
                Modifier.align(Alignment.BottomStart).padding(6.dp),
                shape = GalleryShapes.Badge,
                color = colors.surface,
                contentColor = colors.onSurface,
            ) {
                Icon(badge, null, Modifier.padding(3.dp).size(16.dp))
            }
        }
    }
}
