package com.librestatic.lightforge.feature.remotealbums

import android.net.Uri
import com.librestatic.lightforge.core.model.MediaHeader
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ShuffleOrder
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.PhotosSort
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The screens of remote albums, from the one at the bottom to the one the user sees. */
sealed interface RemoteScreen {
    data class Folder(val connectionId: String, val path: RemotePath) : RemoteScreen

    /** Every photo and video in the folder [root] and below it, as Photos shows the ones on the device. */
    data class AllFiles(val connectionId: String, val root: RemotePath) : RemoteScreen

    /** Every folder with photos or videos in [root] and below it, without going into them one by one. */
    data class AllFolders(val connectionId: String, val root: RemotePath) : RemoteScreen

    /** All the albums of one server as one, or the ones of every server when [connectionId] is null. */
    data class Joined(val connectionId: String?) : RemoteScreen {
        /** In the place of the server where there are several. No server is called like this. */
        internal val id: String
            get() = JoinedMark + connectionId.orEmpty()
    }

    data object ChooseServer : RemoteScreen

    /** The steps that backups also use to connect a server. */
    data object ConnectServer : RemoteScreen

    /** [justConnected] when it comes right after [ConnectServer], as its last step; [manage] from the server settings. */
    data class ChooseFolders(val connectionId: String, val justConnected: Boolean = false, val manage: Boolean = false) :
        RemoteScreen

    data class Viewer(val ref: RemoteMediaRef) : RemoteScreen

    data object Settings : RemoteScreen

    data class ServerSettings(val connectionId: String) : RemoteScreen

    /** Where the person looks at who a server says it is, and accepts it or not. */
    data class Identity(val connectionId: String) : RemoteScreen
}

internal const val JoinedMark = "*"

/** What an album shows: its folders with the photos of each one, everything at once, or every folder at once. */
enum class RemoteAlbumMode { Folders, AllFiles, AllFolders }

enum class RemoteMediaSort {
    TakenNewest, TakenOldest,
    /** By the date of the file, as the next one. */
    Newest, Oldest, Name, NameDescending, NameExact, NameExactDescending, Largest, Smallest, Random
}

/** The folder of an album that is on screen and how it is seen; null for any other screen. */
internal class RemotePlace(val connectionId: String, val path: RemotePath, val mode: RemoteAlbumMode) {
    fun at(path: RemotePath): RemoteScreen =
        when (mode) {
            RemoteAlbumMode.Folders -> RemoteScreen.Folder(connectionId, path)
            RemoteAlbumMode.AllFiles -> RemoteScreen.AllFiles(connectionId, path)
            RemoteAlbumMode.AllFolders -> RemoteScreen.AllFolders(connectionId, path)
        }
}

internal val RemoteScreen.place: RemotePlace?
    get() =
        when (this) {
            is RemoteScreen.Folder -> RemotePlace(connectionId, path, RemoteAlbumMode.Folders)
            is RemoteScreen.AllFiles -> RemotePlace(connectionId, root, RemoteAlbumMode.AllFiles)
            is RemoteScreen.AllFolders -> RemotePlace(connectionId, root, RemoteAlbumMode.AllFolders)
            else -> null
        }

/** What opening an album shows: the way the person chose to see it the last time. */
fun RemoteAlbum.firstScreen(): RemoteScreen = RemotePlace(connectionId, path, mode).at(path)

/** The screens after seeing the open folder in another way, which takes the place of the one before. */
internal fun List<RemoteScreen>.seenAs(mode: RemoteAlbumMode): List<RemoteScreen> {
    val now = lastOrNull()?.place ?: return this
    val next = RemotePlace(now.connectionId, now.path, mode).at(now.path)
    val below = dropLast(1)
    // As the list of folders that this one was opened from.
    return if (below.lastOrNull() == next) below else below + next
}

/**
 * The folder of the album that was opened, which is as far up as [folder] can go. Another album inside it does
 * not cut the way back up.
 */
internal fun List<RemoteScreen>.rootOf(folder: RemoteScreen.Folder): RemotePath =
    firstNotNullOfOrNull { screen ->
        screen.place?.takeIf { it.connectionId == folder.connectionId && it.path.contains(folder.path) }?.path
    } ?: folder.path

/**
 * The screens after going to [path] of the album, seen in the same way as the open folder: below it there is always the
 * folder that holds it, so that Back goes up one by one to the folder of the album and then out, wherever the person
 * came from. From a folder that was opened while seeing another one in another way, Back goes there.
 */
internal fun List<RemoteScreen>.goingTo(path: RemotePath): List<RemoteScreen> {
    val now = last().place ?: return this
    val next = now.at(path)
    val other = indexOfLast { screen -> screen.place.let { it != null && it.mode != now.mode } }
    val same = lastIndexOf(next)
    if (same > other) return take(same + 1)
    val above = indexOfLast { screen -> screen.place.let { it != null && it.mode == now.mode && it.connectionId == now.connectionId && it.path.contains(path) } }
    if (above < other) return take(other + 1) + next
    if (above < 0) return this + next
    return take(above + 1) + this[above].place!!.path.downTo(path).drop(1).map(now::at)
}

/**
 * The first screen of adding an album. While the saved servers are not known yet ([servers] is null) it is the list of
 * servers, and never "connect one": the person may have one already. [once] corrects it if there turns out to be none.
 */
internal fun firstStepOfAdding(servers: List<RemoteProfile>?): RemoteScreen =
    if (servers != null && servers.isEmpty()) RemoteScreen.ConnectServer else RemoteScreen.ChooseServer

/** The screens once the saved [servers] are known for the first time: with none there is nothing to choose from. */
internal fun List<RemoteScreen>.once(servers: List<RemoteProfile>): List<RemoteScreen> =
    if (lastOrNull() == RemoteScreen.ChooseServer) dropLast(1) + firstStepOfAdding(servers) else this

/** What was read longer ago than this is asked for again by itself while it is on screen, or when it comes back to it. */
internal const val RefreshAfterMillis = 10 * 60 * 1000L

/** How long a server may be away before it is said, when the person did not ask it for anything just now. */
private const val QuietMillis = 60_000L

/** The same for the open folder where the server says by itself whether it changed, which is very little to ask. */
internal const val CompareAfterMillis = 5 * 60 * 1000L

internal fun refreshAfterMillis(sort: RemoteServerSort): Long =
    if (sort == RemoteServerSort.None || sort == RemoteServerSort.Unknown) RefreshAfterMillis else CompareAfterMillis

/**
 * Whether a folder that comes to the screen has to be read. One that is there as it was left is not, unless it is
 * [old][RefreshAfterMillis]. After a problem it is, because the server may answer again, and after being [stopped]
 * too: its thumbnails were not all saved.
 */
internal fun mustRead(
    screen: RemoteScreen.Folder,
    shown: RemoteFolderState?,
    stopped: Boolean,
    now: Long = System.currentTimeMillis(),
    after: Long = RefreshAfterMillis,
): Boolean = stopped || shown?.shows(screen) != true || shown.problem != null || shown.isOld(now, after)

/** Not while it is being read already. A clock that went back does not count as old. */
internal fun RemoteFolderState.isOld(now: Long, after: Long = RefreshAfterMillis): Boolean =
    !loading && content != null && now - content.readAtMillis >= after

/** It was not on the server. It can come back at any time, as when it gets its name again, and asking is little work. */
internal val RemoteFolderState.isGone: Boolean
    get() = !loading && problem == RemoteProblem.NotFound

private fun RemoteFolderState.shows(screen: RemoteScreen.Folder) = connectionId == screen.connectionId && path == screen.path

/** One folder on screen. [content] stays while it is read again and when that fails. */
data class RemoteFolderState(
    val connectionId: String,
    val path: RemotePath,
    val content: RemoteFolder? = null,
    val loading: Boolean = true,
    val problem: RemoteProblem? = null,
    /** There is no connection yet to read it. */
    val connecting: Boolean = false,
    /** What the last answer of the server brought. */
    val news: RemoteNews? = null,
    /** The files whose name says nothing are being looked at: each one has its place until it is known. */
    val checking: Boolean = false,
    /** The order that the photos of [content] are in; null when it is not known. */
    val sorted: RemoteMediaSort? = RemoteMediaSort.Newest,
    /** While a large folder arrives: how many files are here, shown as the server gives them until all of them are. */
    val arriving: Arriving? = null,
) {
    /**
     * While it is read once more. What went wrong stays until the answer, except that something to sign in with was
     * missing: that is read again right after the person gave it.
     */
    fun readingAgain(connecting: Boolean) =
        copy(
            loading = true,
            connecting = connecting,
            news = null,
            problem = problem.takeUnless { it == RemoteProblem.PasswordMissing || it == RemoteProblem.KeyMissing },
        )

    /** [inOrder] when the server sorts them by itself, so that the ones that are here do not move. */
    data class Arriving(val files: Int, val inOrder: Boolean)
}

sealed interface RemoteDialog {
    data class DeleteMedia(val refs: List<RemoteMediaRef>) : RemoteDialog

    data class DeleteFolder(val connectionId: String, val path: RemotePath) : RemoteDialog

    data class RenameMedia(val ref: RemoteMediaRef) : RemoteDialog

    data class RenameFolder(val connectionId: String, val path: RemotePath) : RemoteDialog

    data class RenameAlbum(val album: RemoteAlbum) : RemoteDialog

    data class RemoveAlbum(val album: RemoteAlbum) : RemoteDialog

    data class NewFolder(val connectionId: String, val parent: RemotePath) : RemoteDialog

    data class MoveMedia(val refs: List<RemoteMediaRef>) : RemoteDialog

    data class Details(val media: RemoteMedia) : RemoteDialog

    /** A link that leads out of the album, or nobody can tell where. */
    data class LinkBlocked(val name: String) : RemoteDialog

    /** The warning before changes on the server are allowed; null is the general setting. */
    data class AllowChanges(val connectionId: String?) : RemoteDialog

    /** Of one album, of a server without [albumId], or of all of them. */
    data class Statistics(val connectionId: String?, val albumId: String?) : RemoteDialog
}

/** Something the host has to do or say once. */
sealed interface RemoteEvent {
    /** [withoutLocation] when the person asked for it now; the setting of the app may say so too. */
    data class Share(val refs: List<RemoteMediaRef>, val withoutLocation: Boolean) : RemoteEvent

    data class Edit(val ref: RemoteMediaRef) : RemoteEvent

