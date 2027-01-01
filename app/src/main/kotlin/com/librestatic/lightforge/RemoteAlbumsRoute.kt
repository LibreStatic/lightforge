package com.librestatic.lightforge

import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.res.pluralStringResource
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.util.Log
import androidx.compose.animation.EnterExitState
import androidx.compose.runtime.CompositionLocalProvider
import com.librestatic.lightforge.core.designsystem.HideNavigationPanel
import com.librestatic.lightforge.core.designsystem.ShowNavigationPanelFor
import com.librestatic.lightforge.core.designsystem.navigationPanelSideSpace
import com.librestatic.lightforge.feature.viewer.R as ViewerR
import kotlinx.coroutines.CancellationException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.designsystem.GalleryAnimatedContent
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.collections.RemoteAlbumCard
import com.librestatic.lightforge.feature.collections.RemoteAlbumSection
import com.librestatic.lightforge.feature.folders.ServerFolderSection
import com.librestatic.lightforge.feature.folders.ServerFolderUi
import com.librestatic.lightforge.feature.photos.rememberTimelineDensityState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.feature.remotealbums.RemoteTreeState
import com.librestatic.lightforge.feature.remotealbums.R as RemoteR
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbum
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumFrame
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumMode
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumView
import com.librestatic.lightforge.feature.remotealbums.remoteAllFoldersView
import com.librestatic.lightforge.feature.remotealbums.remoteFolderView
import com.librestatic.lightforge.feature.remotealbums.remoteLibraryView
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsController
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsData
import com.librestatic.lightforge.feature.remotealbums.RemoteDestinationContent
import com.librestatic.lightforge.feature.remotealbums.RemoteDialog
import com.librestatic.lightforge.feature.remotealbums.RemoteDialogs
import com.librestatic.lightforge.feature.remotealbums.RemoteEvent
import com.librestatic.lightforge.feature.remotealbums.RemoteFolderActions
import com.librestatic.lightforge.feature.remotealbums.RemoteFolderEntry
import com.librestatic.lightforge.feature.remotealbums.RemoteFolderState
import com.librestatic.lightforge.feature.remotealbums.RemoteFoldersContent
import com.librestatic.lightforge.feature.remotealbums.RemoteIdentityContent
import androidx.activity.compose.BackHandler
import com.librestatic.lightforge.feature.remotealbums.RemoteLibraryState
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.remotealbums.RemoteScreen
import com.librestatic.lightforge.feature.remotealbums.RemoteScope
import com.librestatic.lightforge.feature.remotealbums.RemoteStatisticsDialog
import com.librestatic.lightforge.feature.remotealbums.RemoteServerContent
import com.librestatic.lightforge.feature.remotealbums.RemoteServerOverrides
import com.librestatic.lightforge.feature.remotealbums.RemoteServerSettingsContent
import com.librestatic.lightforge.feature.remotealbums.albumCheckText
import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.feature.remotealbums.RemoteSettingsContent
import com.librestatic.lightforge.feature.remotealbums.RemoteTransferCard
import com.librestatic.lightforge.feature.remotealbums.firstScreen
import com.librestatic.lightforge.feature.remotealbums.publicMimeType
import com.librestatic.lightforge.feature.remotealbums.remoteProblemText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable internal fun rememberRemoteAlbumsViewModel(): RemoteAlbumsViewModel = viewModel()

/** The card for all the albums at once; the ones of the albums have their own names. */
private const val AllTogether = "all-together"

/** The albums from servers for the Collections home. Shows what is saved; it never connects by itself. */
@Composable
internal fun rememberRemoteAlbumSection(from: SurfaceRoute = SurfaceRoute.Root, onOpen: () -> Unit): RemoteAlbumSection {
    val model = rememberRemoteAlbumsViewModel()
    val data by model.controller.data.collectAsState()
    val connections by model.controller.connections.collectAsState()
    // Also when albums appear, as after a restore: their servers came with them.
    LaunchedEffect(model, data?.albums) { model.controller.refreshConnections() }
    val added by model.controller.added.collectAsState()
    val albums = data?.albums.orEmpty()
    val checks by model.engine.albumChecks.collectAsState()
    val saved by
        produceState(albums.map { it.card(connections, model, null) }, albums, connections) {
            value =
                withContext(Dispatchers.IO) {
                    albums.map { it.card(connections, model, model.engine.cover(it.connectionId, it.path, mayRead = false)) }
                }
        }
    // What is wrong with a restored album stands where its server is named.
    val keyFileAlbums =
        albums.filter { album -> connections.any { it.id == album.connectionId && it.authKind == RemoteAuthKind.PRIVATE_KEY } }
            .mapTo(HashSet()) { it.id }
    val cards = saved.map { card -> albumCheckText(checks[card.id], card.id in keyFileAlbums)?.let { card.copy(serverName = it) } ?: card }
    val loaded = data != null && (albums.isEmpty() || cards.isNotEmpty())
    val all = if (cards.size < 2) null else RemoteAlbumCard(
        id = AllTogether,
        title = stringResource(RemoteR.string.remote_together_title),
        serverName = pluralStringResource(RemoteR.plurals.remote_together_albums, cards.size, cards.size),
        cover = cards.firstNotNullOfOrNull { it.cover },
    )
    return remember(cards, all, model, connections, loaded, added) {
        RemoteAlbumSection(
            albums = listOfNotNull(all) + cards,
            covers = model.engine.tiles.loader,
            onOpen = { card ->
                val screen = if (card.id == AllTogether) RemoteScreen.Joined(null) else albums.firstOrNull { it.id == card.id }?.firstScreen()
                if (screen != null) {
                    model.open(screen, from)
                    onOpen()
                }
            },
            onAdd = {
                model.open(model.controller.firstStepOfAdding(), from)
                onOpen()
            },
            loaded = loaded,
            added = added,
            onAddedShown = model.controller::forgetAdded,
        )
    }
}

