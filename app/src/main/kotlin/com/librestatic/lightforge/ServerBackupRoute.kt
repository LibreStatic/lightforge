package com.librestatic.lightforge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupContent
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupController
import com.librestatic.lightforge.feature.scheduledbackup.R as BackupR
import com.librestatic.lightforge.feature.scheduledbackup.ServerConnectContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerFolderContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerHistoryContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerHomeActions
import com.librestatic.lightforge.feature.scheduledbackup.ServerHomeContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerIdentityContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerPickContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerPicture
import com.librestatic.lightforge.feature.scheduledbackup.ServerPlanContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerRestoreContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerRestoreDaysContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerRestoring
import com.librestatic.lightforge.feature.scheduledbackup.ServerRestoringContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerSettingsChoice
import com.librestatic.lightforge.feature.scheduledbackup.ServerSettingsChoiceDialog
import com.librestatic.lightforge.feature.scheduledbackup.ServerSettingsContent
import com.librestatic.lightforge.feature.scheduledbackup.ServerSetupSteps
import com.librestatic.lightforge.feature.scheduledbackup.ServerWelcomeContent

/** "Copies on your server": which screen is shown and what each of them can do. */
@Composable
internal fun ServerBackupRoute(controller: RemoteBackupController, onBack: () -> Unit, onOpenLocalTask: (String) -> Unit) {
    val model = viewModel<ServerBackupModel>()
    LaunchedEffect(controller) { model.attach(controller) }
    val screen by model.screen.collectAsState()
    val servers by model.servers.collectAsState()
    val current by model.current.collectAsState()
    when (screen) {
        ServerScreen.Connect,
        ServerScreen.Identity,
        ServerScreen.Folder,
        ServerScreen.Plan -> ServerSteps(model, screen)
        ServerScreen.Older -> RemoteBackupContent(controller, model::home, onOpenLocalTask)
        else -> {
            val all = servers ?: return
            val server = current
            if (all.isEmpty() || server == null) ServerWelcomeContent(onBack, model::add)
            else ServerScreens(model, controller, screen, all, server, onBack)
        }
    }
}

@Composable
internal fun ServerSteps(
    model: ServerBackupModel,
    screen: ServerScreen,
    title: String = stringResource(BackupR.string.server_title),
    steps: Int = ServerSetupSteps,
) {
    val setup by model.setup.collectAsState()
    val albums by model.albums.collectAsState()
    val pickKey = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::pickedKey) }
    val location = rememberLocationGate()
    val profile = setup.profile
    when {
        screen == ServerScreen.Identity && profile != null ->
            ServerIdentityContent(
                profile,
                setup.code,
                model::confirmIdentity,
                model::rejectIdentity,
                model::back,
                title = title,
                steps = steps,
                changed = setup.code != null && setup.editing?.let { it.trustedHostKey != null && it.host == profile.host && it.port == profile.port } == true,
            )
        screen == ServerScreen.Folder && profile != null ->
            ServerFolderContent(
                serverName = profile.name,
                state = setup.folder,
                inSteps = !setup.folderOnly,
                onOpen = { model.browse(it) },
                onCreate = model::createFolder,
                onRetry = { model.browse(setup.folder.path) },
                onUse = model::useFolder,
                onBack = model::back,
            )
        screen == ServerScreen.Plan && profile != null ->
            ServerPlanContent(
                serverName = profile.name,
                folder = setup.folder.path.joinToString(" / "),
                schedule = setup.schedule,
                albums = albums,
                onChange = model::plan,
                // The place of each photo needs a permission; the copies begin whatever the answer is.
                onStart = { location.run(model::start) },
                onBack = model::back,
            )
        else ->
            ServerConnectContent(
                protocols = RemoteProtocol.entries,
                editing = setup.editing,
                draft = setup.draft,
                keyName = setup.keyName,
                busy = setup.busy,
                problem = setup.problem,
                onPickKey = { pickKey.launch(arrayOf("*/*")) },
                onConnect = model::connect,
                onBack = model::back,
                title = title,
                refusal = setup.refusal,
                steps = steps,
            )
    }
}

