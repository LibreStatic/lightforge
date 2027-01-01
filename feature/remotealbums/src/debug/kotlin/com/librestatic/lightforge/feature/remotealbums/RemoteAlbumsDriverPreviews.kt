package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.feature.photos.rememberTimelineDensityState
import com.librestatic.lightforge.feature.photos.newTimelineDensityState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.flow.MutableStateFlow
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onStart

// Debug-only, zero-argument entry points for tools/compose-driver. They run the real screens of remote
// albums on fake folders and drawn pictures; nothing here connects to anything.

private val nas =
    RemoteProfile(
        id = "11111111-1111-4111-8111-111111111111",
        name = "Home NAS",
        protocol = RemoteProtocol.SFTP,
        host = "nas.local",
        username = "photos",
        root = "/backups",
    )
private val router =
    RemoteProfile(
        id = "22222222-2222-4222-8222-222222222222",
        name = "Router disk",
        protocol = RemoteProtocol.FTP,
        host = "router.local",
        username = "guest",
        root = "/",
        tls = false,
    )
private val album = RemotePath(listOf("photos", "Family trips"))

private fun previewFolder(path: RemotePath, folders: List<String>, count: Int, links: List<String> = emptyList()) =
    remoteFolder(
        nas.id,
        path,
        folders.map { RemoteItem(it, true, 0, 0) } +
            links.map { RemoteItem(it, false, 0, 0, link = true, target = "..") } +
            List(count) {
                val name = if (it % 7 == 3) "VID_%04d.mp4".format(it) else "IMG_%04d.jpg".format(it)
                RemoteItem(name, false, 4_200_000L + it, 1_790_000_000_000 - it * 86_400_000L)
            },
        truncated = false,
        readAtMillis = System.currentTimeMillis() - 7 * 60_000,
    )

/** One video that is being made ready among others that are not. */
private val PreviewArriving = setOf(RemoteMediaRef(nas.id, album.child("VID_0003.mp4"), 4_200_003L, 1_790_000_000_000 - 3 * 86_400_000L, MediaKind.Video))

private object PreviewPictures : RemotePictures {
    /** Some photos have no picture yet, as while a real folder loads. */
    private fun missing(ref: RemoteMediaRef) = ref.size % 11 == 5L

    override fun cached(ref: RemoteMediaRef): Bitmap? {
        if (missing(ref)) return null
        val hue = (ref.size * 47 % 360).toFloat()
        val bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val colors = intArrayOf(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.9f)), android.graphics.Color.HSVToColor(floatArrayOf((hue + 50) % 360, 0.6f, 0.45f)))
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 60f, 160f, colors, null, Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawRect(0f, 0f, 160f, 160f, paint)
        return bitmap
    }

    override suspend fun load(ref: RemoteMediaRef, show: (Bitmap) -> Unit): Boolean = cached(ref)?.let(show) != null

    override fun durationMillis(ref: RemoteMediaRef) = if (ref.kind == MediaKind.Video) 73_000L else 0L

    override val arriving = MutableStateFlow(PreviewArriving)

    override suspend fun cover(connectionId: String, path: RemotePath, mayRead: Boolean, link: Boolean) =
        RemoteMediaRef(connectionId, path.child("cover.jpg"), path.name.length * 13L, 0, MediaKind.Image)

    override suspend fun previews(connectionId: String, root: RemotePath, path: RemotePath, mayRead: Boolean, link: Boolean) =
        if (link || path.name == "School") emptyList()
        else List(when (path.name) { "Beach days" -> 1; "2025 Lisbon" -> 2; else -> 3 }) {
            RemoteMediaRef(connectionId, path.child("cover$it.jpg"), path.name.length * 13L + it * 3, 0, MediaKind.Image)
        }
}

@Composable
private fun Host(content: @Composable () -> Unit) {
    LightforgeTheme { Surface(Modifier.fillMaxSize()) { content() } }
}

@Composable
private fun FolderPreview(
    state: RemoteFolderState,
    trail: List<RemotePath> = listOf(album),
    loadAhead: RemoteLoadAheadState? = null,
    allowChanges: Boolean = false,
    selected: Int = 0,
) = Host {
    var selection by remember { mutableStateOf(state.content?.media.orEmpty().take(selected).toSet()) }
    var chosen by remember { mutableStateOf(RemoteLibraryView()) }
    var sort by remember { mutableStateOf(RemoteMediaSort.Newest) }
    RemoteAlbumFrame(remoteFolderView(
        state = state,
        title = trail.last().name,
        serverName = nas.name,
        trail = trail,
        pictures = PreviewPictures,
        actions =
            RemoteFolderActions(
                onSelect = { ref, on -> selection = if (on) selection + ref else selection - ref },
                onClearSelection = { selection = emptySet() },
                onFilter = { chosen = chosen.toggled(it) },
                onGrouping = { chosen = chosen.copy(grouping = it) },
                onSort = { sort = it },
                onRenameAlbum = {},
                onRemoveAlbum = {},
                onMode = {},
            ),
        filters = chosen.filters,
        grouping = chosen.grouping,
        sort = sort,
        selection = selection,
        loadAhead = loadAhead,
        allowChanges = allowChanges,
    ))
}