/** The same albums at the first level of the folder explorer. */
@Composable
internal fun rememberServerFolderSection(onOpen: () -> Unit): ServerFolderSection {
    val model = rememberRemoteAlbumsViewModel()
    val section = rememberRemoteAlbumSection(SurfaceRoute.DeviceFolders, onOpen)
    return remember(section) {
        ServerFolderSection(
            folders = section.albums.filter { it.id != AllTogether }.map { ServerFolderUi(it.id, it.title, it.serverName, it.cover) },
            covers = model.engine.tiles.loader,
            onOpen = { folder -> section.albums.firstOrNull { it.id == folder.id }?.let(section.onOpen) },
        )
    }
}

@Composable
internal fun rememberRemoteAlbumSettings(onOpen: () -> Unit): () -> Unit {
    val model = rememberRemoteAlbumsViewModel()
    return {
        model.open(RemoteScreen.Settings, SurfaceRoute.Settings)
        onOpen()
    }
}

private fun RemoteAlbum.card(connections: List<RemoteProfile>, model: RemoteAlbumsViewModel, cover: RemoteMediaRef?) =
    RemoteAlbumCard(
        id = id,
        title = name,
        serverName = connections.firstOrNull { it.id == connectionId }?.name.orEmpty(),
        cover = cover?.let { model.engine.tiles.media(it).mediaKey },
    )

/**
 * Every screen of remote albums. One route, wired here and not in ProductionGalleryApp, whose method is at
 * the JVM size limit.
 */
@Composable
internal fun RemoteAlbumsRoute(onClose: (SurfaceRoute) -> Unit) {
    val model = rememberRemoteAlbumsViewModel()
    val controller = model.controller
    val screens by controller.screens.collectAsState()
    val data by controller.data.collectAsState()
    val connections by controller.connections.collectAsState()
    val dialog by controller.dialog.collectAsState()
    val transfer by model.engine.transfers.state.collectAsState()
    LaunchedEffect(Unit) { controller.refreshConnections() }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        // What is on screen never gets old without anybody noticing: when the app comes back and while it is looked at.
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            controller.refreshIfOld(back = true)
            model.engine.autoLoader.setActive(true)
            try {
                while (true) {
                    withContext(Dispatchers.IO) { model.engine.cache.check() }
                    delay(60_000)
                    controller.refreshIfOld(back = false)
                }
            } finally {
                // Nothing is downloaded by itself while the app is not in front.
                model.engine.autoLoader.setActive(false)
            }
        }
    }
    // Also after Android ended the app: the route is restored but its screens are not.
    LaunchedEffect(screens.isEmpty()) { if (screens.isEmpty()) onClose(model.returnTo()) }
    val screen = screens.lastOrNull()
    val ready = data
    if (screen == null || ready == null) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    RemoteEvents(model)
    // The viewer, the destination picker and the steps to connect or set up a server use the whole window.
    HideNavigationPanel(
        dialog is RemoteDialog.MoveMedia ||
            !(screen is RemoteScreen.Folder || screen is RemoteScreen.AllFiles ||
                screen is RemoteScreen.AllFolders || screen is RemoteScreen.Joined),
    )
    ShowNavigationPanelFor(screen)
    fun serverName(id: String) = connections.firstOrNull { it.id == id }?.name.orEmpty()
    OwnStorageNetworkGate(onBack = controller::back) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            Box(Modifier.fillMaxSize()) {
                val moving = dialog as? RemoteDialog.MoveMedia
                var transferHeight by remember { mutableIntStateOf(0) }
                val covered = if (transfer == null) 0.dp else with(LocalDensity.current) { transferHeight.toDp() }
                // One key for the viewer: going from one photo to the next is its own movement.
                GalleryAnimatedContent(
                    screen,
                    Modifier.fillMaxSize(),
                    contentKey = { if (it is RemoteScreen.Viewer) "viewer" else "screens" },
                ) { shown ->
                    val settled = transition.currentState == EnterExitState.Visible && transition.targetState == EnterExitState.Visible
                    if (shown is RemoteScreen.Viewer) {
                        CompositionLocalProvider(LocalSurfaceFocusReady provides settled) { RemoteViewer(model, shown.ref, ready) }
                    } else {
                        val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                        Box(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                            if (moving != null) {
                                val ref = moving.refs.first()
                                RemoteDestinationContent(
                                    serverName = serverName(ref.connectionId),
                                    root = controller.albumOf(ref)?.path ?: RemotePath.Root,
                                    start = ref.path.parent!!,
                                    read = { controller.folderNames(ref.connectionId, it, links = false) },
                                    onShowHidden = { controller.showHidden(ref.connectionId, it) },
                                    count = moving.refs.size,
                                    onBack = controller::dismissDialog,
                                    onChoose = { controller.move(moving.refs, it) },
                                    onCheckIdentity = {
                                        controller.dismissDialog()
                                        controller.checkIdentity(ref.connectionId)
                                    },
                                )
                            } else {
                                // The folders of a server and the ways to see them are one screen, which changes what is in it by itself.
                                GalleryAnimatedContent(
                                    shown,
                                    Modifier.fillMaxSize(),
                                    contentKey = { it.albumKey() ?: it },
                                ) { RemoteScreenContent(model, it, ready, connections, ::serverName, covered) }
                            }
                        }
                    }
                }
                transfer?.let {
                    RemoteTransferCard(
                        it,
                        onCancel = model.engine.transfers::cancel,
                        onDismiss = model.engine.transfers::dismiss,
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().navigationPanelSideSpace().onSizeChanged { transferHeight = it.height },
                    )
                }
                val asked = when (screen) {
                    is RemoteScreen.Folder -> screen.connectionId
                    is RemoteScreen.AllFiles -> screen.connectionId
                    is RemoteScreen.AllFolders -> screen.connectionId
                    is RemoteScreen.ServerSettings -> screen.connectionId
                    else -> null
                }
                RemotePasswordPrompt(model, connections, asked)
                RemoteDialogs(dialog, controller, ::serverName)
                (dialog as? RemoteDialog.Statistics)?.let {
                    RemoteStatisticsDialog(model.engine.statistics, it.connectionId, it.albumId, connections, data?.albums.orEmpty(), controller::dismissDialog)
                }
            }
        }
    }
}