    data class Problem(val problem: RemoteProblem) : RemoteEvent

    data object Busy : RemoteEvent

    /** The tapped file turned out to be neither a photo nor a video. */
    data class OtherFile(val name: String) : RemoteEvent

    /** Android cannot hand over this many files at once. */
    data class TooManyToShare(val limit: Int) : RemoteEvent
}

/** The photo the viewer is bringing from the server. */
data class RemoteOpening(
    val ref: RemoteMediaRef,
    val readBytes: Long = 0,
    val uri: Uri? = null,
    val problem: RemoteProblem? = null,
)

/** Saves a remote file among the photos of the device. */
fun interface RemoteDeviceSaver {
    /** [write] copies the file; nothing stays on the device when it throws. */
    fun save(ref: RemoteMediaRef, albumName: String, write: (java.io.OutputStream) -> Unit)
}

/**
 * Whether going back first undoes the selection. Not from the identity check: it is about the server, not about what was
 * selected on the screen under it, so refusing or accepting leaves at once and the selection stays for later.
 */
internal fun backOnlyDropsSelection(shown: RemoteScreen?, selected: Boolean): Boolean = selected && shown !is RemoteScreen.Identity

/** A second tap on "Check identity" before the screen changed opens no second one. */
internal fun opensIdentityCheck(shown: RemoteScreen?): Boolean = shown !is RemoteScreen.Identity