private val shownFolder = previewFolder(album, listOf("2024 Patagonia", "2025 Lisbon", "Beach days", "Grandparents", "School"), 40, links = listOf("Everything"))

@Composable
fun RemoteFolderPreview() =
    FolderPreview(
        RemoteFolderState(nas.id, album, shownFolder, loading = false),
        loadAhead = RemoteLoadAheadState(nas.id, album, done = 18, total = 64),
    )

private val treeFolders =
    mapOf(
        album to
            listOf(
                "2023 Bariloche", "2024 Patagonia", "2025 Lisbon", "2026 A very long trip by train through the north", "Beach days",
                "Birthdays", "Garden", "Grandparents", "Old camera", "School", "Weddings",
            ),
        album.child("2025 Lisbon") to listOf("Alfama and the river", "Belém", "Sintra"),
        album.child("2025 Lisbon").child("Sintra") to listOf("Morning", "Palace"),
        album.child("Birthdays") to listOf("Ana", "Leo"),
    )

/** The covers take a while, and one folder has none. */
private object SlowPictures : RemotePictures by PreviewPictures {
    override suspend fun cover(connectionId: String, path: RemotePath, mayRead: Boolean, link: Boolean): RemoteMediaRef? {
        if (link || !mayRead || path.name == "Garden") return null
        delay(4_000)
        return PreviewPictures.cover(connectionId, path, mayRead, link)
    }

    override suspend fun previews(connectionId: String, root: RemotePath, path: RemotePath, mayRead: Boolean, link: Boolean): List<RemoteMediaRef> {
        if (link || !mayRead || path.name == "Garden") return emptyList()
        delay(4_000)
        return PreviewPictures.previews(connectionId, root, path, mayRead, link)
    }
}

/** An album that can be walked through, with its list of folders. */
@Composable
private fun AlbumPreview(first: RemoteFolderView, start: RemotePath = album) = Host {
    fun content(path: RemotePath) =
        previewFolder(path, treeFolders[path].orEmpty(), if (path == album) 30 else 12, if (path == album) listOf("Everything") else emptyList())
    fun names(path: RemotePath) = content(path).let { read -> RemoteTreeState.Names(read.folders.map { it.name }, read.links.map { it.name }) }
    var view by remember { mutableStateOf(first) }
    var hidden by remember { mutableStateOf(false) }
    var tree by remember {
        val way = album.downTo(start)
        mutableStateOf(RemoteTreeState(nas.id, album, start, known = way.associateWith(::names), expanded = way.toSet()))
    }
    val path = tree.selected
    RemoteAlbumFrame(remoteFolderView(
        state = RemoteFolderState(nas.id, path, remember(path) { content(path) }, loading = false),
        title = path.name,
        serverName = nas.name,
        trail = album.downTo(path),
        pictures = SlowPictures,
        actions =
            RemoteFolderActions(
                onBack = { path.parent?.takeIf(album::contains)?.let { tree = tree.copy(selected = it) } },
                onOpenFolder = {
                    val way = album.downTo(it)
                    tree = tree.copy(selected = it, known = tree.known + way.associateWith(::names), expanded = tree.expanded + way)
                },
                onToggleFolder = {
                    tree =
                        if (it in tree.expanded) tree.copy(expanded = tree.expanded - it)
                        else tree.copy(expanded = tree.expanded + it, known = tree.known + (it to names(it)))
                },
                onFolderList = { view = view.copy(list = it) },
                onMode = {},
                onSeparate = { view = view.copy(separate = it) },
                onShowHidden = { hidden = it },
            ),
        view = view,
        tree = tree,
        rootName = album.name,
        showHidden = hidden,
    ))
}

@Composable
fun RemoteAlbumTreePreview() = AlbumPreview(RemoteFolderView())

@Composable
fun RemoteAlbumTreeInsidePreview() = AlbumPreview(RemoteFolderView(), album.child("2025 Lisbon").child("Sintra"))

@Composable
fun RemoteAlbumCompactPreview() = AlbumPreview(RemoteFolderView(RemoteFolderList.Compact), album.child("2025 Lisbon"))

@Composable
fun RemoteAlbumSeparatePreview() = AlbumPreview(RemoteFolderView(separate = true))