private fun RemoteScreen.albumKey(): String? =
    when (this) {
        is RemoteScreen.Folder -> connectionId
        is RemoteScreen.AllFiles -> connectionId
        is RemoteScreen.AllFolders -> connectionId
        else -> null
    }

@Composable
private fun RemoteScreenContent(
    model: RemoteAlbumsViewModel,
    screen: RemoteScreen,
    data: RemoteAlbumsData,
    connections: List<RemoteProfile>,
    serverName: (String) -> String,
    /** Height that a transfer under way covers at the bottom. */
    covered: Dp,
) {
    val controller = model.controller
    val album =
        when (screen) {
            is RemoteScreen.Folder -> folderView(model, screen, data, serverName(screen.connectionId), covered)
            is RemoteScreen.AllFolders -> allFoldersView(model, screen, data, serverName(screen.connectionId), covered)
            is RemoteScreen.AllFiles -> allFilesView(model, screen, data, serverName(screen.connectionId), covered)
            is RemoteScreen.Joined -> joinedView(model, screen, data, screen.connectionId?.let(serverName), covered)
            else -> null
        }
    if (album != null) return RemoteAlbumFrame(album)
    when (screen) {
        is RemoteScreen.Folder, is RemoteScreen.AllFolders, is RemoteScreen.AllFiles, is RemoteScreen.Joined -> Unit
        RemoteScreen.ChooseServer ->
            RemoteServerContent(
                connections = connections,
                sharedWithBackup = serversWithCopies(connections),
                onBack = controller::back,
                onContinue = { controller.open(RemoteScreen.ChooseFolders(it.id)) },
                onConnect = { controller.open(RemoteScreen.ConnectServer) },
            )
        RemoteScreen.ConnectServer -> RemoteConnectRoute(controller)
        is RemoteScreen.ChooseFolders -> {
            val start by produceState<RemotePath?>(null, screen) { value = controller.firstFolder(screen.connectionId) }
            val from = start
            if (from == null) {
                RemoteAlbumFrame(
                    remoteFolderView(
                        RemoteFolderState(screen.connectionId, RemotePath.Root),
                        title = serverName(screen.connectionId),
                        serverName = serverName(screen.connectionId),
                        trail = listOf(RemotePath.Root),
                        pictures = model.pictures,
                        actions = RemoteFolderActions(onBack = controller::back),
                    )
                )
            } else {
                RemoteFoldersContent(
                    serverName = serverName(screen.connectionId),
                    connectionId = screen.connectionId,
                    start = from,
                    read = { controller.folderNames(screen.connectionId, it, links = true) },
                    onShowHidden = { controller.showHidden(screen.connectionId, it) },
                    saved = data.albums.filter { it.connectionId == screen.connectionId },
                    onBack = controller::back,
                    steps = if (screen.manage) null else if (screen.justConnected) RemoteConnectSteps else 2,
                    onSave = { controller.saveFolders(screen.connectionId, it) },
                    onCheckIdentity = { controller.checkIdentity(screen.connectionId) },
                )
            }
        }
        RemoteScreen.Settings -> {
            val used by model.engine.cache.use.collectAsState()
            RemoteSettingsContent(
                data = data,
                servers = connections.filter { server -> data.albums.any { it.connectionId == server.id } },
                use = used,
                onBack = controller::back,
                onChange = controller::updateSettings,
                onAskAllowChanges = { controller.ask(RemoteDialog.AllowChanges(null)) },
                onCacheLimit = controller::setCacheLimit,
                onClear = controller::clearSaved,
                onServer = { controller.open(RemoteScreen.ServerSettings(it.id)) },
                onInPhotos = { controller.showInPhotos(null, it) },
                onSlowWhenHot = controller::setSlowWhenHot,
                onSlowWhenSaving = controller::setSlowWhenSaving,
            )
        }
        is RemoteScreen.ServerSettings -> {
            val server = connections.firstOrNull { it.id == screen.connectionId }
            if (server == null) LaunchedEffect(Unit) { if (controller.screens.value.lastOrNull() == screen) controller.back() }
            else {
                val albums = data.albums.filter { it.connectionId == server.id }
                val photos = (LocalContext.current.applicationContext as LightforgeApplication).serverPhotos
                val cut by photos.cut.collectAsState(emptySet())
                RemoteServerSettingsContent(
                    server = server,
                    general = data.settings,
                    overrides = data.overrides[server.id] ?: RemoteServerOverrides(),
                    albums = albums,
                    onBack = controller::back,
                    onChange = { controller.updateOverrides(server.id, it) },
                    onAskAllowChanges = { controller.ask(RemoteDialog.AllowChanges(server.id)) },
                    onRemoveAlbum = { controller.ask(RemoteDialog.RemoveAlbum(it)) },
                    onFolders = { controller.open(RemoteScreen.ChooseFolders(server.id, manage = true)) },
                    isInPhotos = data::isInPhotos,
                    onInPhotos = { album, shown -> controller.showInPhotos(album, shown) },
                    cutInPhotos = albums.filterTo(HashSet()) { (it.connectionId to it.path.toString()) in cut },
                    statistics = remember(model, server.id) { model.engine.statistics.history(RemoteScope(server.id)) }.collectAsState(null).value,
                    onStatistics = { controller.ask(RemoteDialog.Statistics(server.id, null)) },
                )
            }
        }
        is RemoteScreen.Viewer -> Unit
        is RemoteScreen.Identity -> {
            val identity by controller.identity.collectAsState()
            val copies = serversWithCopies(connections)
            BackHandler(onBack = controller::back)
            RemoteIdentityContent(
                serverName = serverName(screen.connectionId),
                identity = identity,
                alsoCopies = screen.connectionId in copies,
                onAccept = { controller.acceptIdentity(screen.connectionId, it) },
                onTryAgain = { controller.leaveIdentity() },
                onRefuse = controller::back,
            )
        }
    }
}