/** What the screens show and do. It outlives rotations; the work itself belongs to [engine]. */
class RemoteAlbumsController(
    val engine: RemoteAlbumsEngine,
    private val scope: CoroutineScope,
    private val uri: (RemoteMediaRef) -> Uri,
    private val saver: RemoteDeviceSaver,
    val lock: RemoteDestructiveLock,
) {
    private val mutableData = MutableStateFlow<RemoteAlbumsData?>(null)
    /** Null until read from the disk. */
    val data: StateFlow<RemoteAlbumsData?> = mutableData.asStateFlow()

    private val mutableConnections = MutableStateFlow<List<RemoteProfile>>(emptyList())
    val connections: StateFlow<List<RemoteProfile>> = mutableConnections.asStateFlow()

    /** Whether the saved servers were read, so that an empty list means that there are none. */
    private var connectionsKnown = false

    private val mutableScreens = MutableStateFlow<List<RemoteScreen>>(emptyList())
    val screens: StateFlow<List<RemoteScreen>> = mutableScreens.asStateFlow()

    private val mutableFolder = MutableStateFlow<RemoteFolderState?>(null)
    val folder: StateFlow<RemoteFolderState?> = mutableFolder.asStateFlow()

    private val mutableSort = MutableStateFlow(RemoteMediaSort.Newest)
    val sort: StateFlow<RemoteMediaSort> = mutableSort.asStateFlow()

    /** The dates in the photos of the open folder; only read while it is in order of them. */
    private val mutableTaken = MutableStateFlow(RemoteTaken.Unread)
    val taken: StateFlow<RemoteTaken> = mutableTaken.asStateFlow()

    private val mutableSelection = MutableStateFlow<Set<RemoteMediaRef>>(emptySet())
    val selection: StateFlow<Set<RemoteMediaRef>> = mutableSelection.asStateFlow()

    private val mutableDialog = MutableStateFlow<RemoteDialog?>(null)
    val dialog: StateFlow<RemoteDialog?> = mutableDialog.asStateFlow()

    private val mutableOpening = MutableStateFlow<RemoteOpening?>(null)
    val opening: StateFlow<RemoteOpening?> = mutableOpening.asStateFlow()

    private val eventChannel = Channel<RemoteEvent>(Channel.BUFFERED)
    val events: Flow<RemoteEvent> = eventChannel.receiveAsFlow()

    private val mutableLibraryView = MutableStateFlow(RemoteLibraryView())
    val libraryView: StateFlow<RemoteLibraryView> = mutableLibraryView.asStateFlow()

    private val mutableFolderView = MutableStateFlow(RemoteFolderView())
    val folderView: StateFlow<RemoteFolderView> = mutableFolderView.asStateFlow()

    private val mutableFoldersSort = MutableStateFlow(RemoteMediaSort.Name)
    /** The order of "All folders". */
    val foldersSort: StateFlow<RemoteMediaSort> = mutableFoldersSort.asStateFlow()

    /** "All folders" in order; null while nothing is known, or while nobody looks at it. */
    private val mutableFoundFolders = MutableStateFlow<List<RemoteFoundFolder>?>(null)
    val foundFolders: StateFlow<List<RemoteFoundFolder>?> = mutableFoundFolders.asStateFlow()

    private val mutableDeleted = MutableSharedFlow<List<RemoteMediaRef>>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Files that were deleted on their server, for a viewer that is not one of [screens]. */
    val deleted: Flow<List<RemoteMediaRef>> = mutableDeleted

    private val looks = MutableSharedFlow<RemoteInView>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val folderTree = RemoteFolderTree(scope, engine.io, engine.folders)

    /** The folders of the open album, for the list beside the photos. */
    val tree: StateFlow<RemoteTreeState?> = folderTree.state

    /** The folders of the open album that are left out because nothing is in them. */
    private val mutableEmptyFolders = MutableStateFlow<RemoteEmptyFolders?>(null)
    val emptyFolders: StateFlow<RemoteEmptyFolders?> = mutableEmptyFolders.asStateFlow()

    /** Where the person asked to see the empty ones too, until they leave the album. */
    private val emptyShown = MutableStateFlow<Set<RemotePath>>(emptySet())

    /** Folders created here, in sight until the person goes to another one. */
    private val foldersMade = MutableStateFlow<Set<RemotePath>>(emptySet())

    /** "All files" in order, or null while nothing is known about the server. */
    private val mutableTimeline = MutableStateFlow<RemoteTimeline?>(null)
    val timeline: StateFlow<RemoteTimeline?> = mutableTimeline.asStateFlow()

    /** The rows of [timeline]. Another one when the order or the filters change, which starts at the top. */
    private val timelinePlaces = RemoteTimelinePlaces(engine.tiles, scope)
    val pager: StateFlow<RemoteTimelinePager?> = timelinePlaces.pager

    /** The albums added a moment ago, until Collections shows them. */
    private val mutableAdded = MutableStateFlow<Set<String>>(emptySet())
    val added: StateFlow<Set<String>> = mutableAdded.asStateFlow()

    private var folderJob: Job? = null
    private var linkJob: Job? = null
    private var lookingJob: Job? = null
    private var openingJob: Job? = null
    private var openedAt: Long? = null

    init {
        scope.launch {
            val stored = withContext(engine.io) { engine.store.data }
            mutableLibraryView.value = stored.value.libraryView
            mutableFolderView.value = stored.value.folderView
            mutableData.value = stored.value
            groupAsKept()
            stored.collect { mutableData.value = it }
        }
        scope.launch {
            val shown =
                combine(mutableScreens, engine.library.state, engine.joined.state) { screens, one, several ->
                    if (screens.album() is RemoteScreen.Joined) several else one
                }
            combine(shown, mutableLibraryView, RemoteShuffle.seed, mutableConnections) { found, chosen, shuffle, servers ->
                    val offered = found?.let { offeredPhotoSorts(it.connectionId, servers) } ?: PhotosSort.entries
                    // What was found has no audio, which only the open folder shows.
                    val view = chosen.copy(sort = chosen.sort.nearest(offered), filters = chosen.filters - PhotosFilter.Audio)
                    Triple(found, view, shuffle.takeIf { view.sort == PhotosSort.Random })
                }
                .distinctUntilChanged { a, b ->
                    a.second == b.second && a.third == b.third && a.first?.connectionId == b.first?.connectionId &&
                        a.first?.root == b.first?.root && a.first?.media == b.first?.media
                }
                .conflate()
                .map { (found, view, _) ->
                    found?.let {
                        it to RemoteTimeline.of(it.media, view, coverKey = { ref -> engine.tiles.media(ref).mediaKey })
                    }
                }
                .flowOn(Dispatchers.Default)
                .collect { next -> show(next?.first, next?.second) }
        }
        scope.launch {
            combine(engine.library.state, mutableFoldersSort, mutableScreens, RemoteShuffle.seed, mutableConnections) { found, chosen, screens, shuffle, servers ->
                    val sort = chosen.nearest(folderSorts(found?.let { protocolOf(it.connectionId, servers) } == RemoteProtocol.SFTP))
                    val all = screens.lastOrNull { it is RemoteScreen.AllFolders } as? RemoteScreen.AllFolders
                    found?.takeIf { all != null && it.connectionId == all.connectionId && it.root == all.root } to
                        (sort to shuffle.takeIf { sort == RemoteMediaSort.Random })
                }
                .distinctUntilChanged { a, b -> a.second == b.second && a.first?.root == b.first?.root && a.first?.media === b.first?.media }
                .conflate()
                .map { (found, order) -> found?.let { foundFolders(it.root, it.media, order.first) } }
                .flowOn(Dispatchers.Default)
                .collect { mutableFoundFolders.value = it }
        }
        scope.launch {
            val listed =
                combine(mutableFolder, folderTree.state) { folder, tree ->
                    val open = folder?.takeIf { it.content != null }
                    val connectionId = open?.connectionId ?: tree?.connectionId ?: return@combine null
                    val parents = tree?.takeIf { it.connectionId == connectionId }?.run { expanded.filterTo(HashSet()) { it in known } }.orEmpty()
                    connectionId to parents + setOfNotNull(open?.path)
                }
            val questions =
                combine(listed, mutableData, emptyShown, foldersMade) { on, data, shown, made ->
                    if (on == null || data == null) null
                    else data.settingsFor(on.first).run { RemoteEmptyQuestion(on.first, on.second, hideEmptyFolders, keepOtherFiles, shown, made) }
                }
            engine.folders.watchEmpty(questions, engine.io) { mutableEmptyFolders.value = it }
        }
        scope.launch {
            // Again when more small photos are here, because the date comes with them.
            combine(mutableFolder, mutableSort, engine.loadAhead.state) { folder, sort, ahead ->
                    val dated = sort == RemoteMediaSort.TakenNewest || sort == RemoteMediaSort.TakenOldest
                    folder?.content?.media.takeIf { dated } to (ahead?.status == RemoteLoadAheadState.Status.Running && ahead.folder == folder?.path)
                }
                .distinctUntilChanged { a, b -> a.first === b.first && a.second == b.second }
                .collectLatest { (media, _) ->
                    if (media == null || media.size > RemoteBrowser.MaxItems) mutableTaken.value = RemoteTaken.Unread
                    else withContext(engine.io) { mutableTaken.value = RemoteTaken(engine.takenDates(media)) }
                }
        }
        // The small photos are only the ones of the folder that is open, or of the whole album in "All files".
        scope.launch {
            combine(mutableScreens, mutableFolder, engine.library.state, ::opened)
                .distinctUntilChanged { a, b -> a?.connectionId == b?.connectionId && a?.folder == b?.folder && a?.media === b?.media }
                .conflate()
                .flowOn(Dispatchers.Default)
                .collect { withContext(engine.io) { it?.run { engine.autoLoader.open(connectionId, folder, media) } ?: engine.autoLoader.close() } }
        }
        scope.launch {
            // Once everything is found, its thumbnails are saved in the order of the screen.
            combine(mutableScreens, mutableTimeline, engine.library.state, engine.cache.paused) { screens, timeline, library, paused ->
                    val all = screens.album() as? RemoteScreen.AllFiles
                    val ready = all != null && !paused && library != null && !library.running && library.connectionId == all.connectionId && library.root == all.root
                    if (all != null && ready && pager.value?.shows(all.connectionId, all.root) == true) all to timeline else null
                }
                .distinctUntilChanged { a, b -> a?.first == b?.first && a?.second === b?.second }
                .collectLatest { found ->
                    val (all, timeline) = found ?: return@collectLatest
                    if (timeline != null) withContext(engine.io) { engine.loadAhead.enterAll(all.connectionId, all.root, timeline.refs) }
                }
        }
        scope.launch {
            looks.collect {
                engine.loadAhead.look(it)
                withContext(engine.io) { engine.autoLoader.look(it) }
            }
        }
        scope.launch {
            // There is room again: what was left half done goes on.
            engine.cache.paused.drop(1).collect { paused ->
                engine.autoLoader.changed()
                val open = mutableScreens.value.lastOrNull() as? RemoteScreen.Folder
                if (!paused && open != null && mutableFolder.value?.takeIf { it.shows(open) && !it.loading }?.content != null) {
                    engine.enter(open.connectionId, open.path, orderOf(open))
                }
            }
        }
        refreshConnections()
    }

    private class Opened(val connectionId: String, val folder: RemotePath, val media: List<RemoteMediaRef>)

    private fun opened(screens: List<RemoteScreen>, folder: RemoteFolderState?, library: RemoteLibraryState?): Opened? =
        when (val screen = screens.album()) {
            is RemoteScreen.Folder ->
                Opened(screen.connectionId, screen.path, folder?.takeIf { it.shows(screen) }?.content?.media.orEmpty())
            is RemoteScreen.AllFiles ->
                Opened(
                    screen.connectionId, screen.root,
                    library?.takeIf { it.connectionId == screen.connectionId && it.root == screen.root }?.media.orEmpty(),
                )
            else -> null
        }

    /** What is on [screen] now, for the complete photos and the starts of the videos to come first. */
    fun look(screen: RemoteScreen, view: RemoteInView) {
        if (mutableScreens.value.lastOrNull() == screen) looks.tryEmit(view)
    }

    private fun show(found: RemoteLibraryState?, next: RemoteTimeline?) {
        mutableTimeline.value = next
        if (found == null || next == null) {
            timelinePlaces.hide()
            // The album was closed.
            if (mutableScreens.value.isEmpty()) timelinePlaces.forget()
        } else timelinePlaces.show(found.connectionId, found.root, next, found.running)
        if (mutableSelection.value.isNotEmpty()) shownTimeline()?.let { keepSelected(listOf(it.refs)) }
    }

    fun refreshConnections() {
        scope.launch {
            val servers = withContext(engine.io) { engine.connections() }
            mutableConnections.value = servers
            if (!connectionsKnown) {
                connectionsKnown = true
                mutableScreens.update { it.once(servers) }
            }
        }
    }

    /** Where adding an album starts. */
    fun firstStepOfAdding(): RemoteScreen = firstStepOfAdding(mutableConnections.value.takeIf { connectionsKnown })

    // Moving between screens

    fun open(screen: RemoteScreen) {
        val before = openAlbum()?.id
        mutableScreens.update { it + screen }
        openAlbum()?.takeIf { it.id != before }?.let {
            mutableSort.value = it.sort
            mutableFoldersSort.value = it.foldersSort
        }
        entered(screen)
    }

    fun openAlbum(album: RemoteAlbum) = open(album.firstScreen())

    fun back() {
        if (backOnlyDropsSelection(mutableScreens.value.lastOrNull(), mutableSelection.value.isNotEmpty())) {
            clearSelection()
            return
        }
        val left = mutableScreens.value.lastOrNull()
        mutableScreens.update { it.dropLast(1) }
        if (left is RemoteScreen.Viewer) closeOpening()
        mutableScreens.value.lastOrNull()?.let(::entered) ?: leave()
    }

    fun close() {
        mutableScreens.value = emptyList()
        leave()
    }

    /** The folder of the album that was opened. Nothing above it is offered or asked for. */
    fun rootOf(folder: RemoteScreen.Folder): RemotePath = mutableScreens.value.rootOf(folder)

    /** From there to the folder on [screen]. */
    fun trailOf(screen: RemoteScreen): List<RemotePath> =
        screen.place?.let { rootOf(RemoteScreen.Folder(it.connectionId, it.path)).downTo(it.path) }.orEmpty()

    /** To any folder of the album, from the list beside the photos or the way up. It is seen as the open one. */
    fun goToFolder(path: RemotePath) {
        val screen = mutableScreens.value.lastOrNull()
        val now = screen?.place ?: return
        if (screen is RemoteScreen.Folder) return openFolder(path)
        linkJob?.cancel()
        val root = trailOf(screen).first()
        if (path == now.path || !root.contains(path)) return
        if (folderTree.state.value?.throughLink(path) == true) return follow(screen, root, path)
        clearSelection()
        mutableScreens.update { it.goingTo(path) }
        entered(mutableScreens.value.last(), stopped = true)
    }

    /** To any folder of the album, without piling up screens. A link only opens when it stays in the album. */
    fun openFolder(path: RemotePath) {
        val screen = mutableScreens.value.lastOrNull()
        if (screen is RemoteScreen.AllFolders) {
            linkJob?.cancel()
            if (!screen.root.contains(path)) return
            if (folderTree.state.value?.throughLink(path) == true) return follow(screen, screen.root, path)
            return open(RemoteScreen.Folder(screen.connectionId, path))
        }
        val current = screen as? RemoteScreen.Folder ?: return
        linkJob?.cancel()
        if (!rootOf(current).contains(path)) return
        val shown = mutableFolder.value?.takeIf { it.shows(current) }?.content
        val link =
            shown?.links?.any { current.path.child(it.name) == path } == true || folderTree.state.value?.throughLink(path) == true
        if (link) return follow(current, rootOf(current), path)
        clearSelection()
        mutableScreens.update { it.goingTo(path) }
        entered(mutableScreens.value.last())
    }

    /** A link of any folder of the album, not only of the open one. */
    fun openLink(link: RemotePath) {
        val current = mutableScreens.value.lastOrNull()
        val root = current?.let(::trailOf)?.firstOrNull() ?: return
        linkJob?.cancel()
        follow(current, root, link)
    }

    /** Everything in the folder at [path] of the album and below it. Back comes back here. */
    fun openAllFiles(path: RemotePath) {
        val screen = mutableScreens.value.lastOrNull() ?: return
        val connectionId = screen.place?.connectionId ?: return
        val root = trailOf(screen).first()
        // Not through a link: it can lead out of the album.
        if (!root.contains(path) || folderTree.state.value?.throughLink(path) == true) return
        clearSelection()
        open(RemoteScreen.AllFiles(connectionId, path))
    }

    /** Shows or hides what a folder holds in the list, without opening it. */
    fun toggleFolder(path: RemotePath) = folderTree.toggle(path)

    /** The empty folders inside [parent] too, although the setting leaves them out. */
    fun showEmptyFolders(parent: RemotePath) = emptyShown.update { it + parent }

    fun setFolderView(view: RemoteFolderView) {
        mutableFolderView.value = view
        scope.launch { save { it.copy(folderView = view) } }
    }

    private fun follow(from: RemoteScreen, root: RemotePath, link: RemotePath) {
        val connectionId = from.place?.connectionId ?: return
        linkJob =
            scope.launch {
                val target =
                    try {
                        withContext(engine.io) { engine.folders.follow(connectionId, root, link) }
                    } catch (error: IOException) {
                        val problem = RemoteProblem.of(error)
                        if (problem != RemoteProblem.NotFound && problem != RemoteProblem.Permission) {
                            eventChannel.send(RemoteEvent.Problem(problem))
                            return@launch
                        }
                        null
                    }
                if (mutableScreens.value.lastOrNull() != from) return@launch
                when (target) {
                    null -> ask(RemoteDialog.LinkBlocked(link.name))
                    // On top of the folder with the link, which is where Back leads.
                    is RemoteLinkTarget.Folder -> {
                        val there = RemoteScreen.Folder(connectionId, target.path)
                        if (from is RemoteScreen.Folder && there in mutableScreens.value) openFolder(target.path) else open(there)
                    }
                    is RemoteLinkTarget.Media -> show(target.ref)
                }
            }
    }

    /** From one way to see the open folder to another. The album opens like that the next time, from whatever folder it was chosen. */
    fun setMode(mode: RemoteAlbumMode) {
        val now = mutableScreens.value
        keep { it.copy(mode = mode) }
        val next = now.seenAs(mode)
        if (next == now) return
        clearSelection()
        mutableScreens.value = next
        entered(next.last(), stopped = true)
    }

    fun setFoldersSort(value: RemoteMediaSort) {
        if (value == RemoteMediaSort.Random) RemoteShuffle.again()
        mutableFoldersSort.value = value
        keep { it.copy(foldersSort = value) }
    }

    /** How connecting a server ended: null when it was left halfway. */
    fun serverConnected(connectionId: String?) {
        if (mutableScreens.value.lastOrNull() != RemoteScreen.ConnectServer) return
        if (connectionId == null) return back()
        refreshConnections()
        mutableScreens.update { it.dropLast(1) + RemoteScreen.ChooseFolders(connectionId, justConnected = true) }
    }

    /** What is seen of an album, also while the viewer or its settings cover it. */
    private fun List<RemoteScreen>.album(): RemoteScreen? =
        lastOrNull { it is RemoteScreen.Folder || it is RemoteScreen.AllFiles || it is RemoteScreen.AllFolders || it is RemoteScreen.Joined }

    private class Timeline(val connectionId: String, val root: RemotePath)

    /** The "All files", of one album or of several, on screen or under the viewer. */
    private fun allFiles(): Timeline? =
        when (val screen = mutableScreens.value.album()) {
            is RemoteScreen.AllFiles -> Timeline(screen.connectionId, screen.root)
            is RemoteScreen.Joined -> Timeline(screen.id, RemotePath.Root)
            else -> null
        }

    private fun joinedAlbums(screen: RemoteScreen.Joined, data: RemoteAlbumsData? = mutableData.value) =
        data?.albums.orEmpty().filter { screen.connectionId == null || it.connectionId == screen.connectionId }
            .map { RemoteJoinedPart(it.connectionId, it.path) }

    private fun openJoined(screen: RemoteScreen.Joined, again: Boolean = false) = engine.joined.open(screen.id, joinedAlbums(screen), again)

    /** The photos of the album on screen. For an instant they can still be the ones of the album seen before. */
    private fun shownTimeline(): RemoteTimeline? {
        val all = allFiles() ?: return null
        return mutableTimeline.value.takeIf { pager.value?.shows(all.connectionId, all.root) == true }
    }

    /** [stopped] when what was being done with the folder was cut short, as "All files" does. */
    private fun entered(screen: RemoteScreen, stopped: Boolean = false) {
        val album = mutableScreens.value.album()
        groupAsKept()
        if (album !is RemoteScreen.AllFiles && album !is RemoteScreen.AllFolders) engine.library.stop()
        if (album !is RemoteScreen.Joined) engine.joined.stop()
        when (screen) {
            is RemoteScreen.AllFiles -> {
                folderJob?.cancel()
                folderTree.enter(screen.connectionId, trailOf(screen).first(), screen.root, listed = false)
                engine.library.open(screen.connectionId, screen.root)
            }
            is RemoteScreen.Joined -> {
                folderJob?.cancel()
                openJoined(screen)
            }
            is RemoteScreen.AllFolders -> {
                folderJob?.cancel()
                clearSelection()
                folderTree.enter(screen.connectionId, trailOf(screen).first(), screen.root, listed = false)
                engine.library.open(screen.connectionId, screen.root)
            }
            is RemoteScreen.Folder -> {
                val shown = mutableFolder.value
                if (shown?.shows(screen) != true) clearSelection()
                foldersMade.update { made -> made.filterTo(HashSet()) { it.parent == screen.path } }
                folderTree.enter(screen.connectionId, rootOf(screen), screen.path)
                if (shown?.shows(screen) == true) shown.content?.let { folderTree.know(screen.connectionId, screen.path, it) }
                if (mustRead(screen, shown, stopped)) load(screen, retry = false)
            }
            is RemoteScreen.Viewer -> openOriginal(screen.ref, anyNetwork = false)
            RemoteScreen.ChooseServer -> refreshConnections()
            else -> Unit
        }
    }

    private fun leave() {
        folderJob?.cancel()
        mutableFolder.value = null
        clearSelection()
        closeOpening()
        emptyShown.value = emptySet()
        foldersMade.value = emptySet()
        folderTree.clear()
        engine.library.forget()
        engine.joined.forget()
    }

    // The folder on screen

    /** A person who tries again may want to type the password that was left for later. */
    private fun askMissingSecret(connectionIds: List<String>) {
        if (connectionIds.isEmpty()) return
        scope.launch(engine.io) { connectionIds.firstOrNull(engine::needsSecret)?.let { engine.secretRequested.value = it } }
    }

    /**
     * Keeps the password or key the person typed and reads the screen again. In this scope, not in the one of the
     * dialog: that one is gone as soon as the dialog closes, and the screen would go on saying that it is missing.
     */
    fun saveSecret(connectionId: String, credentials: RemoteCredentials) {
        scope.launch {
            withContext(engine.io) { runCatching { engine.saveSecret(connectionId, credentials) } }
            reload()
        }
    }

    private val mutableIdentity = MutableStateFlow<RemoteIdentity>(RemoteIdentity.Looking)
    val identity: StateFlow<RemoteIdentity> = mutableIdentity.asStateFlow()
    private var identityJob: Job? = null

    /** What the button under a problem does: where the server's identity is the problem, the person looks at it. */
    fun tryAgain() {
        val here = when (val screen = mutableScreens.value.lastOrNull()) {
            is RemoteScreen.Folder -> listOf(screen.connectionId)
            is RemoteScreen.AllFiles -> listOf(screen.connectionId)
            is RemoteScreen.AllFolders -> listOf(screen.connectionId)
            is RemoteScreen.Joined -> joinedAlbums(screen).map { it.connectionId }.distinct()
            else -> emptyList()
        }
        here.firstOrNull(engine.sessions::identityInQuestion)?.let { checkIdentity(it) } ?: reload()
    }

    /** Only for what the person presses. */
    fun checkIdentity(connectionId: String) {
        if (!opensIdentityCheck(mutableScreens.value.lastOrNull())) return
        mutableIdentity.value = RemoteIdentity.Looking
        open(RemoteScreen.Identity(connectionId))
        lookAtIdentity(connectionId)
    }

    fun lookAtIdentity(connectionId: String) {
        identityJob?.cancel()
        mutableIdentity.value = RemoteIdentity.Looking
        identityJob = scope.launch { mutableIdentity.value = withContext(engine.io) { engine.identity(connectionId) } }
    }

    /** [shown] is the code that was on screen: a server that shows another one by now is turned away again. */
    fun acceptIdentity(connectionId: String, shown: String) {
        val looked = mutableIdentity.value as? RemoteIdentity.Different ?: return
        if (looked.now != shown || mutableScreens.value.lastOrNull() != RemoteScreen.Identity(connectionId)) return
        mutableIdentity.value = RemoteIdentity.Looking
        identityJob = scope.launch {
            withContext(engine.io) { engine.trust(connectionId, shown) }
            refreshConnections()
            if (mutableScreens.value.lastOrNull() == RemoteScreen.Identity(connectionId)) leaveIdentity()
        }
    }

    /** Back to what was being looked at, which is read again. */
    fun leaveIdentity() {
        back()
        reload()
    }

    fun reload() {
        fun walk(connectionId: String, root: RemotePath) {
            engine.sessions.retry(connectionId)
            engine.autoLoader.answered(connectionId)
            engine.library.open(connectionId, root, again = true)
        }
        val screen = mutableScreens.value.lastOrNull()
        askMissingSecret(
            when (screen) {
                is RemoteScreen.Folder -> listOf(screen.connectionId)
                is RemoteScreen.AllFiles -> listOf(screen.connectionId)
                is RemoteScreen.AllFolders -> listOf(screen.connectionId)
                is RemoteScreen.Joined -> joinedAlbums(screen).map { it.connectionId }.distinct()
                else -> emptyList()
            }
        )
        when (screen) {
            is RemoteScreen.AllFiles -> walk(screen.connectionId, screen.root)
            is RemoteScreen.Joined -> {
                for (server in joinedAlbums(screen).map { it.connectionId }.distinct()) {
                    engine.sessions.retry(server)
                    engine.autoLoader.answered(server)
                }
                openJoined(screen, again = true)
            }
            is RemoteScreen.AllFolders -> {
                walk(screen.connectionId, screen.root)
                folderTree.refresh()
            }
            else -> {
                reloadFolder()
                folderTree.refresh()
            }
        }
    }

    private fun reloadFolder(tell: Tell = Tell.Always) {
        (mutableScreens.value.lastOrNull { it is RemoteScreen.Folder } as? RemoteScreen.Folder)?.let { load(it, retry = true, tell) }
    }

    /**
     * Reads what is on screen again when it is [old][RefreshAfterMillis]. With [back], when the app comes back to the
     * screen, also after a problem: the connection may be another one. "All files" goes through the whole album, so
     * it does that only when the person comes back and not while it stays on screen.
     */
    fun refreshIfOld(back: Boolean) {
        when (val screen = mutableScreens.value.lastOrNull()) {
            is RemoteScreen.Folder -> {
                val shown = mutableFolder.value?.takeIf { it.shows(screen) && !it.loading } ?: return
                val now = System.currentTimeMillis()
                val after = refreshAfterMillis(engine.sessions.serverSort(screen.connectionId))
                if (if (back) mustRead(screen, shown, stopped = false, now, after) else shown.isGone || shown.problem == null && shown.isOld(now, after)) {
                    // Not as a retry of the person: a password that was refused is not sent again.
                    load(screen, retry = false)
                }
            }
            // It knows by itself whether what it found is old.
            is RemoteScreen.AllFiles -> if (back) engine.library.open(screen.connectionId, screen.root)
            is RemoteScreen.AllFolders -> if (back) engine.library.open(screen.connectionId, screen.root)
            is RemoteScreen.Joined -> if (back) openJoined(screen)
            else -> Unit
        }
    }

    /** Whether to say what a new answer of the server brought. */
    private enum class Tell {
        /** The person did it from here and knows. */
        Nothing,
        New,
        /** Also that there is nothing new: the person asked. */
        Always,
    }

    private fun load(screen: RemoteScreen.Folder, retry: Boolean, tell: Tell = Tell.New) {
        folderJob?.cancel()
        val previous = mutableFolder.value?.takeIf { it.connectionId == screen.connectionId && it.path == screen.path }
        mutableFolder.value =
            (previous ?: RemoteFolderState(screen.connectionId, screen.path))
                .readingAgain(connecting = !engine.sessions.connected(screen.connectionId))
        folderJob =
            scope.launch {
                if (retry) engine.sessions.retry(screen.connectionId)
                val sort = shownSort(screen.connectionId, previous?.content?.media?.size ?: 0)
                var before = previous?.content
                val job = kotlinx.coroutines.currentCoroutineContext()[Job]!!
                // The person waits for it: they asked, or there is nothing else to see.
                val awaited = retry || before == null
                var goneSince = 0L
                while (true) try {
                    val read = withContext(engine.io) {
                        engine.folders.read(
                            screen.connectionId, screen.path, sort, full = retry, stop = { !job.isActive }, onConnected = { connected(screen) },
                        ) { read ->
                            when (read.state) {
                                RemoteFolderRead.State.Saved -> {
                                    if (before == null || previous?.sorted != sort) change(screen) { it.copy(content = read.content, sorted = sort) }
                                    if (before == null) before = read.content
                                }
                                // What was saved is complete, and stays until this is too.
                                RemoteFolderRead.State.Reading -> {
                                    change(screen) {
                                        val arriving = RemoteFolderState.Arriving(read.entries, read.inOrder)
                                        if (before != null) it.copy(arriving = arriving)
                                        else it.copy(content = read.content, sorted = sort, arriving = arriving)
                                    }
                                    if (before == null) engine.enter(screen.connectionId, screen.path, sort, read.content.media, arriving = true)
                                }
                                else -> Unit
                            }
                        }
                    }
                    val content = read.content
                    engine.autoLoader.answered(screen.connectionId)
                    engine.tellPhotos { folderRead(screen.connectionId, screen.path, content) }
                    val known = before
                    val news =
                        if (tell == Tell.Nothing || known == null) null
                        else withContext(Dispatchers.Default) { RemoteNews.of(known, content, asked = tell == Tell.Always) }
                    change(screen) { 
                        it.copy(
                            content = content, sorted = sort, arriving = null, loading = false, connecting = false, problem = null, news = news,
                            // They are the first ones.
                            checking = content.unchecked.firstOrNull()?.let { item -> RemoteMediaTypes.known(item.name) == null } == true,
                        )
                    }
                    keepSelected(content.files)
                    checkTypes(screen, content)
                    break
                } catch (error: IOException) {
                    engine.loadAhead.notArriving(screen.connectionId, screen.path)
                    val lost = (error as? RemoteStorageException)?.isLost == true
                    val now = System.nanoTime() / 1_000_000
                    if (goneSince == 0L) goneSince = now
                    if (!lost || awaited || now - goneSince >= QuietMillis) {
                        change(screen) { it.copy(loading = false, connecting = false, arriving = null, problem = RemoteProblem.of(error)) }
                    } else {
                        // It was only looking again by itself, and what is on screen is still good.
                        change(screen) { it.copy(connecting = true, arriving = null) }
                    }
                    if (!lost) break
                    // When the server is back it goes on, and what was said about it goes away.
                    delay(1_000)
                    engine.sessions.awaitAnswer(screen.connectionId, RemoteTask(RemoteActivity.Folders, screen.path))
                }
            }
    }

    /** From the thread that reads. */
    private fun connected(screen: RemoteScreen.Folder) =
        mutableFolder.update { if (it?.shows(screen) == true && it.connecting) it.copy(connecting = false) else it }

    /**
     * First the files that would be missing because of their name, then the thumbnails, and at the end the
     * files whose name may say something else than what they are.
     */
    private suspend fun checkTypes(screen: RemoteScreen.Folder, content: RemoteFolder) {
        val (named, unnamed) =
            withContext(Dispatchers.Default) { content.unchecked.partition { RemoteMediaTypes.known(it.name) != null } }
        suspend fun check(folder: RemoteFolder, items: List<RemoteItem>) =
            withContext(engine.io) {
                try {
                    // The folder is already there, and nobody waits for this: it does not say that the server is away.
                    engine.folders.insisting(screen.connectionId, RemoteTask(RemoteActivity.Details, screen.path)) {
                        engine.folders.checkTypes(screen.connectionId, screen.path, folder, items) { next ->
                            // The ones that come in for their type are put by date, whatever the order was.
                            change(screen) { it.copy(content = next, sorted = it.sorted.takeIf { _ -> next.media === it.content?.media }) }
                        }
                    }
                } catch (error: RemoteStorageException) {
                    if (!error.isLost) throw error
                    mutableFolder.value?.takeIf { it.shows(screen) }?.content ?: folder
                }
            }
        // Thumbnails do not wait for this, which asks for each file.
        engine.enter(screen.connectionId, screen.path, orderOf(screen), content.media)
        val complete =
            try {
                check(content, unnamed)
            } finally {
                change(screen) { it.copy(checking = false) }
            }
        if (complete.media.size != content.media.size) {
            val media = withContext(Dispatchers.Default) { engine.folders.inOrder(complete.media, orderOf(screen)) }
            engine.enter(screen.connectionId, screen.path, orderOf(screen), media)
        }
        keepSelected(complete.files)
        if (named.isEmpty()) return
        engine.loadAhead.awaitDone(screen.connectionId, screen.path)
        val use = engine.store.data.value.settingsFor(screen.connectionId).loadAhead
        if (!use.allowed(engine.network())) return
        val checked = check(complete, named)
        // The ones that were something else than their name says get the thumbnail of what they are.
        if (checked.media !== complete.media) {
            val media = withContext(Dispatchers.Default) { engine.folders.inOrder(checked.media, orderOf(screen)) }
            engine.enter(screen.connectionId, screen.path, orderOf(screen), media)
        }
        keepSelected(checked.files)
    }

    private fun change(screen: RemoteScreen.Folder, next: (RemoteFolderState) -> RemoteFolderState) {
        mutableFolder.update { if (it?.connectionId == screen.connectionId && it.path == screen.path) next(it) else it }
        val content = mutableFolder.value?.takeIf { it.shows(screen) }?.content ?: return
        // Also called from the thread that reads the files.
        scope.launch { folderTree.know(screen.connectionId, screen.path, content) }
    }

    /** One of the kinds of files, for every way to see an album. */
    fun toggleFilter(value: PhotosFilter) {
        val now = mutableLibraryView.value
        now.toggled(value).let { if (it != now) setLibraryView(it) }
    }

    fun setSort(value: RemoteMediaSort) {
        if (value == RemoteMediaSort.Random) RemoteShuffle.again()
        mutableSort.value = value
        keep { it.copy(sort = value) }
        // These servers sort by themselves, and they have the names in an order of their own.
        val screen = mutableScreens.value.lastOrNull() as? RemoteScreen.Folder ?: return
        if (isSftp(screen.connectionId) && mutableFolder.value?.takeIf { it.shows(screen) }?.let { it.sorted != value } == true) {
            load(screen, retry = false, Tell.Nothing)
        } else if (mutableFolder.value?.let { it.shows(screen) && !it.loading && !it.checking && it.content != null } == true) {
            // While it is read or looked at, this comes at the end with the order of then.
            engine.enter(screen.connectionId, screen.path, orderOf(screen))
        }
    }

    /** The album that was opened, wherever in it the person is. */
    private fun openAlbum(data: RemoteAlbumsData? = mutableData.value): RemoteAlbum? {
        val screen = mutableScreens.value.album() ?: return null
        val connectionId = screen.place?.connectionId ?: return null
        val root = trailOf(screen).first()
        return data?.albums?.firstOrNull { it.connectionId == connectionId && it.path == root } ?: albumOf(connectionId, root)
    }

    private fun keep(change: (RemoteAlbum) -> RemoteAlbum) {
        val id = openAlbum()?.id ?: return
        scope.launch { save { data -> data.copy(albums = data.albums.map { if (it.id == id) change(it) else it }) } }
    }

    /** The photos and videos in the order of the grid; the viewer goes through the same ones. */
    fun visibleMedia(): List<RemoteMediaRef> {
        val folder = mutableFolder.value ?: return emptyList()
        val media = folder.content?.media ?: return emptyList()
        return visibleMedia(media, mutableLibraryView.value.filters, shownSort(folder.connectionId, media.size), mutableTaken.value, folder.sorted)
    }

    /** What the grid shows, which with the audio chosen is not for the viewer but can be selected all the same. */
    private fun shownFiles(): List<RemoteMediaRef> {
        val filters = mutableLibraryView.value.filters
        // With everything shown the audio is there too.
        if (PhotosFilter.Audio !in filters) return visibleMedia() + if (filters.isEmpty()) mutableFolder.value?.content?.sounds.orEmpty() else emptyList()
        val folder = mutableFolder.value ?: return emptyList()
        val sounds = folder.content?.sounds ?: return emptyList()
        return visibleMedia(sounds, emptySet(), shownSort(folder.connectionId, sounds.size), mutableTaken.value, sorted = null)
    }

    private fun protocolOf(connectionId: String, servers: List<RemoteProfile> = mutableConnections.value) =
        servers.firstOrNull { it.id == connectionId }?.protocol

    private fun isSftp(connectionId: String) = protocolOf(connectionId) == RemoteProtocol.SFTP

    /** What is ahead comes in the order of the grid. */
    private fun orderOf(screen: RemoteScreen.Folder) =
        shownSort(screen.connectionId, mutableFolder.value?.takeIf { it.shows(screen) }?.content?.media?.size ?: 0)

    /** The chosen order, or the closest one that a folder with so many files can have. */
    private fun shownSort(connectionId: String, files: Int) = mutableSort.value.nearest(offeredSorts(connectionId, files))

    /** The orders to choose from in a folder of a server with so many [files]. */
    fun offeredSorts(connectionId: String, files: Int): List<RemoteMediaSort> =
        remoteSorts(isSftp(connectionId), engine.sessions.serverSort(connectionId), files)

    fun offeredFolderSorts(connectionId: String): List<RemoteMediaSort> = folderSorts(isSftp(connectionId))

    fun offeredPhotoSorts(connectionId: String, servers: List<RemoteProfile> = mutableConnections.value): List<PhotosSort> =
        if (!connectionId.startsWith(JoinedMark)) offeredPhotoSorts(protocolOf(connectionId, servers))
        else {
            // One of them that cannot is enough.
            val scope = RemoteScreen.Joined(connectionId.removePrefix(JoinedMark).ifEmpty { null })
            val protocols = joinedAlbums(scope).map { protocolOf(it.connectionId, servers) }.distinct()
            protocols.map(::offeredPhotoSorts).reduceOrNull { all, some -> all.filter { it in some } } ?: PhotosSort.entries
        }

    /** What [RemoteLibraryState.connectionId] is for these albums. */
    fun timelineOf(screen: RemoteScreen.Joined): String = screen.id

    /** The albums of a server as one, or the ones of all of them. */
    fun openTogether(connectionId: String?) {
        clearSelection()
        open(RemoteScreen.Joined(connectionId))
    }

    /** The photos to go through from [ref] in the viewer. There can be tens of thousands, so only those nearby. */
    fun viewerMedia(ref: RemoteMediaRef): List<RemoteMediaRef> =
        if (allFiles() != null) shownTimeline()?.around(ref, ViewerReach) ?: listOf(ref)
        // One that a link led to is in another folder.
        else visibleMedia().near(ref, ViewerReach)

    /** The same for a slideshow, which goes on by itself and has no strip to fill. */
    fun slideshowMedia(ref: RemoteMediaRef): List<RemoteMediaRef> =
        if (allFiles() != null) shownTimeline()?.around(ref, SlideshowReach) ?: listOf(ref)
        else visibleMedia().near(ref, SlideshowReach)

    fun setLibraryView(view: RemoteLibraryView) {
        // Every other change goes through here too, and leaves the order alone.
        if (view.sort == PhotosSort.Random && view == mutableLibraryView.value) RemoteShuffle.again()
        val before = mutableLibraryView.value
        mutableLibraryView.value = view
        if (view.filters != before.filters && allFiles() == null) {
            val visible = shownFiles().toSet()
            mutableSelection.update { it.intersect(visible) }
        }
        if (view.copy(filters = before.filters) == before) return
        // The dates are kept for each album, and for all of them together where they are seen as one.
        val album = openAlbum()?.id
        scope.launch {
            save { data ->
                data.copy(
                    libraryView = view.copy(filters = emptySet(), grouping = if (album == null) view.grouping else data.libraryView.grouping),
                    albums = if (view.grouping == before.grouping) data.albums else data.albums.map { if (it.id == album) it.copy(grouping = view.grouping) else it },
                )
            }
        }
    }

    fun setGrouping(value: PhotosGrouping) = setLibraryView(mutableLibraryView.value.copy(grouping = value))

    /** Each album has the dates chosen for it. */
    private fun groupAsKept() {
        val data = mutableData.value ?: return
        val grouping = openAlbum(data)?.grouping ?: data.libraryView.grouping
        mutableLibraryView.update { it.copy(grouping = grouping) }
    }

    // Selection

    private fun keepSelected(files: List<List<RemoteMediaRef>>) = mutableSelection.update { it.stillIn(files) }

    fun selectDay(epochDay: Long) {
        val day = shownTimeline()?.onDay(epochDay) ?: return
        mutableSelection.update { it + day }
    }

    fun select(ref: RemoteMediaRef, selected: Boolean) = mutableSelection.update { if (selected) it + ref else it - ref }

    fun select(refs: List<RemoteMediaRef>, selected: Boolean) = mutableSelection.update { if (selected) it + refs else it - refs.toSet() }

    fun toggle(ref: RemoteMediaRef) = select(ref, ref !in mutableSelection.value)

    fun selectAll() {
        mutableSelection.value =
            (if (allFiles() != null) shownTimeline()?.refs.orEmpty() else shownFiles()).toSet()
    }

    fun clearSelection() {
        mutableSelection.value = emptySet()
    }

    // The viewer

    fun show(ref: RemoteMediaRef) {
        // Tapped before the app knew what it is.
        if (!ref.isMedia) return lookAndShow(ref)
        engine.show(ref)
        if (mutableScreens.value.lastOrNull() is RemoteScreen.Viewer) {
            mutableScreens.update { it.dropLast(1) + RemoteScreen.Viewer(ref) }
            openOriginal(ref, anyNetwork = false)
        } else open(RemoteScreen.Viewer(ref))
    }

    /** Reads the start of this one file ahead of everything else, and opens it as what it is. */
    private fun lookAndShow(ref: RemoteMediaRef) {
        val screen = mutableScreens.value.lastOrNull() as? RemoteScreen.Folder ?: return
        lookingJob?.cancel()
        lookingJob =
            scope.launch {
                engine.thumbnails.personWaits(ref.key)
                try {
                    val real = withContext(engine.io) { engine.folders.realType(ref, mayRead = true, RemoteTurn.First) }
                    if (mutableScreens.value.lastOrNull() != screen) return@launch
                    if (real == null) {
                        eventChannel.trySend(RemoteEvent.OtherFile(ref.name))
                        return@launch
                    }
                    // Its tile is the file from now on, and the viewer finds the others around it.
                    change(screen) { state -> state.copy(content = state.content?.found(screen.path, ref, real)) }
                    show(real)
                } catch (error: IOException) {
                    eventChannel.trySend(RemoteEvent.Problem(RemoteProblem.of(error)))
                } finally {
                    if (mutableOpening.value == null) engine.thumbnails.personWaits(null)
                }
            }
    }

    /** [anyNetwork] is the user's "open anyway" for this one file. */
    fun openOriginal(ref: RemoteMediaRef, anyNetwork: Boolean) {
        openingJob?.cancel()
        val now = System.nanoTime()
        // Photos that are only passed by, one swipe after another, are not asked for whole.
        val passing = openedAt?.let { now - it < PassingNanos } == true
        openedAt = now
        engine.show(ref)
        // Nothing else asks the server for anything meanwhile, and the file stays while it is seen.
        engine.autoLoader.giveWay(ViewerUse, true)
        engine.thumbnails.personWaits(ref.key)
        engine.cache.hold(ViewerUse, setOf(ref.key))
        mutableOpening.value = RemoteOpening(ref)
        openingJob =
            scope.launch {
                try {
                    val ready = withContext(engine.io) { engine.originals.cached(ref) != null }
                    if (!ready && !anyNetwork && !mayOpen(ref)) {
                        report(ref) { it.copy(problem = offNetworkProblem()) }
                        personServed()
                        return@launch
                    }
                    // A video starts from the server, so what it is has to be known before. A photo tells by itself.
                    if (ref.kind == MediaKind.Video && showReal(ref)) return@launch
                    if (ref.kind == MediaKind.Image) {
                        if (!ready && passing) delay(PassingMillis)
                        fetch(ref) { read -> report(ref) { it.copy(readBytes = read) } }
                        if (showReal(ref)) return@launch
                    }
                    report(ref) { it.copy(uri = uri(ref), readBytes = ref.size) }
                    if (ref.kind == MediaKind.Image) {
                        // The next one comes by itself where the settings allow it, so that swiping does not wait.
                        looks.tryEmit(RemoteInView(visible = listOf(ref), near = listOfNotNull(after(ref))))
                    }
                    // A video that is all here asks the server for nothing.
                    if (ready || ref.kind == MediaKind.Image) personServed()
                } catch (error: IOException) {
                    report(ref) { it.copy(problem = RemoteProblem.of(error)) }
                    // Nothing is on its way any more. The one that replaced this one still goes first.
                    if (isActive) personServed()
                }
            }
    }

    /** Goes on with [ref] as the other kind, when its contents say that it is not what its name says. */
    private suspend fun showReal(ref: RemoteMediaRef): Boolean {
        val real =
            withContext(engine.io) {
                // A photo that is all here is looked at on the device.
                val here = if (ref.kind == MediaKind.Image) engine.originals.cached(ref) else null
                if (here != null && !MediaHeader.saysVideo(here, ref.name)) null
                else engine.folders.realType(ref, mayRead = true, RemoteTurn.First)
            }
        if (real == null || real.kind == ref.kind || (mutableScreens.value.lastOrNull() as? RemoteScreen.Viewer)?.ref != ref) return false
        show(real)
        return true
    }

    private fun after(ref: RemoteMediaRef): RemoteMediaRef? {
        val all = viewerMedia(ref)
        return all.getOrNull(all.indexOf(ref) + 1)?.takeIf { it.kind == MediaKind.Image }
    }

    private suspend fun fetch(ref: RemoteMediaRef, onProgress: (Long) -> Unit) {
        val job = kotlinx.coroutines.currentCoroutineContext()[Job]!!
        withContext(engine.io) {
            engine.originals.fetch(ref, RemoteWish.Asked, resume = true) {
                if (!job.isActive) throw RemoteStorageException(RemoteFailure.CANCELLED)
                onProgress(it)
            }
        }
    }

    private fun report(ref: RemoteMediaRef, next: (RemoteOpening) -> RemoteOpening) =
        mutableOpening.update { if (it?.ref == ref) next(it) else it }

    /** Ends [openOriginal] for a viewer that is not one of [screens], unless it went on to another file. */
    fun closeOriginal(ref: RemoteMediaRef) {
        if (mutableOpening.value?.ref == ref) closeOpening()
    }

    private fun closeOpening() {
        lookingJob?.cancel()
        openingJob?.cancel()
        mutableOpening.value = null
        engine.cache.hold(ViewerUse, emptySet())
        personServed()
    }

    /** Everything that waited for the person goes on. */
    private fun personServed() {
        engine.thumbnails.personWaits(null)
        engine.autoLoader.giveWay(ViewerUse, false)
    }

    private fun mayOpen(ref: RemoteMediaRef): Boolean =
        engine.store.data.value.settingsFor(ref.connectionId).mayOpen(ref.kind, engine.network())

    private fun offNetworkProblem() =
        if (engine.network() == null) RemoteProblem.Connection else RemoteProblem.NotAllowedOnNetwork

    // Sending, saving and changing files

    fun share(refs: List<RemoteMediaRef>, withoutLocation: Boolean = false) {
        if (refs.size > MaxShared) eventChannel.trySend(RemoteEvent.TooManyToShare(MaxShared))
        else prepare(refs) { if (it.size == refs.size) eventChannel.send(RemoteEvent.Share(it, withoutLocation)) }
    }

    fun edit(ref: RemoteMediaRef) = prepare(listOf(ref)) { done -> done.forEach { eventChannel.send(RemoteEvent.Edit(it)) } }

    /** Brings the complete file of [ref] and then does [action], for what cannot work from the server. */
    fun whenComplete(ref: RemoteMediaRef, action: suspend () -> Unit) = prepare(listOf(ref)) { if (it.isNotEmpty()) action() }

    private fun prepare(refs: List<RemoteMediaRef>, onReady: suspend (List<RemoteMediaRef>) -> Unit) {
        clearSelection()
        // Another app or the editor reads them at its own pace: they stay until something else is sent.
        engine.cache.hold(PreparedUse, refs.mapTo(HashSet()) { it.key })
        start(
            RemoteTransferKind.Prepare,
            refs,
            onFinish = { done ->
                done.forEach(engine::show)
                onReady(done)
            },
        ) { ref, item ->
            engine.originals.fetch(ref, activity = RemoteActivity.Downloads, onProgress = item::progress)
        }
    }

    fun download(refs: List<RemoteMediaRef>) {
        clearSelection()
        start(RemoteTransferKind.Download, refs) { ref, item ->
            saver.save(ref, albumOf(ref)?.name ?: ref.path.parent?.name.orEmpty()) { output -> engine.originals.copy(ref, output, item::progress) }
        }
    }

    fun upload(connectionId: String, folder: RemotePath, files: List<RemoteUpload>) {
        val started =
            engine.transfers.start(
                RemoteTransferKind.Upload,
                files,
                RemoteUpload::name,
                RemoteUpload::size,
                onFinish = { refreshAfterChange(connectionId, folder) },
            ) { file, item ->
                val name = engine.changes.upload(connectionId, folder, file, item::progress)
                if (name != file.name) item.renamed(file.name, name)
            }
        if (!started) eventChannel.trySend(RemoteEvent.Busy)
    }

    fun move(refs: List<RemoteMediaRef>, target: RemotePath) {
        mutableDialog.value = null
        confirmed { pass ->
            clearSelection()
            start(RemoteTransferKind.Move, refs, onFinish = { changed(refs, target) }) { ref, _ ->
                engine.changes.move(pass, ref.connectionId, ref.path, target)
                if (ref.isAudio) engine.onGone(ref.connectionId, ref.path)
                engine.tellPhotos { moved(ref.connectionId, ref.path, target.child(ref.name)) }
            }
        }
    }

    /** What the person asked for, once they confirmed that it is them if the app asks for that. */
    private fun confirmed(block: suspend (RemoteDestructiveLock.Pass) -> Unit) {
        scope.launch { lock.pass()?.let { block(it) } }
    }

    fun delete(refs: List<RemoteMediaRef>) {
        mutableDialog.value = null
        confirmed { pass ->
            clearSelection()
            start(
                RemoteTransferKind.Delete,
                refs,
                onFinish = { done ->
                    // The viewer cannot stay on a photo that is gone.
                    val open = mutableScreens.value.lastOrNull() as? RemoteScreen.Viewer
                    if (open != null && open.ref in done) scope.launch { back() }
                    mutableDeleted.tryEmit(done)
                    engine.tellPhotos { done.forEach { deleted(it.connectionId, it.path) } }
                    changed(refs)
                },
            ) { ref, _ ->
                engine.changes.delete(pass, ref.connectionId, ref.path, directory = false)
                if (ref.isAudio) engine.onGone(ref.connectionId, ref.path)
            }
        }
    }

    private fun start(
        kind: RemoteTransferKind,
        refs: List<RemoteMediaRef>,
        onFinish: suspend (List<RemoteMediaRef>) -> Unit = {},
        each: (RemoteMediaRef, RemoteTransfers.Item) -> Unit,
    ) {
        if (refs.isEmpty()) return
        val sized = kind == RemoteTransferKind.Prepare || kind == RemoteTransferKind.Download
        val started = engine.transfers.start(kind, refs, { it.name }, { if (sized) it.size else 0 }, onFinish, each)
        if (!started) eventChannel.trySend(RemoteEvent.Busy)
    }

    fun rename(ref: RemoteMediaRef, name: String) = change(ref.connectionId, ref.path.parent!!) {
        val renamed = engine.changes.rename(ref.connectionId, ref.path, name)
        engine.tellPhotosNow { moved(ref.connectionId, ref.path, renamed) }
        // It may be waiting to be played, by the name it had.
        if (ref.isAudio) engine.onGone(ref.connectionId, ref.path)
        val open = mutableScreens.value.lastOrNull() as? RemoteScreen.Viewer
        if (open?.ref == ref) scope.launch { back() }
    }

    fun renameFolder(connectionId: String, path: RemotePath, name: String) = change(connectionId, path.parent!!) {
        val renamed = engine.changes.rename(connectionId, path, name)
        // Before the albums follow it, or their photos would be taken for gone.
        engine.tellPhotosNow { moved(connectionId, path, renamed) }
        engine.onGone(connectionId, path)
        // Albums that point at the folder or inside it follow it, and so does what they leave out.
        engine.store.update { it.withFolderRenamed(connectionId, path, renamed) }
    }

    /** Leaves the folder if it is the open one. */
    fun deleteFolder(connectionId: String, path: RemotePath) {
        mutableDialog.value = null
        confirmed { pass ->
            if ((mutableScreens.value.lastOrNull() as? RemoteScreen.Folder)?.path == path) back()
            change(connectionId, path.parent!!) {
                engine.changes.delete(pass, connectionId, path, directory = true)
                engine.onGone(connectionId, path)
                engine.tellPhotosNow { deleted(connectionId, path) }
            }
        }
    }

    fun createFolder(connectionId: String, parent: RemotePath, name: String) = change(connectionId, parent) {
        engine.changes.createFolder(connectionId, parent, name)
        // Empty on purpose: something is about to go in it.
        foldersMade.update { it + parent.child(name) }
    }

    private fun change(connectionId: String, folder: RemotePath, block: suspend () -> Unit) {
        mutableDialog.value = null
        scope.launch {
            try {
                withContext(engine.io) { block() }
            } catch (error: IOException) {
                eventChannel.send(RemoteEvent.Problem(RemoteProblem.of(error)))
            }
            refreshAfterChange(connectionId, folder)
        }
    }

    private fun changed(refs: List<RemoteMediaRef>, target: RemotePath? = null) =
        refreshAfterChange(refs.first().connectionId, *(refs.map { it.path.parent!! } + listOfNotNull(target)).distinct().toTypedArray())

    private fun refreshAfterChange(connectionId: String, vararg folders: RemotePath) {
        engine.tellPhotos { changed(connectionId, folders.asList()) }
        engine.library.refresh(connectionId, folders.asList())
        engine.joined.refresh(connectionId, folders.asList())
        scope.launch { folderTree.changed(connectionId, folders.asList()) }
        val open = mutableFolder.value
        if (open?.connectionId != connectionId || open.path !in folders) return
        scope.launch {
            if (allFiles() == null) reloadFolder(Tell.Nothing)
            // Read again when going back to the folders.
            else mutableFolder.value = null
        }
    }

    // Albums and settings

    fun albumOf(ref: RemoteMediaRef): RemoteAlbum? = albumOf(ref.connectionId, ref.path)

    /** Where choosing folders begins: beside the backup folder, or as close above it as this user can see. */
    suspend fun firstFolder(connectionId: String): RemotePath =
        withContext(engine.io) {
            val root = RemotePath.parse(engine.connection(connectionId)?.root.orEmpty())
            var path = root.parent ?: root
            while (path.segments.isNotEmpty()) {
                try {
                    engine.folders.load(connectionId, path, first = true)
                    break
                } catch (error: IOException) {
                    val problem = RemoteProblem.of(error)
                    // Going up does not help when the server itself cannot be reached.
                    if (problem != RemoteProblem.NotFound && problem != RemoteProblem.Permission) break
                    path = path.parent!!
                }
            }
            path
        }

    /**
     * With [links] too where the person chooses among the whole server; inside an album they can lead out of it.
     * Hidden folders come marked, for the picker to show them only when asked. What was left out of the albums is
     * only there where the albums are chosen, to be able to bring it back.
     */
    suspend fun folderNames(connectionId: String, path: RemotePath, links: Boolean): RemoteFolderChoices =
        withContext(engine.io) {
            engine.sessions.retry(connectionId)
            RemoteFolderChoices(
                engine.folders.load(connectionId, path, maxAgeMillis = 60_000, first = true, hidden = true, all = links).choices(links),
                showHidden = engine.store.data.value.settingsFor(connectionId).showHidden,
            )
        }

    /** The album that holds [path]; the innermost one when an album is inside another. */
    fun albumOf(connectionId: String, path: RemotePath): RemoteAlbum? =
        mutableData.value?.albums
            ?.filter { it.connectionId == connectionId && it.path.contains(path) }
            ?.maxByOrNull { it.path.segments.size }

    fun addAlbums(albums: List<RemoteAlbum>) {
        scope.launch {
            var added = emptySet<String>()
            val saved =
                save { data ->
                    val next = data.withAlbums(albums)
                    added = next.albums.map { it.id }.toSet() - data.albums.map { it.id }.toSet()
                    next
                }
            // The folders stay chosen, to try again.
            if (!saved) return@launch
            if (added.isNotEmpty()) {
                // Before leaving: it is what decides where to go.
                mutableAdded.value = added
                clearSelection()
                close()
                return@launch
            }
            mutableScreens.update { screens -> screens.filterNot { it is RemoteScreen.ChooseServer || it is RemoteScreen.ChooseFolders } }
            mutableScreens.value.lastOrNull()?.let(::entered) ?: leave()
        }
    }

    /** Leaves exactly these [albums] of one server in Collections. Nothing changes on the server. */
    fun saveFolders(connectionId: String, albums: List<RemoteAlbum>) {
        scope.launch {
            val before = engine.store.data.value.albums.mapTo(HashSet()) { it.id }
            // The folders stay chosen, to try again.
            if (!save { it.withAlbumsOf(connectionId, albums) }) return@launch
            albumsChanged(connectionId)
            val added = albums.map { it.id }.toSet() - before
            if (added.isNotEmpty() && mutableScreens.value.none { it is RemoteScreen.ServerSettings }) {
                // Before leaving: it is what decides where to go.
                mutableAdded.value = added
                close()
                return@launch
            }
            mutableScreens.update { screens -> screens.filterNot { it is RemoteScreen.ChooseServer || it is RemoteScreen.ChooseFolders } }
            mutableScreens.value.lastOrNull()?.let(::entered) ?: leave()
        }
    }

    /** Stops what was under way with the folders as they were, and leaves the screens of the ones that are gone. */
    private suspend fun albumsChanged(connectionId: String) {
        folderJob?.cancel()
        engine.library.forget(connectionId)
        engine.joined.forget()
        folderTree.forgetNames()
        clearSelection()
        mutableFolder.value = null
        withContext(engine.io) { engine.forgetIfUnused(connectionId) }
        mutableScreens.update { it.within(engine.store.data.value, connectionId) }
    }

    fun forgetAdded() {
        mutableAdded.value = emptySet()
    }

    fun renameAlbum(album: RemoteAlbum, name: String) {
        mutableDialog.value = null
        scope.launch {
            save { data -> data.copy(albums = data.albums.map { if (it.id == album.id) it.copy(name = name.trim()) else it }) }
        }
    }

    fun removeAlbum(album: RemoteAlbum) {
        mutableDialog.value = null
        scope.launch {
            if (!save { it.withoutAlbum(album.id) }) return@launch
            albumsChanged(album.connectionId)
            // From the settings of the server the person goes on with its other folders.
            if (mutableScreens.value.lastOrNull() !is RemoteScreen.ServerSettings) close()
        }
    }

    /** Whether the photos of the folders of servers are also in Photos: of one, or of all that do not say it themselves. */
    fun showInPhotos(album: RemoteAlbum?, shown: Boolean) {
        scope.launch {
            save { data ->
                if (album == null) data.copy(inPhotos = shown)
                else data.copy(albums = data.albums.map { if (it.id == album.id) it.copy(inPhotos = shown) else it })
            }
        }
    }

    fun updateSettings(change: (RemoteAlbumSettings) -> RemoteAlbumSettings) {
        mutableDialog.value = null
        scope.launch { saveSettings { it.copy(settings = change(it.settings)) } }
    }

    private suspend fun saveSettings(change: (RemoteAlbumsData) -> RemoteAlbumsData) {
        val before = engine.store.data.value
        save(change)
        engine.autoLoader.changed()
        val after = engine.store.data.value
        val several = mutableScreens.value.album() as? RemoteScreen.Joined
        val open =
            if (several != null) joinedAlbums(several, after).map { it.connectionId }.distinct()
            else listOf(mutableFolder.value?.connectionId ?: allFiles()?.connectionId ?: return)
        fun changed(id: String): Boolean {
            val was = before.settingsFor(id)
            val now = after.settingsFor(id)
            return was.readTypes != now.readTypes || was.showHidden != now.showHidden
        }
        if (open.any(::changed)) {
            // Which files are photos, or which folders are shown, is decided in another way now.
            engine.library.forget()
            engine.joined.forget()
            folderTree.forgetNames()
            mutableFolder.value = null
            // Nothing happens here from the settings; the folders are read again when going back to them.
            mutableScreens.value.lastOrNull()?.let(::entered)
        }
    }

    /** Shows or hides the hidden folders of one server: in its albums, and where its folders are chosen. */
    fun showHidden(connectionId: String, show: Boolean) {
        scope.launch { saveSettings { it.showingHidden(connectionId, show) } }
    }

    fun updateOverrides(connectionId: String, change: (RemoteServerOverrides) -> RemoteServerOverrides) {
        mutableDialog.value = null
        scope.launch { saveSettings { it.withOverrides(connectionId, change) } }
    }

    fun setSlowWhenHot(on: Boolean) {
        scope.launch { save { it.copy(slowWhenHot = on) } }
    }

    fun setSlowWhenSaving(on: Boolean) {
        scope.launch { save { it.copy(slowWhenSaving = on) } }
    }

    fun setCacheLimit(megabytes: Int) {
        scope.launch { engine.setCacheLimit(megabytes) }
    }

    /** Everything saved on the device from servers, except what is being used at this moment. */
    fun clearSaved() {
        scope.launch(engine.io) {
            engine.cache.clear()
            engine.autoLoader.changed()
        }
    }

    /** False when there was no room for it, which is also said. */
    private suspend fun save(change: (RemoteAlbumsData) -> RemoteAlbumsData): Boolean =
        withContext(engine.io) {
            try {
                engine.store.update(change)
                true
            } catch (_: IOException) {
                eventChannel.send(RemoteEvent.Problem(RemoteProblem.NoSpace))
                false
            }
        }

    private companion object {
        const val ViewerReach = 300
        const val SlideshowReach = 5_000
        const val MaxShared = 500
        const val ViewerUse = "viewer"
        const val PassingNanos = 700_000_000L
        const val PassingMillis = 250L
        const val PreparedUse = "prepared"
    }

    fun ask(dialog: RemoteDialog) {
        mutableDialog.value = dialog
    }

    fun dismissDialog() {
        mutableDialog.value = null
    }
}