/** Audio with and without a cover; the photos of the same folder are in the other filters. */
@Composable
fun RemoteFolderAudioPreview() =
    FolderPreview(
        RemoteFolderState(
            nas.id, album,
            remoteFolder(
                nas.id, album,
                List(9) { RemoteItem("%02d A song with a long name.mp3".format(it + 1), false, 5_000_000L + it, 1_790_000_000_000 - it * 86_400_000L) },
                truncated = false, readAtMillis = System.currentTimeMillis(),
            ),
            loading = false,
        )
    )

@Composable
fun RemoteFolderReadingPreview() = FolderPreview(RemoteFolderState(nas.id, album, shownFolder, loading = true))

@Composable
fun RemoteFolderNewsPreview() =
    FolderPreview(
        RemoteFolderState(nas.id, album, shownFolder.copy(readAtMillis = System.currentTimeMillis()), loading = false, news = RemoteNews(added = 12, id = 1)),
    )

@Composable
fun RemoteFolderFullPreview() =
    FolderPreview(
        RemoteFolderState(nas.id, album, shownFolder, loading = false),
        loadAhead = RemoteLoadAheadState(nas.id, album, done = 18, total = 64, status = RemoteLoadAheadState.Status.Full),
    )

@Composable
fun RemoteLinkBlockedPreview() = Host { RemoteLinkBlockedDialog("Everything") {} }

@Composable
fun RemoteFolderOfflinePreview() {
    val inside = album.child("2025 Lisbon")
    FolderPreview(
        RemoteFolderState(nas.id, inside, previewFolder(inside, emptyList(), 25), loading = false, problem = RemoteProblem.Connection),
        trail = listOf(album, inside),
    )
}

@Composable
fun RemoteFolderSelectionPreview() =
    FolderPreview(RemoteFolderState(nas.id, album, previewFolder(album, emptyList(), 40), loading = false), allowChanges = true, selected = 3)

@Composable
fun RemoteFolderErrorPreview() = FolderPreview(RemoteFolderState(nas.id, album, loading = false, problem = RemoteProblem.Password))

@Composable
fun RemoteFolderEmptyPreview() =
    FolderPreview(RemoteFolderState(nas.id, album, previewFolder(album, emptyList(), 0), loading = false))

@Composable
fun RemoteFolderConnectingPreview() = FolderPreview(RemoteFolderState(nas.id, album))

private val previewLibrary =
    List(260) {
        val name =
            when {
                it % 9 == 4 -> "VID_%04d.mp4".format(it)
                it % 23 == 7 -> "raw_%04d.dng".format(it)
                it % 31 == 11 -> "party_%04d.gif".format(it)
                else -> "IMG_%04d.jpg".format(it)
            }
        val file = RemotePath(listOf("photos", "trip ${it / 40}", name))
        RemoteMediaRef(nas.id, file, 4_200_000L + it, 1_790_000_000_000 - it * 9_000_000L, RemoteMediaTypes.kind(name)!!)
    }

@Composable
private fun LibraryPreview(state: RemoteLibraryState, selected: Int = 0, allowChanges: Boolean = false) = Host {
    var view by remember { mutableStateOf(RemoteLibraryView()) }
    var selection by remember { mutableStateOf(state.media.take(selected).toSet()) }
    val actions =
        RemoteFolderActions(
            onSelect = { ref, on -> selection = if (on) selection + ref else selection - ref },
            onClearSelection = { selection = emptySet() },
            onMode = {},
        )
    RemoteAlbumFrame(filesView(state, view, { view = it }, actions, null, listOf(state.root), selection, allowChanges))
}

private fun previewTiles(refs: MutableMap<Long, RemoteMediaRef>) =
    object : RemoteTimelineTiles {
        override fun timeline(ref: RemoteMediaRef, time: Long): TimelineMedia {
            refs[ref.size] = ref
            val video = ref.kind == MediaKind.Video
            return TimelineMedia(
                MediaKey("remote", ref.size), ref.kind, 0, time, 0, 0, if (video) 73_000 else 0, displayName = ref.name,
            )
        }

        override fun ref(key: MediaKey) = refs[key.mediaStoreId]
    }