/** Connect, confirm that it is the right server and choose the folders. */
private const val RemoteConnectSteps = 3

/** The same steps as for copies, up to a server that is confirmed and saved. */
@Composable
private fun RemoteConnectRoute(controller: RemoteAlbumsController) {
    val backup by viewModel<GalleryViewModel>().remoteBackupController.collectAsState()
    val servers = backup ?: return
    // Apart from the one of "Copies on your server", which may be in the middle of something else.
    val steps = viewModel<ServerBackupModel>(key = "remote-albums")
    LaunchedEffect(servers) {
        steps.attach(servers)
        steps.connectFor { controller.serverConnected(it?.id) }
    }
    val screen by steps.screen.collectAsState()
    if (screen == ServerScreen.Home) return
    // These screens leave the system bars to whoever shows them.
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
        ServerSteps(steps, screen, title = stringResource(RemoteR.string.remote_albums_add_title), steps = RemoteConnectSteps)
    }
}

/** The ones that already hold copies or will by themselves. */
@Composable
private fun serversWithCopies(connections: List<RemoteProfile>): Set<String> {
    val context = LocalContext.current
    val found by
        produceState(emptySet<String>(), connections) {
            value =
                withContext(Dispatchers.IO) {
                    val stores = ScheduledBackupStores.of(context)
                    connections
                        .map { it.id }
                        .filter { stores.schedule(it).schedule.value.isPeriodic || stores.status(it).status.value.lastSuccessAt != null }
                        .toSet()
                }
        }
    return found
}

/** Without the folders that have nothing in them. */
@Composable
private fun rememberTree(controller: RemoteAlbumsController): RemoteTreeState? {
    val tree by controller.tree.collectAsState()
    val empty by controller.emptyFolders.collectAsState()
    return remember(tree, empty) { tree?.copy(empty = empty?.takeIf { it.connectionId == tree?.connectionId }?.inside.orEmpty()) }
}