/** The ones around [ref], up to [reach] on each side. */
internal fun List<RemoteMediaRef>.near(ref: RemoteMediaRef, reach: Int): List<RemoteMediaRef> {
    val at = indexOfFirst { it.path == ref.path }
    return if (at < 0) listOf(ref) else subList(maxOf(0, at - reach), minOf(size, at + reach + 1)).toList()
}

internal fun visibleMedia(
    media: List<RemoteMediaRef>,
    filters: Set<PhotosFilter>,
    sort: RemoteMediaSort,
    taken: RemoteTaken = RemoteTaken.Unread,
    /** The order that [media] are in already, if they are in one. */
    sorted: RemoteMediaSort? = RemoteMediaSort.Newest,
): List<RemoteMediaRef> {
    val filtered =
        when {
            filters.isEmpty() -> media
            // Not among the photos and videos, so the viewer has none.
            PhotosFilter.Audio in filters -> emptyList()
            else -> media.only(filters)
        }
    if (sort == sorted && taken === RemoteTaken.Unread) return filtered
    if (filtered is RemoteMediaRows) return filtered.inOrder(sort, taken = taken::of)
    val name = compareBy<RemoteMediaRef, String>(NaturalNames) { it.name }
    fun newestFirst(date: (RemoteMediaRef) -> Long) = filtered.sortedWith(compareByDescending(date).then(name))
    return when (sort) {
        RemoteMediaSort.TakenNewest -> newestFirst(taken::of)
        RemoteMediaSort.TakenOldest -> newestFirst(taken::of).asReversed()
        RemoteMediaSort.Newest -> newestFirst(RemoteMediaRef::modifiedMillis)
        RemoteMediaSort.Oldest -> newestFirst(RemoteMediaRef::modifiedMillis).asReversed()
        RemoteMediaSort.Name -> filtered.sortedWith(name)
        RemoteMediaSort.NameDescending -> filtered.sortedWith(name).asReversed()
        RemoteMediaSort.NameExact -> filtered.sortedWith(compareBy(ExactNames) { it.name })
        RemoteMediaSort.NameExactDescending -> filtered.sortedWith(compareByDescending(ExactNames) { it.name })
        RemoteMediaSort.Largest -> filtered.sortedWith(compareByDescending<RemoteMediaRef> { it.size }.then(name))
        RemoteMediaSort.Smallest -> filtered.sortedWith(compareByDescending<RemoteMediaRef> { it.size }.then(name)).asReversed()
        RemoteMediaSort.Random -> filtered.sortedBy { RemoteShuffle.rank(it) }
    }
}