@Composable
private fun ServerScreens(
    model: ServerBackupModel,
    controller: RemoteBackupController,
    screen: ServerScreen,
    servers: List<com.librestatic.lightforge.feature.scheduledbackup.ServerSummary>,
    server: com.librestatic.lightforge.feature.scheduledbackup.ServerSummary,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val sync = viewModel<GalleryViewModel>().ownSyncController
    val remove = { model.remove { id -> sync.jobs.value.any { it.profile.id == id } } }
    val picture: ServerPicture = { copy, modifier ->
        ServerPicturePlate(copy.remoteName, copy.isVideo, modifier) { model.picture(copy) }
    }
    when (screen) {
        ServerScreen.Settings -> {
            val albums by model.albums.collectAsState()
            val gallery = viewModel<GalleryViewModel>()
            val settings by gallery.gallerySettings.collectAsState()
            // Without it there is nothing to copy, and the person has just asked for audio.
            val access = rememberAudioAccess(gallery.permissions, gallery::onPermissionRequestResult)
            ServerSettingsContent(
                servers = servers,
                current = server,
                folder = RemotePath.parse(server.profile.root).segments.joinToString(" / "),
                albums = albums,
                onChooseServer = model::choose,
                onEditServer = model::edit,
                onChangeFolder = model::changeFolder,
                onChange = model::change,
                onAddServer = model::add,
                onRemove = remove,
                onBack = model::home,
                includeAudio = settings.audio.includeInBackups,
                onIncludeAudioChange = { on ->
                    gallery.updateGallerySettings { it.copy(audio = it.audio.copy(includeInBackups = on)) }
                    if (on && !access.granted) access.request()
                },
            )
        }
        ServerScreen.History -> {
            val stores = remember { ScheduledBackupStores.of(context) }
            val runs by remember(server.profile.id) { stores.history(server.profile.id).runs }.collectAsState()
            ServerHistoryContent(servers, server, runs, model::choose, model::edit, model::home)
        }
        ServerScreen.Days -> {
            val contents by model.contents.collectAsState()
            val gallery = viewModel<GalleryViewModel>()
            var choosing by remember(server.profile.id) { mutableStateOf(false) }
            var choices by remember(server.profile.id) { mutableStateOf<List<ServerSettingsChoice>?>(null) }
            val restore = { name: String -> gallery.importSettingsText { model.readSettings(name) } }
            val files = contents.settings
            if (choosing) {
                LaunchedEffect(files) {
                    val found = model.settingsChoices(files)
                    if (found.size > 1) {
                        choices = found
                    } else {
                        // With one readable file there is nothing to choose; with none, the import says what is wrong.
                        choosing = false
                        (found.firstOrNull()?.file ?: files.firstOrNull())?.let { restore(it.name) }
                    }
                }
                ServerSettingsChoiceDialog(
                    choices,
                    onChoose = {
                        choosing = false
                        restore(it)
                    },
                    onDismiss = { choosing = false },
                )
            }
            ServerRestoreDaysContent(
                servers = servers,
                current = server,
                days = contents.days,
                problem = contents.problem,
                picture = picture,
                onChooseServer = model::choose,
                onOpen = model::openDay,
                onRetry = { model.readServer() },
                onBack = model::home,
                onOlderCopies = { model.open(ServerScreen.Older) }.takeIf { contents.older },
                onRestoreSettings =
                    files.takeIf { it.isNotEmpty() }?.let {
                        {
                            val only = it.singleOrNull()
                            if (only != null) {
                                restore(only.name)
                            } else {
                                choices = null
                                choosing = true
                            }
                        }
                    },
            )
        }
        ServerScreen.Day -> {
            val day by model.day.collectAsState()
            var folder by rememberSaveable { mutableStateOf<Uri?>(null) }
            val pickFolder =
                rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                    if (uri != null) {
                        // Kept, because the files can still be arriving after the app is closed.
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                        }
                        folder = uri
                    }
                }
            day?.let { opened ->
                ServerRestoreContent(
                    serverName = server.profile.name,
                    day = opened,
                    folderName = folder?.let(::folderName),
                    picture = picture,
                    onPickFolder = { pickFolder.launch(null) },
                    onRestore = { copies, toFolder -> model.restore(copies, folder.takeIf { toFolder }) },
                    onBack = model::back,
                )
            }
        }
        ServerScreen.Restoring ->
            ServerRestoringContent(server.restoring ?: ServerRestoring(running = true), model::stopRestoring, model::home)
        ServerScreen.Pick -> {
            val photos by model.photos.collectAsState()
            ServerPickContent(
                servers = servers,
                current = server,
                photos = photos,
                picture = { photo, modifier -> ServerPicturePlate(photo.id, photo.isVideo, modifier) { model.pictures.onPhone(photo) } },
                onChooseServer = model::choose,
                onCopy = model::copyChosen,
                onBack = model::home,
            )
        }
        else -> {
            val tasks by controller.tasks.collectAsState()
            val granted = locationGranted()
            val location = rememberLocationGate()
            ServerHomeContent(
                servers = servers,
                current = server,
                actions =
                    ServerHomeActions(
                        onBack = onBack,
                        onChooseServer = model::choose,
                        onAddServer = model::add,
                        onCopyNow = model::copyNow,
                        onPause = { model.stop(pause = true) },
                        onCancelCopy = { model.stop(pause = false) },
                        onUpdateAccess = model::edit,
                        onReviewIdentity = model::reviewIdentity,
                        onAllowNetwork = model::copyNow,
                        onRestore = { model.open(ServerScreen.Days) },
                        onRestoreProgress = { model.open(ServerScreen.Restoring) },
                        onSettings = { model.open(ServerScreen.Settings) },
                        onCopyChosen = { model.open(ServerScreen.Pick) },
                        onHistory = { model.open(ServerScreen.History) },
                        onRemove = remove,
                        onChangeFolder = model::changeFolder,
                        onAllowLocation =
                            {
                                location.run {
                                    // Refused for good: the system no longer asks, so it is allowed in its settings.
                                    if (!context.hasLocationAccess()) {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                            }
                                .takeIf { !granted },
                        onOlderCopies = { model.open(ServerScreen.Older) }.takeIf { tasks.isNotEmpty() },
                    ),
            )
        }
    }
}

private fun android.content.Context.hasLocationAccess() =
    checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

@Composable
private fun rememberLocationGate(): LocationAccessGate {
    val context = LocalContext.current
    val gate = remember { LocationAccessGate { context.hasLocationAccess() } }
    LocationAccessLauncher(gate)
    return gate
}

/** Asked again on return, because it can be changed in the settings of the phone. */
@Composable
private fun locationGranted(): Boolean {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(context.hasLocationAccess()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) granted = context.hasLocationAccess() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return granted
}

private fun folderName(tree: Uri): String =
    runCatching { DocumentsContract.getTreeDocumentId(tree).substringAfter(':').trimEnd('/').substringAfterLast('/') }
        .getOrNull()
        ?.ifBlank { null } ?: tree.lastPathSegment.orEmpty()