@Composable
private fun folderView(
    model: RemoteAlbumsViewModel,
    screen: RemoteScreen.Folder,
    data: RemoteAlbumsData,
    serverName: String,
    covered: Dp,
): RemoteAlbumView {
    val controller = model.controller
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val folder by controller.folder.collectAsState()
    val shown = whileOnScreen(controller, screen, folder)
    val library by controller.libraryView.collectAsState()
    val sort by controller.sort.collectAsState()
    val selection by controller.selection.collectAsState()
    val loadAhead by model.engine.loadAhead.state.collectAsState()
    val state =
        shown?.takeIf { it.connectionId == screen.connectionId && it.path == screen.path }
            ?: RemoteFolderState(screen.connectionId, screen.path)
    val album = controller.albumOf(screen.connectionId, screen.path)
    val top = controller.rootOf(screen)
    val view by controller.folderView.collectAsState()
    val tree = rememberTree(controller)
    val empty by controller.emptyFolders.collectAsState()
    val atTop = album != null && album.path == screen.path
    val trail =
        (top.segments.size..screen.path.segments.size).map { RemotePath(screen.path.segments.take(it)) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) {
                scope.launch {
                    val files = withContext(Dispatchers.IO) { remoteUploads(context, uris) }
                    controller.upload(screen.connectionId, screen.path, files)
                }
            }
        }
    fun chosen() = controller.selection.value.toList()
    val taken by controller.taken.collectAsState()
    val servers by controller.connections.collectAsState()
    val sorts = remember(servers, state) { controller.offeredSorts(screen.connectionId, state.content?.media?.size ?: 0) }
    val place = remember(screen) { model.places[screen] }
    val smallPhotos by model.engine.autoLoader.smallPhotos.collectAsState()
    val gallery = viewModel<GalleryViewModel>()
    val onColumns = rememberGridColumnsChange(gallery)
    val playbackSettings by gallery.gallerySettings.collectAsState()
    val listPlace = "folder|${screen.connectionId}|${screen.path}"
    val choice = view.choiceAt(listPlace)
    return remoteFolderView(
        asList = choice,
        state = state,
        title = if (atTop) album!!.name else screen.path.name.ifEmpty { serverName },
        serverName = serverName,
        trail = trail,
        pictures = model.pictures,
        filters = library.filters,
        grouping = library.grouping,
        sort = sort,
        selection = selection,
        loadAhead = loadAhead,
        allowChanges = data.settingsFor(screen.connectionId).allowChanges,
        gridState = place.grid.rememberState(),
        allFolders = place.allFolders,
        densityState = place.density,
        smallPhotos = smallPhotos,
        notice = place.notice,
        bottomCover = covered,
        view = view,
        tree = tree?.takeIf { it.connectionId == screen.connectionId && it.root == top },
        treeState = model.places.list,
        rootName = data.nameOf(screen.connectionId, top, serverName),
        showHidden = data.settingsFor(screen.connectionId).showHidden,
        sorts = sorts,
        taken = taken,
        keepOtherFiles = data.settingsFor(screen.connectionId).keepOtherFiles,
        empty = empty?.of(screen.connectionId, screen.path),
        actions =
            RemoteFolderActions(
                whileSelecting = { HideMiniPlayer() },
                folderEntries = { folderEntries(controller, screen.connectionId, top, it, data, serverName) },
                onBack = controller::back,
                onRetry = controller::tryAgain,
                onOpenFolder = controller::openFolder,
                onOpenMedia = controller::show,
                onOpenSound = { tapped, sounds -> playServerAudio(context, model.engine, tapped, sounds, playbackSettings.audio.queueFolder) },
                onSelect = controller::select,
                onSelectAll = controller::selectAll,
                onClearSelection = controller::clearSelection,
                onFilter = controller::toggleFilter,
                onGrouping = controller::setGrouping,
                onSelectMany = controller::select,
                onGoToFolder = controller::goToFolder,
                onShowEmpty = { controller.showEmptyFolders(screen.path) },
                onSort = controller::setSort,
                onUpload = {
                    try {
                        picker.launch(arrayOf("image/*", "video/*"))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, R.string.viewer_action_unavailable, Toast.LENGTH_SHORT).show()
                    }
                },
                onNewFolder = { controller.ask(RemoteDialog.NewFolder(screen.connectionId, screen.path)) },
                onRenameFolder = { controller.ask(RemoteDialog.RenameFolder(screen.connectionId, screen.path)) },
                onDeleteFolder = { controller.ask(RemoteDialog.DeleteFolder(screen.connectionId, screen.path)) },
                onRenameAlbum = if (atTop) ({ controller.ask(RemoteDialog.RenameAlbum(album!!)) }) else null,
                onRemoveAlbum = if (atTop) ({ controller.ask(RemoteDialog.RemoveAlbum(album!!)) }) else null,
                onAddAlbum =
                    if (atTop) null
                    else ({
                        controller.addAlbums(
                            listOf(RemoteAlbum(connectionId = screen.connectionId, path = screen.path, name = screen.path.name.ifEmpty { serverName }))
                        )
                    }),
                onTogether = if (album == null) null else together(controller, data, screen.connectionId),
                onServerSettings = { controller.open(RemoteScreen.ServerSettings(screen.connectionId)) },
                onStatistics = statistics(controller, data, screen.connectionId, screen.path),
                onDownload = { controller.download(chosen()) },
                onShare = { controller.share(chosen()) },
                onMove = { controller.ask(RemoteDialog.MoveMedia(chosen())) },
                onRename = { chosen().singleOrNull()?.let { controller.ask(RemoteDialog.RenameMedia(it)) } },
                onDelete = { controller.ask(RemoteDialog.DeleteMedia(chosen())) },
                onMode = { controller.setMode(it) },
                onOpenLink = controller::openLink,
                onToggleFolder = controller::toggleFolder,
                onFolderList = { controller.setFolderView(view.copy(list = it)) },
                onFoldersAsList = { controller.setFolderView(view.choose(listPlace, choice.copy(folders = it))) },
                onFilesAsList = { controller.setFolderView(view.choose(listPlace, choice.copy(files = it))) },
                onShowHidden = { controller.showHidden(screen.connectionId, it) },
                onSeparate = { controller.setFolderView(view.copy(separate = it)) },
                onLook = { controller.look(screen, it) },
                onColumns = onColumns,
            ),
    )
}