private fun List<RemoteMediaRef>.only(filters: Set<PhotosFilter>): List<RemoteMediaRef> =
    if (this is RemoteMediaRows) {
        // Without making an object for each one.
        val picks = picked.pick { row -> (types[row] ?: RemoteMediaTypes.mimeType(table.rows.name(row))).let { filters.show(RemoteMediaTypes.kindOf(it), it) } }
        RemoteMediaRows(table, picks, types)
    } else filter { filters.show(it.kind, it.mimeType) }

/**
 * The folders of a folder in the order chosen for its files. A server does not say how much a folder holds, so by size
 * they go by name.
 */
internal fun List<RemoteItem>.foldersInOrder(sort: RemoteMediaSort): List<RemoteItem> =
    when (sort) {
        RemoteMediaSort.Newest, RemoteMediaSort.TakenNewest -> sortedWith(compareByDescending<RemoteItem> { it.modifiedMillis }.thenBy(NaturalNames) { it.name })
        RemoteMediaSort.Oldest, RemoteMediaSort.TakenOldest -> sortedWith(compareBy<RemoteItem> { it.modifiedMillis }.thenBy(NaturalNames) { it.name })
        RemoteMediaSort.NameDescending -> sortedWith(compareByDescending(NaturalNames) { it.name })
        RemoteMediaSort.NameExact -> sortedWith(compareBy(ExactNames) { it.name })
        RemoteMediaSort.NameExactDescending -> sortedWith(compareByDescending(ExactNames) { it.name })
        RemoteMediaSort.Name, RemoteMediaSort.Largest, RemoteMediaSort.Smallest -> sortedWith(compareBy(NaturalNames) { it.name })
        RemoteMediaSort.Random -> sortedBy { RemoteShuffle.rank(it.name) }
    }

