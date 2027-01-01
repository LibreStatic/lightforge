package com.librestatic.lightforge

import android.net.Uri
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PickerLogTag = "RepairVideoPicker"

private enum class RepairScene { Root, Local, Server }

private sealed interface ConnectionsUi {
    data object Loading : ConnectionsUi

    data object Failed : ConnectionsUi

    data class Loaded(val profiles: List<RemoteProfile>) : ConnectionsUi
}

private sealed interface LocalUi {
    data object Loading : LocalUi

    data object Permission : LocalUi

    data object Failed : LocalUi

    data class Loaded(val folders: List<RepairLocalFolder>) : LocalUi
}

private sealed interface RemoteUi {
    data object Loading : RemoteUi

    data object Failed : RemoteUi

    data class Loaded(val connectionId: String, val path: RemotePath, val folder: RepairRemoteFolder) : RemoteUi
}

/**
 * Material 3 dialog to choose another MP4 for repairing [original]. It browses local folders and the servers
 * that are already set up, skips [original] and the private album, and hands [onPick] either a MediaStore URI
 * or the address of a server video that is ready for the app's own video reader and for the content resolver.
 * [onDismiss] runs when the person cancels; a pick only calls [onPick].
 */
@Composable
internal fun RepairVideoPicker(
    original: Uri,
    onPick: (Uri) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val engine = remember(appContext) { (appContext as? RemoteAlbumsHost)?.remoteAlbums }

    var scene by remember { mutableStateOf(RepairScene.Root) }

    // The configured servers, read once and on retry.
    var connectionsReload by remember { mutableIntStateOf(0) }
    var connectionsUi by remember { mutableStateOf<ConnectionsUi>(ConnectionsUi.Loading) }
    LaunchedEffect(engine, connectionsReload) {
        if (engine == null) {
            connectionsUi = ConnectionsUi.Loaded(emptyList())
            return@LaunchedEffect
        }
        connectionsUi = ConnectionsUi.Loading
        connectionsUi =
            try {
                ConnectionsUi.Loaded(withContext(Dispatchers.IO) { engine.connections() })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(PickerLogTag, "Could not read saved servers", error)
                ConnectionsUi.Failed
            }
    }

    // Local MP4s, grouped by folder.
    var localReload by remember { mutableIntStateOf(0) }
    var localUi by remember { mutableStateOf<LocalUi>(LocalUi.Loading) }
    var localFolder by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(scene, localReload) {
        if (scene != RepairScene.Local) return@LaunchedEffect
        localUi = LocalUi.Loading
        localUi =
            try {
                LocalUi.Loaded(withContext(Dispatchers.IO) { readLocalMp4Videos(appContext, original) })
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                Log.w(PickerLogTag, "No permission to read local videos", error)
                LocalUi.Permission
            } catch (error: Exception) {
                Log.w(PickerLogTag, "Could not read local videos", error)
                LocalUi.Failed
            }
    }

    // The open folder of a server. Null means that the starting folder is still being looked up.
    var remoteReload by remember { mutableIntStateOf(0) }
    var remoteConnectionId by remember { mutableStateOf<String?>(null) }
    var remoteServerName by remember { mutableStateOf("") }
    var remoteStart by remember { mutableStateOf<RemotePath?>(null) }
    var remotePath by remember { mutableStateOf<RemotePath?>(null) }
    var remoteUi by remember { mutableStateOf<RemoteUi>(RemoteUi.Loading) }
    LaunchedEffect(scene, remoteConnectionId, remotePath, remoteReload) {
        if (scene != RepairScene.Server) return@LaunchedEffect
        val connectionId = remoteConnectionId ?: return@LaunchedEffect
        val activeEngine = engine
        if (activeEngine == null) {
            remoteUi = RemoteUi.Failed
            return@LaunchedEffect
        }
        val path = remotePath
        if (path == null) {
            remoteUi = RemoteUi.Loading
            try {
                val start = firstFolderForPicker(activeEngine, connectionId)
                remoteStart = start
                remotePath = start
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(PickerLogTag, "Could not open server root", error)
                remoteUi = RemoteUi.Failed
            }
            return@LaunchedEffect
        }
        remoteUi = RemoteUi.Loading
        remoteUi =
            try {
                val folder = readRemoteFolderForPicker(activeEngine, connectionId, path, original, appContext)
                RemoteUi.Loaded(connectionId, path, folder)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(PickerLogTag, "Could not read server folder", error)
                RemoteUi.Failed
            }
    }

    fun navigateRemote(to: RemotePath) {
        val root = remoteStart
        remoteUi = RemoteUi.Loading
        remotePath = if (root != null && !root.contains(to)) root else to
    }

    fun goUp() {
        when (scene) {
            RepairScene.Root -> Unit
            RepairScene.Local -> {
                if (localFolder != null) localFolder = null else scene = RepairScene.Root
            }
            RepairScene.Server -> {
                val start = remoteStart
                val path = remotePath
                if (start != null && path != null && path != start) {
                    val parent = path.parent
                    navigateRemote(if (parent != null && start.contains(parent)) parent else start)
                } else {
                    scene = RepairScene.Root
                    remoteConnectionId = null
                    remoteServerName = ""
                    remoteStart = null
                    remotePath = null
                    remoteUi = RemoteUi.Loading
                }
            }
        }
    }

    val title =
        when (scene) {
            RepairScene.Root -> stringResource(R.string.repair_picker_title)
            RepairScene.Local -> {
                val folder = localFolder
                when {
                    folder == null -> stringResource(R.string.repair_picker_local)
                    folder.isEmpty() -> stringResource(R.string.repair_picker_other_folder)
                    else -> folder
                }
            }
            RepairScene.Server ->
                if (remoteServerName.isEmpty()) stringResource(R.string.repair_picker_server) else remoteServerName
        }
    val backLabel = stringResource(R.string.repair_picker_back)
    val shownRemote =
        when (val current = remoteUi) {
            is RemoteUi.Loaded ->
                if (current.connectionId == remoteConnectionId && current.path == remotePath) current else RemoteUi.Loading
            else -> current
        }

    AlertDialog(
        onDismissRequest = { if (scene == RepairScene.Root) onDismiss() else goUp() },
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (scene != RepairScene.Root) {
                    IconButton(onClick = { goUp() }) {
                        Icon(GalleryIcons.Back, contentDescription = backLabel)
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                Text(
                    text = stringResource(R.string.repair_picker_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (scene == RepairScene.Server) {
                    val path = remotePath
                    if (path != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = path.toString().ifEmpty { "/" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    when (scene) {
                        RepairScene.Root ->
                            RootContent(
                                connections = connectionsUi,
                                onLocal = {
                                    localFolder = null
                                    localUi = LocalUi.Loading
                                    scene = RepairScene.Local
                                },
                                onServer = { profile ->
                                    remoteConnectionId = profile.id
                                    remoteServerName = profile.name
                                    remoteStart = null
                                    remotePath = null
                                    remoteUi = RemoteUi.Loading
                                    scene = RepairScene.Server
                                },
                                onRetryConnections = { connectionsReload++ },
                            )
                        RepairScene.Local ->
                            LocalContent(
                                state = localUi,
                                folder = localFolder,
                                onFolder = { localFolder = it },
                                onPick = onPick,
                                onRetry = { localReload++ },
                            )
                        RepairScene.Server ->
                            ServerContent(
                                state = shownRemote,
                                onOpenFolder = { parent, name -> navigateRemote(parent.child(name)) },
                                onPick = { ref ->
                                    val activeEngine = engine
                                    if (activeEngine != null) {
                                        activeEngine.show(ref)
                                        val known = activeEngine.known(ref.key)
                                        if (known != null && known == ref) {
                                            onPick(RemoteMediaProvider.uri(appContext, known))
                                        }
                                    }
                                },
                                onRetry = { remoteReload++ },
                            )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.repair_picker_cancel))
            }
        },
    )
}

@Composable
private fun RootContent(
    connections: ConnectionsUi,
    onLocal: () -> Unit,
    onServer: (RemoteProfile) -> Unit,
    onRetryConnections: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxWidth()) {
        item(key = "local") {
            PickerRow(
                icon = GalleryIcons.Storage,
                title = stringResource(R.string.repair_picker_local),
                trailingChevron = true,
                onClick = onLocal,
            )
        }
        item(key = "servers-header") {
            SectionLabel(stringResource(R.string.repair_picker_servers))
        }
        when (connections) {
            ConnectionsUi.Loading -> {
                item(key = "servers-loading") {
                    InlineLoading(stringResource(R.string.repair_picker_loading_servers))
                }
            }
            ConnectionsUi.Failed -> {
                item(key = "servers-failed") {
                    PickerMessage(
                        text = stringResource(R.string.repair_picker_servers_error),
                        actionLabel = stringResource(R.string.repair_picker_retry),
                        onAction = onRetryConnections,
                    )
                }
            }
            is ConnectionsUi.Loaded -> {
                if (connections.profiles.isEmpty()) {
                    item(key = "servers-empty") {
                        Text(
                            text = stringResource(R.string.repair_picker_no_servers),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    items(connections.profiles, key = { it.id }) { profile ->
                        PickerRow(
                            icon = GalleryIcons.Server,
                            title = profile.name,
                            subtitle = profile.protocol.name,
                            trailingChevron = true,
                            onClick = { onServer(profile) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalContent(
    state: LocalUi,
    folder: String?,
    onFolder: (String) -> Unit,
    onPick: (Uri) -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        LocalUi.Loading -> PickerLoading(stringResource(R.string.repair_picker_loading))
        LocalUi.Permission ->
            PickerMessage(
                text = stringResource(R.string.repair_picker_permission),
                actionLabel = stringResource(R.string.repair_picker_retry),
                onAction = onRetry,
            )
        LocalUi.Failed ->
            PickerMessage(
                text = stringResource(R.string.repair_picker_local_error),
                actionLabel = stringResource(R.string.repair_picker_retry),
                onAction = onRetry,
            )
        is LocalUi.Loaded -> {
            if (state.folders.isEmpty()) {
                PickerMessage(stringResource(R.string.repair_picker_empty_local))
            } else if (folder == null) {
                LocalFolderList(state.folders, onFolder)
            } else {
                val selected = state.folders.firstOrNull { it.path == folder }
                if (selected == null || selected.videos.isEmpty()) {
                    PickerMessage(stringResource(R.string.repair_picker_empty_folder))
                } else {
                    LocalVideoList(selected.videos, onPick)
                }
            }
        }
    }
}

@Composable
private fun LocalFolderList(folders: List<RepairLocalFolder>, onFolder: (String) -> Unit) {
    val other = stringResource(R.string.repair_picker_other_folder)
    LazyColumn(Modifier.fillMaxWidth()) {
        items(folders, key = { "local-folder:" + it.path }) { folder ->
            val count = folder.videos.size
            PickerRow(
                icon = GalleryIcons.Folder,
                title = folder.path.ifEmpty { other },
                subtitle = pluralStringResource(R.plurals.repair_picker_video_count, count, count),
                trailingChevron = true,
                onClick = { onFolder(folder.path) },
            )
        }
    }
}

@Composable
private fun LocalVideoList(videos: List<RepairLocalVideo>, onPick: (Uri) -> Unit) {
    LazyColumn(Modifier.fillMaxWidth()) {
        items(videos, key = { it.uri.toString() }) { video ->
            PickerRow(
                icon = GalleryIcons.Video,
                title = video.name,
                onClick = { onPick(video.uri) },
            )
        }
    }
}

@Composable
private fun ServerContent(
    state: RemoteUi,
    onOpenFolder: (RemotePath, String) -> Unit,
    onPick: (RemoteMediaRef) -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        RemoteUi.Loading -> PickerLoading(stringResource(R.string.repair_picker_loading_folder))
        RemoteUi.Failed ->
            PickerMessage(
                text = stringResource(R.string.repair_picker_remote_error),
                actionLabel = stringResource(R.string.repair_picker_retry),
                onAction = onRetry,
            )
        is RemoteUi.Loaded -> {
            val folder = state.folder
            if (folder.folders.isEmpty() && folder.videos.isEmpty() && !folder.truncated) {
                PickerMessage(stringResource(R.string.repair_picker_empty_folder))
            } else {
                val truncatedText = stringResource(R.string.repair_picker_truncated)
                LazyColumn(Modifier.fillMaxWidth()) {
                    if (folder.truncated) {
                        item(key = "remote-truncated") {
                            Text(
                                text = truncatedText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                        }
                    }
                    items(folder.folders, key = { "remote-folder:" + it }) { name ->
                        PickerRow(
                            icon = GalleryIcons.Folder,
                            title = name,
                            trailingChevron = true,
                            onClick = { onOpenFolder(state.path, name) },
                        )
                    }
                    items(folder.videos, key = { "remote-video:" + it.key }) { ref ->
                        PickerRow(
                            icon = GalleryIcons.Video,
                            title = ref.name,
                            onClick = { onPick(ref) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailingChevron: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailingChevron) {
            Icon(
                imageVector = GalleryIcons.ChevronForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun InlineLoading(label: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PickerLoading(label: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PickerMessage(
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
