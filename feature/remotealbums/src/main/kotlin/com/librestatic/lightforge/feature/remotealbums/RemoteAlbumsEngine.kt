package com.librestatic.lightforge.feature.remotealbums

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.takingIdentity
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

/** The parts behind remote albums, one per process. Creating it touches neither the disk nor the network. */
class RemoteAlbumsEngine(
    private val context: Context,
    private val vault: RemoteCredentialVault,
    /** The servers of the whole app, shared with backups. */
    private val savedConnections: () -> List<RemoteProfile>,
    private val saveConnection: (RemoteProfile) -> Unit,
    private val networkAllowed: () -> Boolean,
    private val browsers: RemoteBrowserFactory = OwnStorageBrowserFactory(),
    val io: CoroutineDispatcher = Dispatchers.IO,
    private val inUse: RemoteInUse = RemoteInUse.App,
    /** Writes over a server of the whole app, which [saveConnection] leaves as it is. */
    private val updateConnection: (RemoteProfile) -> Unit = saveConnection,
    /** The person accepted a new identity: the rest of the app that keeps a copy of that server takes it too. */
    private val identityAccepted: (server: RemoteProfile, shown: String) -> Unit = { _, _ -> },
) {
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val directory = File(context.noBackupFilesDir, "remote-albums")
    private val saved = File(directory, "saved")

    val store = RemoteAlbumsStore(albumsFile(context))

    private val checks = RemoteAlbumChecks(File(directory, "restore-checks.json"))

    /** What is wrong with albums that came from a backup, by their id. Reads the disk the first time. */
    val albumChecks: StateFlow<Map<String, RemoteAlbumCheck>>
        get() = checks.all

    private val traffic = RemoteTrafficBook.of(context).also { book ->
        book.albumOf = { connectionId, folder ->
            // The innermost one, when an album is inside another.
            store.data.value.albums.filter { it.connectionId == connectionId && it.path.contains(folder) }.maxByOrNull { it.path.segments.size }?.id
                ?: RemoteScope.NoAlbum
        }
    }

    /** What goes to and from the servers, now and until now. */
    val statistics: RemoteStatistics = traffic
    val sessions = RemoteSessions(
        inUse = inUse,
        traffic = traffic,
        limit = { store.data.value.settingsFor(it).connections },
        awake = SystemClock::elapsedRealtime,
        hasNetwork = { network() != null },
        log = { Log.w("RemoteSessions", it) },
    ) { id, cancellation ->
        val profile = connection(id) ?: throw RemoteStorageException(RemoteFailure.NOT_FOUND)
        if (!networkAllowed()) throw RemoteStorageException(RemoteFailure.CONNECTION)
        val credentials = vault.load(id) ?: throw secretMissing(keyFile = profile.authKind == RemoteAuthKind.PRIVATE_KEY)
        browsers.connect(profile, credentials, cancellation)
    }

    private val folderCache = RemoteFolderCache(File(saved, "folders"))
    private val types = RemoteFileTypes(File(saved, "types"), sessions)
    val folders =
        RemoteFolders(
            sessions,
            folderCache,
            types,
            readTypes = { store.data.value.settingsFor(it).readTypes },
            showHidden = { store.data.value.settingsFor(it).showHidden },
            leftOut = { store.data.value.leftOut(it) },
            taken = { thumbnailStore.taken(it) },
        )
    /** The one limit for everything below. The full files are in the cache folder, on the same storage as the rest. */
    val cache =
        RemoteCache(
            RemoteAlbumsData.DefaultCacheLimitMb * BytesPerMb,
            freeBytes = { directory.apply { mkdirs() }.usableSpace },
        )
    val originals = RemoteOriginals(File(context.cacheDir, "remote-originals"), sessions, cache)
    val videoStarts = RemoteVideoStarts(File(saved, "video-starts"), sessions, cache)
    val autoLoader: RemoteAutoLoader =
        RemoteAutoLoader(
            scope, io, originals, videoStarts, cache,
            rules = { store.data.value.settingsFor(it).autoLoad(network()) },
            inAlbum = { store.data.value.shows(it.connectionId, it.path) },
            concurrent = sessions::concurrent,
            networkChanges = networkChanges(),
            inUse = inUse,
            gone = sessions::isGone,
            awaitAnswer = sessions::awaitAnswer,
        )
    private val pace = RemotePace.of(context, ThumbnailsAtOnce)
    private val decoder = NativeImageDecoder(context)
    private val thumbnailStore = RemoteThumbnailStore(File(saved, "thumbnails"), cache)
    private val maker = AndroidThumbnailMaker(decoder, File(context.cacheDir, "remote-temporary"), decodes = RemoteDecodes.of(context, inUse))
    val thumbnails =
        RemoteThumbnails(
            sessions,
            thumbnailStore,
            maker,
            originals,
            wanted = { ref, turn -> autoLoader.wants(ref, turn) },
            made = { ref, thumbnail -> tellPhotos { learned(ref, thumbnail) } },
            quietly = RemotePace::behindTheScreen,
            retyped = folders::realType,
        )
    val tiles =
        RemoteTiles(
            thumbnails, ::shownEffort, maxMemoryBytes = 64 * BytesPerMb,
            complete = { ref, edge -> originals.saved(ref)?.let { maker.complete(it, edge) } },
            returns = sessions.returns,
        )
    val changes = RemoteFileChanges(sessions) { store.data.value.settingsFor(it).allowChanges }
    val loadAhead =
        RemoteLoadAhead(
            scope, io, folders, thumbnails,
            allowed = { store.data.value.settingsFor(it).loadAhead.allowed(network()) },
            effort = ::thumbnailEffort,
            workers = ThumbnailsAtOnce,
            pace = pace.workers,
            cache = cache,
            wanted = { id, path -> store.data.value.let { data -> data.settingsFor(id).loadAhead.run { wifi || mobile || roaming } && data.shows(id, path) } },
            levels = { store.data.value.settingsFor(it).levels },
            busy = autoLoader.busy,
            pendingFile = File(saved, "ahead"),
        )

    /** Every photo and video of one album, for "All files". */
    val library =
        RemoteLibrary(
            scope, io, folders, sessions,
            mayCheckAll = { store.data.value.settingsFor(it).loadAhead.allowed(network()) },
        )

    /** Several albums at once, each one gone through like the one of [library]. */
    val joined =
        RemoteJoined(scope, { files ->
            RemoteLibrary(
                scope, io, folders, sessions,
                mayCheckAll = { store.data.value.settingsFor(it).loadAhead.allowed(network()) },
                RemoteLibrary.Limits(files = files),
            )
        })

    val transfers = RemoteTransfers(scope, io)

    @Volatile private var photos: RemotePhotosReader? = null

    /** From here on [index] has the collections that Photos shows, and what the app learns about them or changes in them. */
    @Synchronized
    fun showInPhotos(index: RemotePhotosIndex) {
        if (photos != null) return
        val reader =
            RemotePhotosReader(folders, index, store.data, ::connections, ::network, networkChanges(), mayStore = { cache.check() }, io)
        photos = reader
        scope.launch { reader.run() }
    }

    /** For what Photos has to know about the servers. It is about the library of the app, so it never fails for anybody. */
    fun tellPhotos(what: suspend RemotePhotosReader.() -> Unit) {
        val reader = photos ?: return
        scope.launch { tell(reader, what) }
    }

    /** The same, and it is done when this returns. */
    internal suspend fun tellPhotosNow(what: suspend RemotePhotosReader.() -> Unit) {
        photos?.let { tell(it, what) }
    }

    private suspend fun tell(reader: RemotePhotosReader, what: suspend RemotePhotosReader.() -> Unit) {
        try {
            reader.what()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("RemotePhotos", "Could not save what changed", error)
        }
    }

    /** Whether Photos shows any collection. */
    fun showsInPhotos(): Flow<Boolean> =
        flow { emitAll(store.data) }.map { data -> data.albums.any(data::isInPhotos) }.distinctUntilChanged().flowOn(io)

    /** The rest of what the statistics show: what has an end, and why it waits. */
    private inner class Progress : RemoteProgress {
        override val slowed: RemoteSlowed?
            get() = pace.slowed

        override fun connections(connectionId: String?) = sessions.open(connectionId)

        override fun isGone(connectionId: String) = sessions.isGone(connectionId)

        override fun transfer() = transfers.state.value

        override fun work(): List<RemoteWork> =
            listOfNotNull(
                loadAhead.state.value?.takeIf { it.status != RemoteLoadAheadState.Status.Done }?.let {
                    val waiting =
                        when {
                            it.status == RemoteLoadAheadState.Status.Full -> RemoteWaiting.LimitReached
                            else -> waiting(it.connectionId, store.data.value.settingsFor(it.connectionId).loadAhead.allowed(network()))
                        }
                    work(it.connectionId, it.folder, RemoteActivity.Thumbnails, it.done, it.total, waiting)
                },
                autoLoader.smallPhotos.value?.takeIf { it.done < it.total }?.let {
                    val waiting = waiting(it.connectionId, store.data.value.settingsFor(it.connectionId).autoLoad(network()).small)
                    // Without room for one more it stops by itself.
                    work(it.connectionId, it.folder, RemoteActivity.Photos, it.done, it.total, waiting ?: RemoteWaiting.LimitReached.takeIf { _ -> !it.running })
                },
            )

        private fun waiting(connectionId: String, allowed: Boolean) =
            when {
                cache.paused.value -> RemoteWaiting.NoSpace
                !allowed -> RemoteWaiting.NetworkNotAllowed
                sessions.isGone(connectionId) -> RemoteWaiting.NotAnswering
                autoLoader.busy.value -> RemoteWaiting.PersonFirst
                else -> null
            }

        private fun work(connectionId: String, folder: RemotePath, activity: RemoteActivity, done: Int, total: Int, waiting: RemoteWaiting?) =
            RemoteWork(connectionId, traffic.albumOf(connectionId, folder), folder, activity, now = 0, done, total, waiting)
    }

    private val shown = ConcurrentHashMap<String, RemoteMediaRef>()

    init {
        traffic.progress = Progress()
        scope.launch(io) { store.data.map { data -> data.albums.mapTo(HashSet()) { it.id } }.distinctUntilChanged().collect(traffic::albums) }
        // A change of how much the thumbnails may do applies at once, also to what is under way.
        scope.launch(io) {
            store.data
                .map { data -> Triple(data.slowWhenHot, data.slowWhenSaving, data.settings.connections to data.overrides.mapValues { it.value.connections }) }
                .distinctUntilChanged()
                .collect { (whenHot, whenSaving, connections) ->
                    pace.choose(whenHot, whenSaving)
                    sessions.limitsChanged()
                    tiles.atOnce(listOf(connections.first) + connections.second.values.filterNotNull())
                }
        }
        scope.launch {
            store.moveConnections(saveConnection)
            // Earlier builds went through whole servers: what they saved can be from outside every album.
            listOf("folders", "types", "thumbnails").forEach { File(directory, it).deleteRecursively() }
            cache.setLimit(store.data.value.cacheLimitBytes)
            cache.measure()
            folderCache.trim()
            types.trim()
            File(context.cacheDir, "remote-temporary").deleteRecursively()
        }
        scope.launch {
            // What the person sends, saves or shares goes before what comes by itself.
            transfers.state.map { it?.finished == false }.distinctUntilChanged().collect { busy ->
                if (busy || autoLoader.smallPhotos.value != null) autoLoader.giveWay("transfer", busy)
            }
        }
        scope.launch { autoLoader.arrived.collect(tiles::arrived) }
        scope.launch { followNetwork() }
        scope.launch {
            // What was left the last time goes on, whether or not a folder is opened.
            store.data.value
            loadAhead.resume()
            merge(store.data, networkChanges(), cache.paused, cache.room).collect { loadAhead.changed() }
        }
        scope.launch { networkChanges().collect { checkRestored() } }
        scope.launch { cache.watch(inUse) }
        scope.launch {
            // To find out why, if anybody ever sees it change by itself.
            var before: Map<String, Boolean>? = null
            store.data.collect { data ->
                val now = data.overrides.mapNotNull { (id, set) -> set.showHidden?.let { id to it } }.toMap() + ("" to data.settings.showHidden)
                if (before != null && now != before) Log.i("RemoteAlbums", "Hidden folders shown: ${before!!.values} to ${now.values}")
                before = now
            }
        }
    }

    /** Who the server says it is now. Nothing of what the person signs in with is read or sent. Blocking. */
    fun identity(connectionId: String): RemoteIdentity =
        connection(connectionId)?.takeIf { networkAllowed() }?.let { RemoteIdentity.ask(browsers, it) }
            ?: RemoteIdentity.Failed(RemoteProblem.Connection)

    /**
     * The person accepted that the server of [connectionId] is the one with [hostKey]. The connection stays the same, with
     * its albums, settings, password and thumbnails, also for backups that go to it. Blocking.
     */
    fun trust(connectionId: String, hostKey: String) {
        val before = connection(connectionId) ?: return
        // Backups and folder sync first: the saved server goes last, so an accept cut halfway is asked again.
        identityAccepted(before, hostKey)
        takeIdentity(before, hostKey)
        savedConnections().firstNotNullOfOrNull { it.takingIdentity(before, hostKey) }?.let(updateConnection)
    }

    /**
     * The person accepted [shown] for [server], here or for its backups: the albums' own copy of that server takes it,
     * if it still holds the one accepted until then, and the next connection asks for it.
     */
    fun takeIdentity(server: RemoteProfile, shown: String) {
        if (store.data.value.ownConnections.any { it.takingIdentity(server, shown) != null }) {
            store.update { data -> data.copy(ownConnections = data.ownConnections.map { it.takingIdentity(server, shown) ?: it }) }
        }
        sessions.disconnect(server.id)
    }

    /** Reads the disk. */
    fun connections(): List<RemoteProfile> =
        (savedConnections() + store.data.value.ownConnections).distinctBy { it.id }

    fun connection(id: String): RemoteProfile? = connections().firstOrNull { it.id == id }

    /** Null without a connection. A paid or limited Wi-Fi counts as mobile data. */
    fun network(): RemoteNetwork? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val capabilities = manager.activeNetwork?.let(manager::getNetworkCapabilities) ?: return null
        return when {
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> RemoteNetwork.Wifi
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING) -> RemoteNetwork.Mobile
            else -> RemoteNetwork.Roaming
        }
    }

    /** From one Wi-Fi to another is a change too: the connections of the one before do not go over. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun followNetwork() {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val networks =
            callbackFlow {
                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            trySend(network)
                        }

                        override fun onLost(network: Network) {
                            trySend(null)
                        }
                    }
                manager.registerDefaultNetworkCallback(callback)
                awaitClose { manager.unregisterNetworkCallback(callback) }
            }
        var before: Network? = null
        var first = true
        inUse.flow.flatMapLatest { if (it) networks else emptyFlow() }.collect { now ->
            if (!first && now != before) {
                traffic.networkChanged()
                sessions.networkChanged(gone = before?.let(manager::getNetworkCapabilities) == null)
            }
            first = false
            before = now
        }
    }

    /** Android tells every small change of the signal, so it is only listened to while the app is in use. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun networkChanges(): Flow<RemoteNetwork?> =
        inUse.flow.flatMapLatest { if (it) everyNetworkChange() else emptyFlow() }.distinctUntilChanged()

    private fun everyNetworkChange(): Flow<RemoteNetwork?> =
        callbackFlow {
                val manager = context.getSystemService(ConnectivityManager::class.java)
                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                            trySend(Unit)
                        }

                        override fun onLost(network: Network) {
                            trySend(Unit)
                        }
                    }
                manager?.registerDefaultNetworkCallback(callback)
                awaitClose { manager?.unregisterNetworkCallback(callback) }
            }
            .conflate()
            .map { network() }
            .distinctUntilChanged()

    /** What a thumbnail made ahead may cost now. While nothing is saved, only what is already on the device is used. */
    fun thumbnailEffort(ref: RemoteMediaRef): RemoteThumbnailEffort =
        if (cache.paused.value) RemoteThumbnailEffort.None else shownEffort(ref)

    /** What the thumbnail of something on screen may cost: it loads also while nothing is saved. */
    fun shownEffort(ref: RemoteMediaRef): RemoteThumbnailEffort =
        store.data.value.settingsFor(ref.connectionId).thumbnailEffort(ref, network())

    /**
     * A photo that stands for a folder, see [RemoteFolders.cover]. Without [mayRead] only what is already
     * saved is looked at, so that listing albums never connects to anything.
     */
    fun cover(connectionId: String, path: RemotePath, mayRead: Boolean, link: Boolean = false): RemoteMediaRef? =
        folders.cover(connectionId, path, mayRead && network() != null, link)

    /** When the ones with a saved small photo were taken. Reads one file for each: not for the main thread. */
    suspend fun takenDates(media: List<RemoteMediaRef>): Map<RemoteMediaRef, Long> {
        val dates = HashMap<RemoteMediaRef, Long>()
        for (ref in media) {
            currentCoroutineContext().ensureActive()
            thumbnailStore.taken(ref)?.let { dates[ref] = it }
        }
        return dates
    }

    /** Called after the app deleted, renamed or moved a file or a folder of a server: nothing is at that place any more. */
    @Volatile var onGone: (connectionId: String, path: RemotePath) -> Unit = { _, _ -> }

    /** Lets the provider open [ref]. */
    fun show(ref: RemoteMediaRef) {
        shown[ref.key] = ref
    }

    fun known(key: String): RemoteMediaRef? = shown[key]

    /** [media] is what is on screen, in its order; it can be only the part that came until now. */
    fun enter(
        connectionId: String, folder: RemotePath, sort: RemoteMediaSort = RemoteMediaSort.Newest,
        media: List<RemoteMediaRef>? = null, arriving: Boolean = false,
    ) {
        cache.check()
        val levels = store.data.value.settingsFor(connectionId).levels
        if (arriving && media != null) loadAhead.arriving(connectionId, folder, levels, sort, media)
        else loadAhead.enter(connectionId, folder, levels, sort, media)
    }

    suspend fun setCacheLimit(megabytes: Int) =
        withContext(io) {
            store.update { it.copy(cacheLimitMb = megabytes) }
            cache.setLimit(store.data.value.cacheLimitBytes)
            autoLoader.changed()
        }

    /** Drops what was saved from a server that has no albums left. Nothing changes there. Blocking. */
    fun forgetIfUnused(connectionId: String) {
        if (store.data.value.albums.any { it.connectionId == connectionId }) return
        sessions.disconnect(connectionId)
        thumbnails.store.forgetConnection(connectionId)
        originals.forgetConnection(connectionId)
        videoStarts.forgetConnection(connectionId)
        folderCache.forgetConnection(connectionId)
        types.forgetConnection(connectionId)
        library.forget(connectionId)
    }

    /** What a backup with [plan] would add here, to show before doing it. Reads the disk. */
    fun restorePreview(plan: RemoteRestorePlan): RemoteRestorePreview =
        RemoteServersBackup.preview(plan, store.data.value, connections())

    /**
     * Adds the servers and albums of [plan] and applies its settings. It needs no connection and does not stop for
     * one entry: what could not be done is in the notes it returns.
     */
    suspend fun restore(plan: RemoteRestorePlan, choices: RemoteRestoreChoices): RemoteRestoreSummary =
        withContext(io) {
            val merged = RemoteServersBackup.merge(plan, store.data.value, connections(), choices)
            val notes = ArrayList(plan.notes + merged.notes)
            val failed = merged.newServers.filterTo(HashSet()) { server -> runCatching { saveConnection(server) }.isFailure }
            var next = merged.data
            failed.forEach {
                notes += RemoteRestoreNote(RemoteRestoreNote.Kind.ServerNotAdded, it.name)
                next = next.withoutServer(it.id)
            }
            store.update { next }
            cache.setLimit(next.cacheLimitBytes)
            merged.targets.filter { it !in failed && needsSecret(it.id) }.forEach {
                val kind =
                    if (it.authKind == RemoteAuthKind.PRIVATE_KEY) RemoteRestoreNote.Kind.KeyNeeded
                    else RemoteRestoreNote.Kind.PasswordNeeded
                notes += RemoteRestoreNote(kind, it.name)
            }
            val albums = merged.addedAlbums.filter { album -> failed.none { it.id == album.connectionId } }
            checks.add(albums.map { it.id })
            autoLoader.changed()
            scope.launch { checkRestored() }
            RemoteRestoreSummary(merged.newServers.size - failed.size, albums.size, notes.distinct())
        }

    /** Whether no password or key of this server is on the device. Blocking. */
    fun needsSecret(connectionId: String): Boolean =
        runCatching { vault.load(connectionId)?.also { it.close() } == null }.getOrDefault(true)

    /** The server whose password the person has just asked to type, until the screen has taken note. */
    val secretRequested = MutableStateFlow<String?>(null)

    /** Keeps what the person typed, closing [credentials]. Blocking. */
    fun saveSecret(connectionId: String, credentials: RemoteCredentials) {
        credentials.use { vault.save(connectionId, it) }
        sessions.disconnect(connectionId)
        checks.secretSaved(store.data.value.albums.filter { it.connectionId == connectionId }.mapTo(HashSet()) { it.id })
        scope.launch {
            checkRestored()
            loadAhead.changed()
        }
    }

    private fun checkRestored() {
        if (checks.all.value.isEmpty()) return
        checks.run(store.data.value.albums, connected = network() != null && networkAllowed(), { !needsSecret(it) }) { album ->
            sessions.use(album.connectionId, background = true) { it.list(album.path, limit = 1) }
        }
    }

    /** For a server that leaves the app: its albums go with it, and nothing is touched there. */
    suspend fun removeServer(id: String) =
        withContext(io) {
            store.update { it.withoutServer(id) }
            forgetIfUnused(id)
            traffic.forgetServer(id)
        }

    companion object {
        /** Where the albums are kept; backups read it without starting anything. */
        fun albumsFile(context: Context) = File(context.noBackupFilesDir, "remote-albums/albums.json")

        const val BytesPerMb = 1024L * 1024

        /** Measured: small photos go on being faster up to here, and the ones on screen take no longer. */
        const val ThumbnailsAtOnce = 12
    }
}