@Composable
private fun filesView(
    state: RemoteLibraryState,
    view: RemoteLibraryView,
    onView: (RemoteLibraryView) -> Unit,
    actions: RemoteFolderActions,
    tree: RemoteTreeState?,
    trail: List<RemotePath>,
    selection: Set<RemoteMediaRef> = emptySet(),
    allowChanges: Boolean = false,
    together: Boolean = false,
    pictures: RemotePictures = PreviewPictures,
): RemoteAlbumView {
    val refs = remember { mutableMapOf<Long, RemoteMediaRef>() }
    val tiles = remember { previewTiles(refs) }
    val loader = remember {
        ThumbnailLoader({ request, _ -> pictures.cached(refs.getValue(request.mediaKey.mediaStoreId)) ?: error("none") }, maxCacheBytes = 8_000_000)
    }
    val timeline = remember(view, state.root) { RemoteTimeline.of(state.media, view) }
    val entries =
        remember(timeline) {
            // Rows arrive after the first frame, as they do in the app; the driver runs effects inside the first layout.
            Pager(PagingConfig(120)) { RemoteTimelinePages(timeline, tiles) }.flow.onStart { delay(50) }
        }.collectAsLazyPagingItems()
    return remoteLibraryView(
        state = state, timeline = timeline, entries = entries, thumbnailLoader = loader, title = if (together) "All servers" else state.root.name, serverName = if (together) "" else nas.name, together = together, view = view,
        refOf = { tiles.ref(it.key) }, selection = selection, allowChanges = allowChanges, onView = onView, trail = trail, tree = tree, rootName = album.name,
        actions = actions,
    )
}

@Composable
fun RemoteLibraryPreview() = LibraryPreview(RemoteLibraryState(nas.id, album, previewLibrary, folders = 148, checking = 90))

@Composable
fun RemoteLibraryDonePreview() =
    LibraryPreview(
        RemoteLibraryState(
            nas.id, album, previewLibrary, folders = 210, running = false, complete = true,
            leftOut =
                listOf(
                    RemoteLeftOut(RemotePath.parse("/photos/private"), RemoteLeftOut.Reason.NotAllowed),
                    RemoteLeftOut(RemotePath.parse("/photos/front door"), RemoteLeftOut.Reason.TooManyFiles),
                    RemoteLeftOut(RemotePath.parse("/photos/other disk"), RemoteLeftOut.Reason.Link),
                ),
        ),
    )

@Composable
fun RemoteLibraryCutPreview() =
    LibraryPreview(RemoteLibraryState(nas.id, album, previewLibrary, running = false, problem = RemoteProblem.Connection))

@Composable
fun RemoteLibrarySelectionPreview() =
    LibraryPreview(RemoteLibraryState(nas.id, album, previewLibrary, running = false, complete = true), selected = 3, allowChanges = true)

@Composable
fun RemoteLibraryLookingPreview() = LibraryPreview(RemoteLibraryState(nas.id, album, folders = 12))

@Composable
fun RemoteLibraryEmptyPreview() = LibraryPreview(RemoteLibraryState(nas.id, album, folders = 12, running = false, complete = true))

@Composable
fun RemoteLibraryErrorPreview() = LibraryPreview(RemoteLibraryState(nas.id, album, running = false, problem = RemoteProblem.Password))

@Composable
fun RemoteServerPreview() = Host { RemoteServerContent(listOf(nas, router), setOf(nas.id), {}, {}, {}) }

private val previewAlbums =
    listOf(
        RemoteAlbum("a", nas.id, RemotePath(listOf("photos", "Work")), "Work"),
        RemoteAlbum("b", nas.id, album, "Our trips", setOf(album.child("Work"), album.child("Grandparents"))),
    )

@Composable
fun RemoteFoldersPreview() = FoldersPreview(steps = 2)

/** The same step as it opens from the settings of a server. */
@Composable
fun RemoteFoldersManagePreview() = FoldersPreview(steps = null)

@Composable
private fun FoldersPreview(steps: Int?) = Host {
    RemoteFoldersContent(
        serverName = nas.name,
        connectionId = nas.id,
        start = RemotePath(listOf("photos")),
        read = {
            val names = if (it.segments.size < 3) listOf("Camera uploads", "Family trips", "Grandparents", "Work") else emptyList()
            RemoteFolderChoices(names.map(::RemoteFolderChoice) + RemoteFolderChoice(".private", true) + RemoteFolderChoice("Old phone", true))
        },
        onShowHidden = {},
        saved = previewAlbums,
        onBack = {},
        onSave = {},
        steps = steps,
    )
}

/** "Family trips" takes long, "Work" fails and the others answer at once. */
@Composable
fun RemoteFoldersAnswersPreview() = Host {
    RemoteFoldersContent(
        serverName = nas.name,
        connectionId = nas.id,
        start = RemotePath.Root,
        read = {
            if (it.name == "Family trips") kotlinx.coroutines.delay(20_000)
            if (it.name == "Work") throw RemoteStorageException(RemoteFailure.PERMISSION)
            val more = if (it.segments.isEmpty()) (1..20).map { number -> "Year ${2000 + number}" } else listOf("Inside ${it.name}")
            RemoteFolderChoices((listOf("Camera uploads", "Family trips", "Work") + more).map(::RemoteFolderChoice))
        },
        onShowHidden = {},
        saved = emptyList(),
        onBack = {},
        onSave = {},
    )
}

