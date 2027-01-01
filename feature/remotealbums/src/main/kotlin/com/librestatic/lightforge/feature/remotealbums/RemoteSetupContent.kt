package com.librestatic.lightforge.feature.remotealbums

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.core.designsystem.GalleryLoadingState
import com.librestatic.lightforge.core.designsystem.GallerySectionHeader
import com.librestatic.lightforge.core.designsystem.GallerySettingRow
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GalleryStepProgress
import com.librestatic.lightforge.core.designsystem.GallerySwitchSettingRow
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath

/** First step: which server the album is on. */
@Composable
fun RemoteServerContent(
    connections: List<RemoteProfile>,
    /** Connections that backups also use. */
    sharedWithBackup: Set<String>,
    onBack: () -> Unit,
    /** Only one can be chosen, so a tap on it goes on to the next step. */
    onContinue: (RemoteProfile) -> Unit,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    SetupScaffold(
        title = stringResource(R.string.remote_albums_add_title),
        onBack = onBack,
        modifier = modifier,
        action = null,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item { StepTitle(stringResource(R.string.remote_albums_choose_server), step = 1, steps = 2) }
            if (connections.isNotEmpty()) {
                item { GallerySectionHeader(stringResource(R.string.remote_albums_connected), null, null) }
                items(connections, key = { it.id }) { profile ->
                    GallerySettingRow(
                        title = profile.name,
                        supportingText =
                            if (profile.id in sharedWithBackup) stringResource(R.string.remote_albums_also_backup, profile.protocol.label)
                            else profile.protocol.label,
                        icon = GalleryIcons.Server,
                        onClick = { onContinue(profile) },
                        trailing = { Icon(GalleryIcons.ChevronForward, null) },
                        modifier = Modifier.testTag("remote-server-${profile.name}"),
                    )
                }
            }
            item {
                GallerySettingRow(
                    title = stringResource(R.string.remote_albums_connect_new),
                    icon = GalleryIcons.Plus,
                    onClick = onConnect,
                    trailing = { Icon(GalleryIcons.ChevronForward, null) },
                    modifier = Modifier.padding(top = 8.dp).testTag("remote-connect-new"),
                )
            }
        }
    }
}

val RemoteProtocol.label: String
    get() =
        when (this) {
            RemoteProtocol.SFTP -> "SFTP"
            RemoteProtocol.SMB -> "SMB"
            RemoteProtocol.WEBDAV -> "WebDAV"
            RemoteProtocol.FTP -> "FTP"
        }

/** Reads one folder for the picker, with its hidden folders marked. Throws IOException with the reason. */
typealias RemoteFolderReader = suspend (RemotePath) -> RemoteFolderChoices

/** Last step: which folders of the server are albums, the ones that already are included. */
@Composable
fun RemoteFoldersContent(
    serverName: String,
    connectionId: String,
    start: RemotePath,
    read: RemoteFolderReader,
    onShowHidden: (Boolean) -> Unit,
    /** The albums of this server as they are now. */
    saved: List<RemoteAlbum>,
    onBack: () -> Unit,
    /** With every album that this server will have. */
    onSave: (List<RemoteAlbum>) -> Unit,
    modifier: Modifier = Modifier,
    /** Two when the server was already connected; null when it is not part of adding albums step by step. */
    steps: Int? = 2,
    onCheckIdentity: () -> Unit = {},
) {
    val picker = remember { RemoteFolderPicker(start) }
    val folder = picker.folder
    var selection by remember { mutableStateOf(RemoteFolderSelection(connectionId, saved)) }
    var renaming by remember { mutableStateOf<RemotePath?>(null) }
    fun up() = folder.parent?.let(picker::goUp)
    BackHandler { if (!picker.stay()) if (folder.segments.size > start.segments.size) up() else onBack() }
    val added = selection.added
    val onlyAdds = selection.removed + selection.changed == 0
    SetupScaffold(
        title = stringResource(if (steps == null) R.string.remote_folders_manage else R.string.remote_albums_add_title),
        onBack = onBack,
        modifier = modifier,
        note =
            when {
                !onlyAdds -> stringResource(R.string.remote_folders_nothing_deleted)
                added == 0 -> stringResource(R.string.remote_albums_stay_on_server)
                else -> pluralStringResource(R.plurals.remote_albums_chosen, added, added)
            },
        action = saveLabel(selection) to { onSave(selection.albums) },
        actionEnabled = selection.hasChanges,
    ) { padding ->
        @Composable
        fun Pick(path: RemotePath, hidden: Boolean, onOpen: (() -> Unit)?) =
            PickRow(
                path = path,
                hidden = hidden,
                defaultName = path.name.ifEmpty { serverName },
                selection = selection,
                onToggle = { selection = selection.toggle(path, path.name.ifEmpty { serverName }) },
                onRename = { renaming = path },
                onOpen = onOpen,
            )
        FolderPickerList(
            onCheckIdentity = onCheckIdentity,
            serverName = serverName,
            picker = picker,
            read = read,
            onShowHidden = onShowHidden,
            padding = padding,
            onUp = { up() },
            // What was chosen or left out stays in sight, also after hiding the rest again.
            always = selection::concerns,
            arrange = selection::chosenFirst,
            header =
                steps?.let { count ->
                    { StepTitle(stringResource(R.string.remote_albums_choose_folders), step = count, steps = count) }
                },
            // The open folder itself can be the album, for example when it has only photos.
            openFolder = { Pick(folder, hidden = false, onOpen = null) },
        ) { path, hidden ->
            Pick(path, hidden, onOpen = { picker.open(path) })
        }
    }
    renaming?.let { path ->
        val album = selection.albumAt(path) ?: return@let
        RemoteNameDialog(
            title = stringResource(R.string.remote_albums_album_name),
            initial = album.name,
            confirm = stringResource(R.string.remote_albums_save),
            fileName = false,
            onDismiss = { renaming = null },
            onConfirm = {
                selection = selection.rename(path, it)
                renaming = null
            },
        )
    }
}