/** The name that the person gave to it as an album, or the one it has on the server. */
private fun RemoteAlbumsData.nameOf(connectionId: String, path: RemotePath, serverName: String) =
    albums.firstOrNull { it.connectionId == connectionId && it.path == path }?.name ?: path.name.ifEmpty { serverName }

/** What can be done with some folders of the album of [root], from their tiles or from the list beside them. */
private fun folderEntries(
    controller: RemoteAlbumsController,
    connectionId: String,
    root: RemotePath,
    folders: List<RemotePath>,
    data: RemoteAlbumsData,
    serverName: String,
): List<RemoteFolderEntry> = buildList {
    val one = folders.singleOrNull()
    if (one != null) add(RemoteFolderEntry(RemoteR.string.remote_mode_all_files_here, GalleryIcons.PhotoLibrary) { controller.openAllFiles(one) })
    val fresh = folders.filter { path -> data.albums.none { it.connectionId == connectionId && it.path == path } }
    if (fresh.isNotEmpty()) {
        add(
            RemoteFolderEntry(RemoteR.string.remote_albums_add_as_album, GalleryIcons.Collections) {
                controller.addAlbums(fresh.map { RemoteAlbum(connectionId = connectionId, path = it, name = it.name.ifEmpty { serverName }) })
            }
        )
    }
    if (one != null && one != root && data.settingsFor(connectionId).allowChanges) {
        add(RemoteFolderEntry(RemoteR.string.remote_albums_rename_folder, GalleryIcons.Rename) { controller.ask(RemoteDialog.RenameFolder(connectionId, one)) })
        add(
            RemoteFolderEntry(RemoteR.string.remote_albums_delete_folder, GalleryIcons.Trash, destructive = true) {
                controller.ask(RemoteDialog.DeleteFolder(connectionId, one))
            }
        )
    }
}

/** What [value] was when [screen] was left, for the moment it takes to go: by then it is already about the next one. */
@Composable
private fun <T> whileOnScreen(controller: RemoteAlbumsController, screen: RemoteScreen, value: T): T {
    val screens by controller.screens.collectAsState()
    val held = remember(screen) { mutableListOf(value) }
    if (screens.lastOrNull() == screen) held[0] = value
    return held[0]
}

/** Everything in one album, in the timeline of Photos. */
@Composable
private fun allFilesView(
    model: RemoteAlbumsViewModel,
    screen: RemoteScreen.AllFiles,
    data: RemoteAlbumsData,
    serverName: String,
    covered: Dp,
): RemoteAlbumView {
    val controller = model.controller
    return timelineView(
        model, screen, model.engine.library.state, screen.connectionId, screen.root, covered,
        title = data.nameOf(screen.connectionId, screen.root, serverName),
        serverName = serverName,
        allowChanges = data.settingsFor(screen.connectionId).allowChanges,
        onServerSettings = { controller.open(RemoteScreen.ServerSettings(screen.connectionId)) },
        onStatistics = statistics(controller, data, screen.connectionId, screen.root),
        onMode = { controller.setMode(it) },
        onTogether = together(controller, data, screen.connectionId),
        folders = remember(screen, data, serverName) {
            val trail = controller.trailOf(screen)
            Folders(screen.connectionId, trail, data.nameOf(screen.connectionId, trail.first(), serverName), data.settingsFor(screen.connectionId).showHidden)
        },
    )
}

/** Where a folder is in its album. */
private class Folders(val connectionId: String, val trail: List<RemotePath>, val rootName: String, val showHidden: Boolean)

/** Several albums as one. Moving, renaming and deleting are for one album at a time, where it is plain what it is. */
@Composable
private fun joinedView(model: RemoteAlbumsViewModel, screen: RemoteScreen.Joined, data: RemoteAlbumsData, serverName: String?, covered: Dp): RemoteAlbumView {
    val controller = model.controller
    val albums = data.albums.count { screen.connectionId == null || it.connectionId == screen.connectionId }
    return timelineView(
        model, screen, model.engine.joined.state, controller.timelineOf(screen), RemotePath.Root, covered,
        title = serverName ?: stringResource(RemoteR.string.remote_together_title),
        serverName = pluralStringResource(RemoteR.plurals.remote_together_albums, albums, albums),
        allowChanges = false,
        together = screen.connectionId == null,
        onServerSettings = { controller.open(screen.connectionId?.let(RemoteScreen::ServerSettings) ?: RemoteScreen.Settings) },
        onStatistics = { controller.ask(RemoteDialog.Statistics(screen.connectionId, null)) },
    )
}

/** Of the album that has the folder, the innermost one, or of the server for a folder that is in none. */
private fun statistics(controller: RemoteAlbumsController, data: RemoteAlbumsData, connectionId: String, path: RemotePath): () -> Unit = {
    val album = data.albums.filter { it.connectionId == connectionId && it.path.contains(path) }.maxByOrNull { it.path.segments.size }
    controller.ask(RemoteDialog.Statistics(connectionId, album?.id))
}

/** For an album that is not the only one of its server. */
private fun together(controller: RemoteAlbumsController, data: RemoteAlbumsData, connectionId: String): (() -> Unit)? =
    if (data.albums.count { it.connectionId == connectionId } < 2) null else ({ controller.openTogether(connectionId) })