@Composable
fun RemoteIdentityPreview() = Host {
    RemoteIdentityContent(
        nas.name,
        RemoteIdentity.Different("SHA256:r6bQm1o7wH0c2tXgC1m9c1Yp9vYqf0d3Xn5mJb0wY2U", "SHA256:Yt0eXzqj3Jx8F3kJmVQyY9bZ1o5lUo1m5o0nqkqV2dA"),
        alsoCopies = true, onAccept = {}, onTryAgain = {}, onRefuse = {},
    )
}

@Composable
fun RemoteDestinationPreview() = Host {
    RemoteDestinationContent(nas.name, album, album, { RemoteFolderChoices(listOf(RemoteFolderChoice("2024 Patagonia"), RemoteFolderChoice("2025 Lisbon"), RemoteFolderChoice(".drafts", true))) }, {}, 3, {}, {})
}

@Composable
fun RemoteSettingsPreview() = Host {
    var data by remember { mutableStateOf(RemoteAlbumsData(overrides = mapOf(nas.id to RemoteServerOverrides(levels = 3)))) }
    RemoteSettingsContent(
        data = data,
        servers = listOf(nas, router),
        use = RemoteCacheUse(mapOf(RemoteSaved.Thumbnails to 128_000_000L, RemoteSaved.Originals to 2_310_000_000L, RemoteSaved.VideoStarts to 96_000_000L), 1_284),
        onBack = {},
        onChange = { data = data.copy(settings = it(data.settings)) },
        onAskAllowChanges = { data = data.copy(settings = data.settings.copy(allowChanges = true)) },
        onCacheLimit = { data = data.copy(cacheLimitMb = it) },
        onClear = {},
        onServer = {},
    )
}

@Composable
fun RemoteServerSettingsPreview() = Host {
    var overrides by remember { mutableStateOf(RemoteServerOverrides(levels = 3, loadAhead = RemoteNetworkUse(true, true))) }
    var albums by remember { mutableStateOf(previewAlbums) }
    RemoteServerSettingsContent(
        nas, RemoteAlbumSettings(), overrides, albums, {}, { overrides = it(overrides) }, {}, { albums = albums - it }, {},
    )
}

@Composable
fun RemoteUploadPreview() = Host {
    Box(Modifier.fillMaxSize()) {
        RemoteTransferCard(
            RemoteTransferState(RemoteTransferKind.Upload, 4, 1, "IMG_0421.jpg", 2_100_000, 4_200_000, listOf("IMG_0420.jpg" to "IMG_0420 (1).jpg")),
            {}, {}, Modifier.align(Alignment.BottomCenter),
        )
        RemoteTransferCard(
            RemoteTransferState(
                RemoteTransferKind.Upload, 4, 3, "IMG_0421.jpg", succeeded = 3, finished = true,
                renamed = listOf("IMG_0420.jpg" to "IMG_0420 (1).jpg"), problems = listOf("VID_0001.mp4" to RemoteProblem.NoSpace),
            ),
            {}, {}, Modifier.align(Alignment.TopCenter),
        )
        RemoteOpeningNotice(RemoteOpening(shownFolder.media.first(), readBytes = 2_000_000), {}, {})
    }
}

@Composable
fun RemoteDeletePreview() = Host { RemoteDeleteDialog(3, null, {}, {}) }

/** The same as [PreviewPictures] while the phone is almost full. */
private object PausedPictures : RemotePictures by PreviewPictures {
    override val paused = MutableStateFlow(true)
}

@Composable
private fun GridPreview(columns: Int, pictures: RemotePictures = PreviewPictures, start: RemotePath = album, small: Boolean = false) = Host {
    val settings = LocalThumbnailTileSettings.current.copy(preferredColumns = columns)
    CompositionLocalProvider(LocalThumbnailTileSettings provides settings) {
        var path by remember { mutableStateOf(start) }
        var chosen by remember { mutableStateOf(RemoteLibraryView()) }
        var sort by remember { mutableStateOf(RemoteMediaSort.Newest) }
        val content = remember(path) { previewFolder(path, treeFolders[path].orEmpty(), if (path == album) 30 else 12, if (path == album) listOf("Everything") else emptyList()) }
        RemoteAlbumFrame(remoteFolderView(
            state = RemoteFolderState(nas.id, path, content, loading = false),
            title = path.name,
            serverName = nas.name,
            trail = album.downTo(path),
            pictures = pictures,
            filters = chosen.filters,
            grouping = chosen.grouping,
            sort = sort,
            smallPhotos = if (small) RemoteSmallPhotos(nas.id, path, 120, 480, true) else null,
            actions =
                RemoteFolderActions(
                    onBack = { path.parent?.takeIf(album::contains)?.let { path = it } },
                    onOpenFolder = { path = it },
                    onFilter = { chosen = chosen.toggled(it) },
                onGrouping = { chosen = chosen.copy(grouping = it) },
                    onSort = { sort = it },
                    onMode = {},
                ),
        ))
    }
}