/** Character by character, "10" before "2", whatever the capital letters. */
internal val ExactNames: Comparator<String> = String.CASE_INSENSITIVE_ORDER.then(naturalOrder())

/** The random order of files on servers. One shuffle until it is chosen again, so the grid and the viewer agree. */
internal object RemoteShuffle {
    private val mutableSeed = MutableStateFlow(kotlin.random.Random.nextLong())
    val seed: StateFlow<Long> = mutableSeed.asStateFlow()

    fun again() {
        mutableSeed.value = kotlin.random.Random.nextLong()
    }

    fun rank(ref: RemoteMediaRef): Long = rank(ref.path.segments.hashCode())

    fun rank(name: String): Long = rank(name.hashCode())

    private fun rank(hash: Int): Long = ShuffleOrder.rank(hash.toLong() and 0xffffffffL, seed.value)
}

/** What can be selected in a folder: its photos and videos, and its audio. */
internal val RemoteFolder.files: List<List<RemoteMediaRef>>
    get() = listOf(media, sounds)

/** These without what is gone or changed, and with the files that turned out to be something else than their name said. */
internal fun Set<RemoteMediaRef>.stillIn(files: List<List<RemoteMediaRef>>): Set<RemoteMediaRef> {
    if (isEmpty()) return this
    val paths = mapTo(HashSet()) { it.connectionId to it.path }
    val now = files.flatMap { list -> list.filter { it.connectionId to it.path in paths } }.associateBy { it.connectionId to it.path }
    return mapNotNullTo(LinkedHashSet()) { old ->
        now[old.connectionId to old.path]?.takeIf { it.size == old.size && it.modifiedMillis == old.modifiedMillis }
    }
}

/** The folder once the file tapped as [tapped] turned out to be [real]: one of the photos and videos around it. */
internal fun RemoteFolder.found(folder: RemotePath, tapped: RemoteMediaRef, real: RemoteMediaRef): RemoteFolder {
    val item = RemoteItem(tapped.name, directory = false, size = tapped.size, modifiedMillis = tapped.modifiedMillis)
    val type = RemoteFileType(tapped.size, tapped.modifiedMillis, real.mimeType)
    return corrected(tapped.connectionId, folder, listOf(item), mapOf(tapped.name to type))
}