@Composable
private fun timelineView(
    model: RemoteAlbumsViewModel,
    screen: RemoteScreen,
    states: StateFlow<RemoteLibraryState?>,
    connectionId: String,
    root: RemotePath,
    covered: Dp,
    title: String,
    serverName: String,
    allowChanges: Boolean,
    onServerSettings: () -> Unit,
    onStatistics: () -> Unit,
    onMode: ((RemoteAlbumMode) -> Unit)? = null,
    onTogether: (() -> Unit)? = null,
    together: Boolean = false,
    folders: Folders? = null,
): RemoteAlbumView {
    val controller = model.controller
    val folderView by controller.folderView.collectAsState()
    val tree = rememberTree(controller)
    val library by states.collectAsState()
    val found = whileOnScreen(controller, screen, library)
    val order by controller.timeline.collectAsState()
    val timeline = whileOnScreen(controller, screen, order)
    val pager by controller.pager.collectAsState()
    val view by controller.libraryView.collectAsState()
    val selection by controller.selection.collectAsState()
    val state = found?.takeIf { it.connectionId == connectionId && it.root == root }
        ?: RemoteLibraryState(connectionId, root)
    val rows = whileOnScreen(controller, screen, pager?.takeIf { it.shows(connectionId, root) })
    val tiles = model.engine.tiles
    val paused by model.engine.cache.paused.collectAsState()
    val smallPhotos by model.engine.autoLoader.smallPhotos.collectAsState()
    val onColumns = rememberGridColumnsChange(viewModel<GalleryViewModel>())
    LaunchedEffect(rows, state.generation, paused) {
        val grid = rows?.gridState ?: return@LaunchedEffect
        snapshotFlow { grid.isScrollInProgress }.collectLatest { moving ->
            // Small pictures are enough for what goes by.
            if (!moving) {
                delay(300)
                tiles.improveShown()
            }
        }
    }
    fun chosen() = controller.selection.value.toList()
    // Another order is another list, which starts at the top; the rest of the screen stays.
    val listPlace = "files|$connectionId|$root"
    val choice = folderView.choiceAt(listPlace)
    return remoteLibraryView(
        asList = choice,
        state = state,
        timeline = timeline.takeIf { rows != null },
        entries = rows?.entries?.collectAsLazyPagingItems(),
        thumbnailLoader = tiles.loader,
        title = title,
        together = together,
        serverName = serverName,
        view = view,
        refOf = { tiles.ref(it.key) },
        gridState = rows?.gridState ?: remember { LazyGridState() },
        densityState = rows?.densityState ?: rememberTimelineDensityState(),
        selection = selection,
        allowChanges = allowChanges,
        onView = controller::setLibraryView,
        onJump = { rows?.jump(it?.epochDay) },
        onSelectDay = controller::selectDay,
        notice = remember(screen) { model.places.notice(screen) },
        bottomCover = covered,
        pictures = model.pictures,
        smallPhotos = smallPhotos,
        sorts = controller.offeredPhotoSorts(connectionId),
        trail = folders?.trail ?: listOf(root),
        tree = tree?.takeIf { folders != null && it.connectionId == folders.connectionId && it.root == folders.trail.first() },
        treeState = model.places.list,
        list = folderView.list,
        rootName = folders?.rootName ?: title,
        showHidden = folders?.showHidden == true,
        actions =
            RemoteFolderActions(
                onGoToFolder = controller::goToFolder,
                onOpenLink = controller::openLink,
                onToggleFolder = controller::toggleFolder,
                onFolderList = { controller.setFolderView(folderView.copy(list = it)) },
                onFilesAsList = { controller.setFolderView(folderView.choose(listPlace, choice.copy(files = it))) },
                onShowHidden = folders?.let { { shown -> controller.showHidden(it.connectionId, shown) } },
                onSelectMany = controller::select,
                whileSelecting = { HideMiniPlayer() },
                onBack = controller::back,
                onRetry = controller::tryAgain,
                onOpenMedia = controller::show,
                onSelect = controller::select,
                onSelectAll = controller::selectAll,
                onClearSelection = controller::clearSelection,
                onServerSettings = onServerSettings,
                onStatistics = onStatistics,
                onTogether = onTogether,
                onDownload = { controller.download(chosen()) },
                onShare = { controller.share(chosen()) },
                onMove = { controller.ask(RemoteDialog.MoveMedia(chosen())) },
                onRename = { chosen().singleOrNull()?.let { controller.ask(RemoteDialog.RenameMedia(it)) } },
                onDelete = { controller.ask(RemoteDialog.DeleteMedia(chosen())) },
                onMode = onMode,
                onLook = { controller.look(screen, it) },
                onColumns = onColumns,
            ),
    )
}