@Composable
fun RemoteGrid3Preview() = GridPreview(3)

@Composable
fun RemoteGrid5Preview() = GridPreview(5, small = true)

@Composable
fun RemoteGrid7Preview() = GridPreview(7)

@Composable
fun RemoteSubfolderPreview() = GridPreview(3, start = album.child("2025 Lisbon"))

@Composable
fun RemoteAlmostFullPreview() = GridPreview(3, PausedPictures, small = true)

@Composable
fun RemoteAllFoldersPreview() = Host {
    var sort by remember { mutableStateOf(RemoteMediaSort.Name) }
    val media =
        remember {
            fun files(path: RemotePath, count: Int) = previewFolder(path, emptyList(), count).media
            files(album, 4) + files(album.child("Beach days"), 9) + files(album.child("2025 Lisbon").child("Sintra").child("Palace"), 5) +
                files(album.child("2025 Lisbon").child("Belém"), 7) + files(album.child("Screenshots").child(".test"), 3) +
                files(album.child("2026 A very long trip by train through the north"), 6)
        }
    RemoteAlbumFrame(remoteAllFoldersView(
        state = RemoteLibraryState(nas.id, album, media, folders = 9, running = false, complete = true, updatedAtMillis = System.currentTimeMillis() - 120_000),
        folders = foundFolders(album, media, sort),
        title = album.name,
        serverName = nas.name,
        pictures = PreviewPictures,
        sort = sort,
        actions = RemoteFolderActions(onSort = { sort = it }, onMode = {}),
    ))
}

/** One album, to go from folder to folder and from one way to see them to another. */
@Composable
fun RemoteAlbumModesPreview() = Host {
    var mode by remember { mutableStateOf(RemoteAlbumMode.Folders) }
    var chosen by remember { mutableStateOf(RemoteLibraryView()) }
    var list by remember { mutableStateOf(RemoteFolderView()) }
    var tree by remember {
        val names = treeFolders.mapValues { RemoteTreeState.Names(it.value, emptyList()) }
        mutableStateOf(RemoteTreeState(nas.id, album, album, known = names, expanded = setOf(album)))
    }
    val path = tree.selected
    val content = remember(path) { previewFolder(path, treeFolders[path].orEmpty(), 117) }
    val all = remember(path) { content.media + treeFolders[path].orEmpty().take(4).flatMap { previewFolder(path.child(it), emptyList(), 60).media } }
    val actions =
        RemoteFolderActions(
            onBack = { path.parent?.takeIf(album::contains)?.let { tree = tree.copy(selected = it) } },
            onMode = { mode = it },
            onFilter = { chosen = chosen.toggled(it) },
            onGrouping = { chosen = chosen.copy(grouping = it) },
            onOpenFolder = {
                mode = RemoteAlbumMode.Folders
                tree = tree.copy(selected = it)
            },
            onGoToFolder = { tree = tree.copy(selected = it) },
            onFolderList = { list = list.copy(list = it) },
        )
    val state = RemoteLibraryState(nas.id, path, all, folders = 9, running = false, complete = true, updatedAtMillis = System.currentTimeMillis() - 420_000)
    val trail = album.downTo(path)
    RemoteAlbumFrame(
        when (mode) {
            RemoteAlbumMode.AllFolders ->
                remoteAllFoldersView(
                    state, foundFolders(path, all, RemoteMediaSort.Name), path.name, nas.name, PreviewPictures, actions, filters = chosen.filters, trail = trail,
                    tree = tree, list = list.list, rootName = album.name,
                )
            RemoteAlbumMode.AllFiles -> filesView(state, chosen, { chosen = it }, actions, tree, trail)
            RemoteAlbumMode.Folders ->
                remoteFolderView(
                    RemoteFolderState(nas.id, path, content, loading = false), path.name, nas.name, trail, PreviewPictures, actions,
                    filters = chosen.filters, grouping = chosen.grouping, view = list, tree = tree, rootName = album.name,
                )
        }
    )
}