/** Says what will happen: add, remove, or some of each. */
@Composable
private fun saveLabel(selection: RemoteFolderSelection): String {
    val (added, removed) = selection.added to selection.removed
    return when {
        selection.changed > 0 || added > 0 && removed > 0 -> stringResource(R.string.remote_folders_save)
        removed > 0 -> pluralStringResource(R.plurals.remote_folders_remove_count, removed, removed)
        added > 0 || selection.saved.isEmpty() -> pluralStringResource(R.plurals.remote_albums_add_count, maxOf(1, added), added)
        else -> stringResource(R.string.remote_folders_save)
    }
}

@Composable
private fun PickRow(
    path: RemotePath,
    hidden: Boolean,
    defaultName: String,
    selection: RemoteFolderSelection,
    onToggle: () -> Unit,
    onRename: () -> Unit,
    /** Null for the open folder, which cannot be opened again: the whole row is its box. */
    onOpen: (() -> Unit)?,
) {
    val album = selection.albumAt(path)
    val state = selection.stateOf(path)
    val name = if (onOpen == null) stringResource(R.string.remote_albums_this_folder) else album?.name ?: defaultName
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onOpen ?: onToggle)
            .testTag("remote-pick-${path.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(
            state =
                when (state) {
                    RemoteFolderMarkState.Chosen -> ToggleableState.On
                    RemoteFolderMarkState.Partly -> ToggleableState.Indeterminate
                    RemoteFolderMarkState.Not -> ToggleableState.Off
                },
            onClick = onToggle,
            modifier = Modifier.testTag("remote-box-${path.name}").semantics { contentDescription = name },
        )
        Icon(GalleryIcons.Folder, null, Modifier.padding(horizontal = 8.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val leftOutOf = selection.leftOutOf(path)
            val details =
                listOfNotNull(
                    // An album can have another name than its folder; the row shows both.
                    album?.takeIf { it.name != defaultName }?.let { if (onOpen == null) it.name else defaultName },
                    when {
                        album != null && selection.saved.any { it.id == album.id } -> stringResource(R.string.remote_albums_already_added)
                        selection.willBeRemoved(path) -> stringResource(R.string.remote_folders_removing)
                        leftOutOf != null -> stringResource(R.string.remote_folders_left_out, leftOutOf.name)
                        else -> null
                    },
                    when {
                        state == RemoteFolderMarkState.Partly -> stringResource(R.string.remote_folders_some_left_out)
                        selection.hasChosenInside(path) -> stringResource(R.string.remote_folders_some_chosen)
                        else -> null
                    },
                    if (hidden) stringResource(R.string.remote_hidden_mark) else null,
                )
            if (details.isNotEmpty()) {
                Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (album != null) {
            IconButton(onClick = onRename) { Icon(GalleryIcons.Edit, stringResource(R.string.remote_albums_change_name, album.name)) }
        }
        if (onOpen != null) Icon(GalleryIcons.ChevronForward, null, Modifier.padding(12.dp))
    }
}

/** Chooses the folder where photos go, for moving them. */
@Composable
fun RemoteDestinationContent(
    serverName: String,
    root: RemotePath,
    start: RemotePath,
    read: RemoteFolderReader,
    onShowHidden: (Boolean) -> Unit,
    count: Int,
    onBack: () -> Unit,
    onChoose: (RemotePath) -> Unit,
    modifier: Modifier = Modifier,
    onCheckIdentity: () -> Unit = {},
) {
    val picker = remember { RemoteFolderPicker(start) }
    val folder = picker.folder
    fun up() = folder.parent?.takeIf { root.contains(it) }?.let(picker::goUp)
    BackHandler { if (!picker.stay()) if (folder != root) up() else onBack() }
    SetupScaffold(
        title = pluralStringResource(R.plurals.remote_albums_move_title, count, count),
        onBack = onBack,
        modifier = modifier,
        action = stringResource(R.string.remote_albums_move_here) to { onChoose(folder) },
        actionEnabled = folder != start,
    ) { padding ->
        FolderPickerList(serverName, picker, read, onShowHidden, padding, onUp = { up() }, canGoUp = folder != root, onCheckIdentity = onCheckIdentity) { path, hidden ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { picker.open(path) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(GalleryIcons.Folder, null, Modifier.padding(horizontal = 12.dp))
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(path.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (hidden) {
                        Text(
                            stringResource(R.string.remote_hidden_mark),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(GalleryIcons.ChevronForward, null, Modifier.padding(12.dp))
            }
        }
    }
}

@Composable
private fun FolderPickerList(
    serverName: String,
    picker: RemoteFolderPicker,
    read: RemoteFolderReader,
    onShowHidden: (Boolean) -> Unit,
    padding: PaddingValues,
    onUp: () -> Unit,
    canGoUp: Boolean = picker.folder.segments.isNotEmpty(),
    onCheckIdentity: () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    openFolder: (@Composable () -> Unit)? = null,
    /** Folders that are listed although they are hidden and the switch is off. */
    always: (RemotePath) -> Boolean = { false },
    /** The order of the folders inside the open one. Asked each time a folder is shown, and not again while it stays: rows never move while choosing. */
    arrange: (RemotePath, List<RemoteFolderChoice>) -> List<RemoteFolderChoice> = { _, folders -> folders },
    row: @Composable (RemotePath, hidden: Boolean) -> Unit,
) {
    val folder = picker.folder
    // The same value as in the albums of this server: it is one setting, wherever it is changed.
    var showHidden by remember { mutableStateOf(false) }
    val currentArrange by rememberUpdatedState(arrange)
    val currentRead by rememberUpdatedState(read)
    val list = rememberLazyListState()
    val headRows = if (header == null) 2 else 3
    fun inSight(shown: RemoteFolderPicker.Shown) = shown.folders.filter { !it.hidden || showHidden || always(shown.folder.child(it.name)) }
    LaunchedEffect(picker.turn) {
        picker.read(
            read = { path ->
                val choices = currentRead(path)
                showHidden = choices.showHidden
                currentArrange(path, choices.folders)
            },
            place = { RemoteFolderPicker.Place(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset) },
            rowOf = { shown, path ->
                headRows + (if (openFolder == null) 0 else 1) + inSight(shown).indexOfFirst { shown.folder.child(it.name) == path }
            },
            move = { list.requestScrollToItem(it.row, it.offset) },
        )
    }
    // What the list has left under the rows that are always there.
    val free by remember(list, headRows) {
        derivedStateOf {
            val info = list.layoutInfo
            val top = info.visibleItemsInfo.lastOrNull { it.index < headRows }?.let { it.offset + it.size } ?: 0
            top.coerceAtLeast(0) to (info.viewportEndOffset - info.afterContentPadding - top).coerceAtLeast(0)
        }
    }
    val density = LocalDensity.current
    val shownNow = picker.shown
    val failure = picker.failure
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().testTag("remote-folders"), list, contentPadding = padding) {
                header?.let { item { it() } }
                item {
                    Surface(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        shape = GalleryShapes.Card,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(GalleryIcons.Server, null)
                            Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp)) {
                                Text(serverName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    folder.toString(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.StartEllipsis,
                                )
                            }
                            IconButton(onClick = onUp, enabled = canGoUp) {
                                Icon(GalleryIcons.FolderUp, stringResource(R.string.remote_albums_folder_up))
                            }
                        }
                    }
                }
                item {
                    GallerySwitchSettingRow(
                        title = stringResource(R.string.remote_hidden_show),
                        checked = showHidden,
                        onCheckedChange = {
                            showHidden = it
                            onShowHidden(it)
                        },
                        modifier = Modifier.testTag("remote-show-hidden"),
                    )
                }
                if (shownNow == null) {
                    // Nothing to keep on screen yet: the message has the free space for itself.
                    if (failure != null || picker.waiting) {
                        item {
                            Box(Modifier.fillMaxWidth().heightIn(min = with(density) { free.second.toDp() }), contentAlignment = Alignment.Center) {
                                if (failure != null) {
                                    GalleryErrorState(
                                        title = stringResource(R.string.remote_albums_open_failed),
                                        body = problemText(failure.problem),
                                        retryLabel = stringResource(retryText(failure.problem)),
                                        onRetry = if (failure.problem.isIdentity) onCheckIdentity else picker::retry,
                                    )
                                } else {
                                    GalleryLoadingState(
                                        stringResource(R.string.remote_albums_connecting, serverName),
                                        stringResource(R.string.remote_albums_connecting_body),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val shown = inSight(shownNow)
                    openFolder?.let { item(key = "open") { it() } }
                    items(shown, key = { "folder:${it.name}" }) { row(folder.child(it.name), it.hidden) }
                    if (shown.isEmpty()) {
                        val text = if (shownNow.folders.isEmpty()) R.string.remote_albums_no_subfolders else R.string.remote_hidden_only
                        item { GalleryInlineEmpty(stringResource(text), icon = GalleryIcons.Folder) }
                    }
                }
            }
            if (picker.waiting && shownNow != null) {
                Box(
                    Modifier.fillMaxSize().padding(top = with(density) { (list.layoutInfo.beforeContentPadding + free.first).toDp() }),
                    contentAlignment = Alignment.Center,
                ) { OpeningSign(stringResource(R.string.remote_albums_connecting, serverName)) }
            }
        }
        // Under the list, which stays as it was.
        if (failure != null && shownNow != null) {
            OpenFailedNotice(failure, if (failure.problem.isIdentity) onCheckIdentity else picker::retry)
        }
    }
}

@Composable
private fun OpeningSign(description: String) {
    Surface(
        Modifier.size(72.dp).testTag("remote-folder-waiting").semantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shadowElevation = 3.dp,
    ) {
        Box(contentAlignment = Alignment.Center) { GalleryLoadingIndicator(Modifier.size(48.dp), color = LocalContentColor.current) }
    }
}

@Composable
private fun OpenFailedNotice(failure: RemoteFolderPicker.Failure, onRetry: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("remote-folder-failed").semantics { liveRegion = LiveRegionMode.Polite },
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(stringResource(R.string.remote_albums_open_failed), style = MaterialTheme.typography.titleSmall)
                Text(
                    failure.folder.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
                Text(problemText(failure.problem), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onRetry, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
                Text(stringResource(retryText(failure.problem)))
            }
        }
    }
}

@Composable
private fun StepTitle(text: String, step: Int, steps: Int) {
    Column {
        GalleryStepProgress(stringResource(R.string.remote_albums_step, step, steps), step, steps)
        Text(
            text,
            Modifier.padding(top = 20.dp, bottom = 16.dp),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun SetupScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier,
    note: String? = null,
    action: Pair<String, () -> Unit>?,
    actionEnabled: Boolean = true,
    content: @Composable (PaddingValues) -> Unit,
) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        GalleryTopAppBar(
            title = title,
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.remote_albums_back),
        )
        Box(Modifier.weight(1f).widthIn(max = 640.dp)) { content(PaddingValues(horizontal = 16.dp, vertical = 8.dp)) }
        if (action != null) {
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(
                    Modifier.navigationBarsPadding().padding(16.dp).widthIn(max = 608.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium)
                    Button(
                        onClick = action.second,
                        enabled = actionEnabled,
                        modifier = Modifier.widthIn(max = 608.dp).fillMaxWidth().heightIn(min = 48.dp).testTag("remote-setup-next"),
                    ) {
                        Text(action.first, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