/** Every folder of one album at once. */
@Composable
private fun allFoldersView(
    model: RemoteAlbumsViewModel,
    screen: RemoteScreen.AllFolders,
    data: RemoteAlbumsData,
    serverName: String,
    covered: Dp,
): RemoteAlbumView {
    val controller = model.controller
    val library by model.engine.library.state.collectAsState()
    val found = whileOnScreen(controller, screen, library?.takeIf { it.connectionId == screen.connectionId && it.root == screen.root })
    val all by controller.foundFolders.collectAsState()
    val folders = whileOnScreen(controller, screen, all)
    val sort by controller.foldersSort.collectAsState()
    val chosen by controller.libraryView.collectAsState()
    val trail = remember(screen) { controller.trailOf(screen) }
    val view by controller.folderView.collectAsState()
    val tree = rememberTree(controller)
    val place = remember(screen) { model.places[screen] }
    val servers by controller.connections.collectAsState()
    val listPlace = "folders|${screen.connectionId}|${screen.root}"
    val choice = view.choiceAt(listPlace)
    return remoteAllFoldersView(
        asList = choice,
        state = found ?: RemoteLibraryState(screen.connectionId, screen.root),
        folders = folders.takeIf { found != null },
        title = data.nameOf(screen.connectionId, screen.root, serverName),
        serverName = serverName,
        pictures = model.pictures,
        sort = sort,
        filters = chosen.filters,
        showHidden = data.settingsFor(screen.connectionId).showHidden,
        trail = trail,
        rootName = data.nameOf(screen.connectionId, trail.first(), serverName),
        gridState = place.grid.rememberState(),
        densityState = place.density,
        notice = place.notice,
        bottomCover = covered,
        tree = tree?.takeIf { it.connectionId == screen.connectionId && it.root == trail.first() },
        treeState = model.places.list,
        list = view.list,
        sorts = remember(servers) { controller.offeredFolderSorts(screen.connectionId) },
        left = place.grid,
        actions =
            RemoteFolderActions(
                whileSelecting = { HideMiniPlayer() },
                folderEntries = { folderEntries(controller, screen.connectionId, screen.root, it, data, serverName) },
                onTogether = together(controller, data, screen.connectionId),
                onBack = controller::back,
                onRetry = controller::tryAgain,
                onOpenFolder = controller::openFolder,
                onOpenLink = controller::openLink,
                onToggleFolder = controller::toggleFolder,
                onFoldersAsList = { controller.setFolderView(view.choose(listPlace, choice.copy(folders = it))) },
                onFolderList = { controller.setFolderView(view.copy(list = it)) },
                onSort = controller::setFoldersSort,
                onGoToFolder = controller::goToFolder,
                onShowHidden = { controller.showHidden(screen.connectionId, it) },
                onServerSettings = { controller.open(RemoteScreen.ServerSettings(screen.connectionId)) },
                onStatistics = statistics(controller, data, screen.connectionId, screen.root),
                onMode = { controller.setMode(it) },
                onColumns = rememberGridColumnsChange(viewModel<GalleryViewModel>()),
            ),
    )
}

@Composable
internal fun RemoteEvents(model: RemoteAlbumsViewModel) {
    val controller = model.controller
    val context = LocalContext.current
    val request by controller.lock.request.collectAsState()
    DisposableEffect(request) {
        val asked = request
        asked?.let { context.runBehindDestructiveLock(locked = true, onRefused = it::refused, block = it::passed) }
        onDispose { asked?.refused() }
    }
    LaunchedEffect(controller) {
        controller.events.collect { event ->
            when (event) {
                is RemoteEvent.Share ->
                    try {
                        context.launchChooser(shareIntent(model.sharing.copies(event.refs, event.withoutLocation)))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Log.w("RemoteAlbums", "Could not prepare the photos to share", failure)
                        Toast.makeText(context, ViewerR.string.viewer_action_unavailable, Toast.LENGTH_LONG).show()
                    }
                is RemoteEvent.Edit -> context.editCopy(event.ref)
                is RemoteEvent.Problem -> Toast.makeText(context, context.getString(remoteProblemText(event.problem)), Toast.LENGTH_LONG).show()
                is RemoteEvent.TooManyToShare -> {
                    val text = context.resources.getQuantityString(RemoteR.plurals.remote_albums_share_limit, event.limit, event.limit)
                    Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                }
                RemoteEvent.Busy -> Toast.makeText(context, RemoteR.string.remote_albums_busy, Toast.LENGTH_LONG).show()
                is RemoteEvent.OtherFile -> Toast.makeText(context, context.getString(RemoteR.string.remote_other_file, event.name), Toast.LENGTH_LONG).show()
            }
        }
    }
}

private fun shareIntent(files: List<SharedCopy<Uri>>): Intent {
    val uris = ArrayList(files.map { it.address })
    val types = files.map { it.mimeType }.distinct()
    val groups = types.map { it.substringBefore('/') }.distinct()
    return Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = types.singleOrNull() ?: groups.singleOrNull()?.let { "$it/*" } ?: "*/*"
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** The editor opens as it does for a photo from another app: it saves a new photo and never writes on the server. */
private fun Context.editCopy(ref: RemoteMediaRef) {
    val uri: Uri = RemoteMediaProvider.uri(this, ref)
    startActivity(
        Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_EDIT)
            .setDataAndType(uri, ref.publicMimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    )
}

internal fun Context.launchChooser(intent: Intent) {
    try {
        // Not this app: the file is already open in it, and it must not read a server video through the address it serves.
        val own =
            packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName == packageName }
                .map { ComponentName(packageName, it.activityInfo.name) }
        startActivity(Intent.createChooser(intent, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, own.toTypedArray()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.viewer_action_unavailable, Toast.LENGTH_SHORT).show()
    }
}