/** From a folder to a large one that takes a moment, whose photos come in parts. */
@Composable
fun RemoteLargeFolderPreview() = Host {
    val large = album.child("Large")
    var path by remember { mutableStateOf(album) }
    var photos by remember { mutableIntStateOf(0) }
    LaunchedEffect(path) {
        if (path != large) return@LaunchedEffect
        delay(400)
        photos = 600
        delay(400)
        photos = 6_000
    }
    val content = remember(photos) { if (photos > 0) previewFolder(large, emptyList(), photos) else null }
    val first = remember { previewFolder(album, listOf("Large"), 117) }
    val state =
        if (path != large) RemoteFolderState(nas.id, path, first, loading = false)
        else RemoteFolderState(nas.id, path, content, loading = photos < 6_000, arriving = if (photos == 600) RemoteFolderState.Arriving(photos, true) else null)
    RemoteAlbumFrame(
        remoteFolderView(
            state, path.name, nas.name, album.downTo(path), PreviewPictures,
            RemoteFolderActions(onOpenFolder = { path = it }, onBack = { path = album }, onMode = {}),
        )
    )
}

/** Two folders of an album in "Files" or in "Subfolders", which are found again in parts each time one is opened. */
@Composable
fun RemotePlacesPreview(other: Boolean, subfolders: Boolean, list: Boolean = false) = Host {
    val root = album.child(if (other) "Other" else "One")
    val refs = remember { mutableMapOf<Long, RemoteMediaRef>() }
    val tiles = remember { previewTiles(refs) }
    val scope = rememberCoroutineScope()
    val places = remember { RemoteTimelinePlaces(tiles, scope) }
    val grids = remember { mutableMapOf<RemotePath, GridPlace>() }
    val loader = remember {
        ThumbnailLoader({ request, _ -> PreviewPictures.cached(refs.getValue(request.mediaKey.mediaStoreId)) ?: error("none") }, maxCacheBytes = 8_000_000)
    }
    var shown by remember { mutableStateOf<Pair<RemoteLibraryState, RemoteTimeline>?>(null) }
    LaunchedEffect(root) {
        val all = (0 until 100).flatMap { previewFolder(root.child("Folder %03d".format(it)), emptyList(), 9).media }.mapIndexed { at, ref ->
            ref.copy(size = (if (other) 9_000_000L else 5_000_000L) + at, modifiedMillis = 1_790_000_000_000 - at * 20_000_000L)
        }
        for (part in listOf(0, 90, 900)) {
            delay(120)
            val state = RemoteLibraryState(nas.id, root, all.take(part), running = part < 900, complete = part == 900)
            val timeline = RemoteTimeline.of(state.media, RemoteLibraryView())
            shown = state to timeline
            places.show(nas.id, root, timeline, state.running)
        }
    }
    val (state, timeline) = shown?.takeIf { it.first.root == root } ?: (RemoteLibraryState(nas.id, root) to null)
    val pager by places.pager.collectAsState()
    val rows = pager?.takeIf { it.shows(nas.id, root) }
    val left = grids.getOrPut(root) { GridPlace() }
    val actions = RemoteFolderActions(onMode = {})
    RemoteAlbumFrame(
        if (subfolders) {
            remoteAllFoldersView(
                state, timeline?.let { foundFolders(root, state.media, RemoteMediaSort.Name) }, root.name, nas.name, PreviewPictures, actions,
                gridState = left.rememberState(), densityState = remember(root) { newTimelineDensityState() }, left = left,
            )
        } else {
            remoteLibraryView(
                state = state, timeline = timeline.takeIf { rows != null }, entries = rows?.entries?.collectAsLazyPagingItems(), thumbnailLoader = loader,
                title = root.name, serverName = nas.name, view = RemoteLibraryView(), refOf = { tiles.ref(it.key) },
                gridState = rows?.gridState ?: remember { LazyGridState() }, densityState = rows?.densityState ?: rememberTimelineDensityState(), actions = actions,
                pictures = PreviewPictures, asList = RemoteListChoice(files = list),
            )
        }
    )
}

/** A large folder whose photos came as the server had them, and then in the order of their dates. */
@Composable
fun RemoteOrderPreview(arrived: Boolean) = Host {
    val sorted = remember { previewFolder(album, emptyList(), 6_000) }
    val first = remember {
        val names = sorted.media.map { RemoteItem(it.name, false, it.size, it.modifiedMillis) }.shuffled(kotlin.random.Random(7))
        remoteFolder(nas.id, album, names.take(3_000), truncated = false, readAtMillis = 0, ordered = true)
    }
    val sort = RemoteMediaSort.Newest
    val state =
        if (arrived) RemoteFolderState(nas.id, album, sorted, loading = false, sorted = sort)
        else RemoteFolderState(nas.id, album, first, loading = true, sorted = sort, arriving = RemoteFolderState.Arriving(3_000, false))
    RemoteAlbumFrame(remoteFolderView(state, "Large", nas.name, listOf(album), PreviewPictures, RemoteFolderActions(), sort = sort))
}

/** An album opened directly, with the saved answer about its empty folders [empty] not here yet while it is null. */
@Composable
fun RemoteEmptyAnswerPreview(empty: Set<String>?) = Host {
    val content = remember { previewFolder(album, listOf("Full", "Nothing here"), 12) }
    RemoteAlbumFrame(
        remoteFolderView(
            RemoteFolderState(nas.id, album, content, loading = false), album.name, nas.name, listOf(album), PreviewPictures,
            RemoteFolderActions(), empty = empty,
        ),
    )
}

/** The pictures of a server folder in every shape, shown whole. The menu turns it off. */
private object ShapedPictures : RemotePictures by PreviewPictures {
    private val shapes = listOf(400 to 300, 300 to 400, 300 to 300, 800 to 130, 110 to 800, 480 to 270)

    override fun cached(ref: RemoteMediaRef): Bitmap? {
        val plain = PreviewPictures.cached(ref) ?: return null
        val (width, height) = shapes[(ref.size % shapes.size).toInt()]
        return Bitmap.createScaledBitmap(plain, width, height, true).copy(Bitmap.Config.ARGB_8888, true).also {
            val line = Paint().apply { color = 0xFF202020.toInt(); style = Paint.Style.STROKE; strokeWidth = 6f }
            Canvas(it).drawOval(8f, 8f, width - 8f, height - 8f, line)
        }
    }

    override suspend fun load(ref: RemoteMediaRef, show: (Bitmap) -> Unit): Boolean = cached(ref)?.let(show) != null
}

@Composable
private fun WholePreview(columns: Int, look: ThumbnailTileSettings = ThumbnailTileSettings(cropToFill = false)) = Host {
    var whole by remember { mutableStateOf(!look.cropToFill) }
    val content = remember { previewFolder(album, listOf("2025 Lisbon"), 40) }
    val chosen = remember { content.media.filterIndexed { at, _ -> at == 3 || at == 7 }.toSet() }
    CompositionLocalProvider(
        LocalThumbnailTileSettings provides look.copy(preferredColumns = columns, cropToFill = !whole),
        com.librestatic.lightforge.core.designsystem.LocalMediaTileWholeChange provides { whole = it },
    ) {
        RemoteAlbumFrame(
            remoteFolderView(
                RemoteFolderState(nas.id, album, content, loading = false), album.name, nas.name, listOf(album), ShapedPictures,
                RemoteFolderActions(onMode = {}, onGrouping = {}), selection = chosen,
            ),
        )
    }
}

@Composable
fun RemoteWhole3Preview() = WholePreview(3)

@Composable
fun RemoteRoundedPreview() = WholePreview(3, ThumbnailTileSettings(gap = 0.dp, roundedCorners = true))

@Composable
fun RemoteWhole6Preview() = WholePreview(6)

/** The photos of all the servers together: no folders, so the header has no buttons for them. */
@Composable
fun RemoteTogetherPreview() = Host {
    var view by remember { mutableStateOf(RemoteLibraryView()) }
    val state = RemoteLibraryState(nas.id, album, previewLibrary, folders = 12, running = false, complete = true)
    CompositionLocalProvider(LocalThumbnailTileSettings provides LocalThumbnailTileSettings.current.copy(cropToFill = false)) {
        RemoteAlbumFrame(filesView(state, view, { view = it }, RemoteFolderActions(), null, listOf(album), together = true, pictures = ShapedPictures))
    }
}

/** A folder of 6,000 files whose view can be changed and whose files can be selected. */
@Composable
private fun SwitchingList(start: RemoteListChoice) = Host {
    var asList by remember { mutableStateOf(start) }
    var selection by remember { mutableStateOf(emptySet<RemoteMediaRef>()) }
    val content = remember { previewFolder(album, listOf("Summer", "Winter"), 6_000) }
    RemoteAlbumFrame(
        remoteFolderView(
            RemoteFolderState(nas.id, album, content, loading = false), album.name, nas.name, listOf(album), PreviewPictures,
            RemoteFolderActions(
                onSelect = { ref, on -> selection = if (on) selection + ref else selection - ref },
                onClearSelection = { selection = emptySet() },
                onFoldersAsList = { asList = asList.copy(folders = it) },
                onFilesAsList = { asList = asList.copy(files = it) },
            ),
            selection = selection, asList = asList,
        ),
    )
}

@Composable
fun RemoteSwitchingListPreview() = SwitchingList(RemoteListChoice())

@Composable
fun RemoteListPreview() = SwitchingList(RemoteListChoice(folders = true, files = true))

@Composable
fun RemoteLibraryListPreview() = RemotePlacesPreview(other = false, subfolders = false, list = true)

@Composable
fun RemoteFolderKeyMissingPreview() = FolderPreview(RemoteFolderState(nas.id, album, loading = false, problem = RemoteProblem.KeyMissing))
