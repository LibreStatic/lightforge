package com.librestatic.lightforge

import android.Manifest
import android.content.pm.PackageManager
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import com.librestatic.lightforge.feature.scheduledbackup.select
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import android.util.Log
import com.librestatic.lightforge.core.preferences.GalleryBackupCodec
import com.librestatic.lightforge.feature.remotealbums.RemoteTrafficBook
import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.remotestorage.AndroidRemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.OwnStorageConnectionFactory
import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.listFollowingLinks
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupController
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import com.librestatic.lightforge.feature.scheduledbackup.AlbumOption
import com.librestatic.lightforge.feature.scheduledbackup.BackupFrequency
import com.librestatic.lightforge.feature.scheduledbackup.BackupRunState
import com.librestatic.lightforge.feature.scheduledbackup.BackupSchedule
import com.librestatic.lightforge.feature.scheduledbackup.BackupScope
import com.librestatic.lightforge.feature.scheduledbackup.BackupScopeKind
import com.librestatic.lightforge.feature.scheduledbackup.PhonePhoto
import com.librestatic.lightforge.feature.scheduledbackup.ServerCopy
import com.librestatic.lightforge.feature.scheduledbackup.ServerCopyDay
import com.librestatic.lightforge.feature.scheduledbackup.ServerSettingsChoice
import com.librestatic.lightforge.feature.scheduledbackup.ServerSettingsEntry
import com.librestatic.lightforge.feature.scheduledbackup.ServerSettingsFile
import com.librestatic.lightforge.feature.scheduledbackup.ServerDraft
import com.librestatic.lightforge.core.model.NaturalOrder
import com.librestatic.lightforge.feature.scheduledbackup.ServerFolderState
import com.librestatic.lightforge.feature.scheduledbackup.ServerSummary
import com.librestatic.lightforge.feature.scheduledbackup.UploadLedger
import com.librestatic.lightforge.feature.scheduledbackup.copyDays
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ServerScreen {
    Home,
    Connect,
    Identity,
    Folder,
    Plan,
    Settings,
    History,
    Days,
    Day,
    Restoring,
    Pick,
    Older,
}

/** What is being filled in while a server is added or changed. */
internal data class ServerSetup(
    /** The server being changed, null for a new one. */
    val editing: RemoteProfile? = null,
    /** The first step as it was typed, without the password. */
    val draft: ServerDraft? = null,
    /** The server as it was typed, once it has been tried. */
    val profile: RemoteProfile? = null,
    /** The code to compare before trusting it. */
    val code: String? = null,
    val keyName: String? = null,
    val busy: Boolean = false,
    val problem: RemoteFailure? = null,
    val refusal: RemoteRefusal? = null,
    val folder: ServerFolderState = ServerFolderState(),
    /** Only the folder changes: there are no steps before or after. */
    val folderOnly: Boolean = false,
    val schedule: BackupSchedule = BackupSchedule(),
)

/** What the server can bring back; [days] is null while it is being read. */
internal data class ServerContents(
    val days: List<ServerCopyDay>? = null,
    val problem: RemoteFailure? = null,
    /** It also holds copies of the earlier kind, in a single file. */
    val older: Boolean = false,
    /** The settings files beside the copies, newest first. */
    val settings: List<ServerSettingsEntry> = emptyList(),
)

/** What the person confirmed is this program on this computer: another port can be somebody else's. */
internal fun RemoteProfile.isSameServer(protocol: RemoteProtocol, host: String, port: Int): Boolean =
    this.protocol == protocol && this.host == host && this.port == port

/** Whether the question "is this your server?" was already answered for it; [before] is the one being changed. */
internal fun RemoteProfile.isConfirmed(before: RemoteProfile?): Boolean =
    trustedHostKey != null || before != null && before.isSameServer(protocol, host, port)

/** State and actions of "Copies on your server". One per activity, so it survives a rotation. */
@OptIn(ExperimentalCoroutinesApi::class)
/** Far more than the settings and every favorite take. */
private const val MaxSettingsBytes = 16L * 1024 * 1024

internal class ServerBackupModel(application: Application) : AndroidViewModel(application) {
    private val context: Application = application
    private val stores by lazy { ScheduledBackupStores.of(context) }
    private val vault = AndroidRemoteCredentialVault(context)
    private val albumsOnServers by lazy { (application as RemoteAlbumsHost).remoteAlbums }
    val pictures = ServerPictures(context)

    private val controller = MutableStateFlow<RemoteBackupController?>(null)
    private val mutableScreen = MutableStateFlow(ServerScreen.Home)
    val screen: StateFlow<ServerScreen> = mutableScreen.asStateFlow()
    private val mutableSetup = MutableStateFlow(ServerSetup())
    val setup: StateFlow<ServerSetup> = mutableSetup.asStateFlow()
    private val chosen = MutableStateFlow<String?>(null)
    private val mutableContents = MutableStateFlow(ServerContents())
    val contents: StateFlow<ServerContents> = mutableContents.asStateFlow()
    private val mutableDay = MutableStateFlow<ServerCopyDay?>(null)
    val day: StateFlow<ServerCopyDay?> = mutableDay.asStateFlow()
    private val mutablePhotos = MutableStateFlow<List<PhonePhoto>?>(null)
    val photos: StateFlow<List<PhonePhoto>?> = mutablePhotos.asStateFlow()
    private val mutableAlbums = MutableStateFlow<List<AlbumOption>>(emptyList())
    val albums: StateFlow<List<AlbumOption>> = mutableAlbums.asStateFlow()

    /** Null until they are read, so the welcome does not flash before the servers that exist. */
    val servers: StateFlow<List<ServerSummary>?> =
        controller
            .filterNotNull()
            .flatMapLatest { it.profiles }
            .flatMapLatest { profiles ->
                if (profiles.isEmpty()) flowOf(emptyList()) else combine(profiles.map(::summary)) { it.toList() }
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val current: StateFlow<ServerSummary?> =
        combine(servers, chosen) { all, id -> all?.firstOrNull { it.profile.id == id } ?: all?.firstOrNull() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var secret: Secret? = null
    /** The identity the person accepted in these steps, which the rest of the app takes once it is saved. */
    private var acceptedIdentity: String? = null
    private var key: ByteArray? = null
    private var session: ServerSession? = null
    private var work: Job? = null
    /** Where the steps of changing a server or its folder go back to. */
    private var origin = ServerScreen.Home
    /** Set while a server is connected for something other than copies. It is told once how that ended. */
    private var connected: ((RemoteProfile?) -> Unit)? = null

    fun attach(value: RemoteBackupController) {
        controller.value = value
    }

    private fun summary(profile: RemoteProfile): Flow<ServerSummary> {
        val status = ScheduledBackupStores.statusFlow(context, profile.id)
        val safe =
            stores
                .status(profile.id)
                .status
                // The list of copies is read when a run ends, not for every photo of one.
                .map { if (it.state == BackupRunState.Running) null else it.lastRunAt to it.state }
                .distinctUntilChanged()
                .map { stores.ledgers.load(profile.id).photoCount }
        // What the server does not have, counted again after each run and each change of what is copied. The last run
        // alone cannot tell: it may have been cancelled, cut short or asked for a few photos only.
        val missing =
            combine(
                    stores.status(profile.id).status.map { Triple(it.state == BackupRunState.Running, it.lastRunAt, it.state) }.distinctUntilChanged(),
                    stores.schedule(profile.id).schedule.map { it.scope }.distinctUntilChanged(),
                ) { run, scope -> run.first to scope }
                .flatMapLatest { (running, scope) ->
                    flow<Int?> {
                        // Nothing is claimed until it is counted.
                        emit(null)
                        if (!running) emit(filesMissing(profile.id, scope))
                    }
                }
                .flowOn(Dispatchers.IO)
        val hasAlbums = albumsOnServers.store.data.map { data -> data.albums.any { it.connectionId == profile.id } }.distinctUntilChanged()
        val summary =
            combine(stores.schedule(profile.id).schedule, status, safe, GalleryServerRestoreWorker.state(context, profile.id), hasAlbums) {
                schedule,
                now,
                count,
                restoring,
                albums ->
                ServerSummary(profile, schedule, now, count, restoring, albums)
            }
        return combine(summary, missing) { shown, count -> shown.copy(missing = count) }
    }

    private suspend fun filesMissing(server: String, scope: BackupScope): Int? =
        try {
            val database = GalleryDatabaseFactory.open(context)
            val source =
                RoomBackupMediaSource(
                    context,
                    database.libraryDao(),
                    audio = { audioForBackup(GallerySettingsRepository(context).settings.first().audio, database.audioDao()::backupItems) },
                )
            val located = context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
            select(source.candidates(), scope, stores.ledgers.load(server), null, located).size
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("ServerBackup", "Could not count what is left to copy: ${error.javaClass.simpleName}")
            null
        }

    fun open(screen: ServerScreen) {
        if (screen == ServerScreen.Settings || screen == ServerScreen.Pick) current.value?.takeIf { it.withoutPlan }?.let { return planCopies(it.profile) }
        mutableScreen.value = screen
        when (screen) {
            ServerScreen.Settings -> loadAlbums()
            ServerScreen.Days -> readServer()
            ServerScreen.Pick -> readPhone()
            else -> Unit
        }
    }

    fun choose(server: String) {
        if (server == current.value?.profile?.id) return
        chosen.value = server
        when (screen.value) {
            ServerScreen.Days -> readServer(server)
            ServerScreen.Pick -> readPhone(server)
            else -> Unit
        }
    }

    /** Back to the first screen, without what was half done. */
    fun home() {
        work?.cancel()
        disconnect()
        secret?.close()
        secret = null
        acceptedIdentity = null
        key?.fill(0)
        key = null
        mutableSetup.value = ServerSetup()
        mutableScreen.value = ServerScreen.Home
        mutableDay.value = null
        mutablePhotos.value = null
        mutableContents.value = ServerContents()
        connected?.let { done ->
            connected = null
            done(null)
        }
    }

    private fun disconnect() {
        val old = session ?: return
        session = null
        viewModelScope.launch(Dispatchers.IO) { old.close() }
    }

    // Adding a server, or changing one.

    fun add() {
        home()
        origin = ServerScreen.Home
        mutableScreen.value = ServerScreen.Connect
    }

    /**
     * Only connects a server and saves it, for screens that make no copies. [done] gets null when the person
     * leaves without one. It goes on with what was already typed when the screen is built again.
     */
    fun connectFor(done: (RemoteProfile?) -> Unit) {
        if (connected != null) return
        add()
        connected = done
    }

    /** The rest of the steps, for a server that was connected only for its albums. */
    private fun planCopies(profile: RemoteProfile) {
        home()
        origin = ServerScreen.Home
        mutableSetup.value = ServerSetup(profile = profile)
        mutableScreen.value = ServerScreen.Folder
        session = ServerSession.saved(context, profile)
        browse(emptyList())
    }

    fun edit() {
        val profile = current.value?.profile ?: return
        val from = screen.value
        home()
        origin = if (from == ServerScreen.Settings) from else ServerScreen.Home
        mutableSetup.value = ServerSetup(editing = profile)
        mutableScreen.value = ServerScreen.Connect
    }

    /** The server stopped being the one that was confirmed: it is looked at again before going on. */
    fun reviewIdentity() {
        val profile = current.value?.profile ?: return
        home()
        origin = ServerScreen.Home
        mutableSetup.value = ServerSetup(editing = profile, profile = profile, busy = true)
        attempt {
            secret = withContext(Dispatchers.IO) { vault.load(profile.id)?.use(::Secret) }
            if (secret == null) return@attempt edit()
            tryServer(profile)
        }
    }

    fun changeFolder() {
        val profile = current.value?.profile ?: return
        home()
        origin = ServerScreen.Settings
        mutableSetup.value = ServerSetup(editing = profile, profile = profile, folderOnly = true)
        mutableScreen.value = ServerScreen.Folder
        session = ServerSession.saved(context, profile)
        browse(RemotePath.parse(profile.root).segments, orStart = true)
    }

    fun back() {
        val state = mutableSetup.value
        when (screen.value) {
            ServerScreen.Identity,
            ServerScreen.Folder ->
                if (state.folderOnly || secret == null || state.editing != null && screen.value == ServerScreen.Identity) leaveSetup()
                else {
                    disconnect()
                    mutableSetup.update { it.copy(busy = false, problem = null) }
                    mutableScreen.value = ServerScreen.Connect
                }
            ServerScreen.Plan -> mutableScreen.value = ServerScreen.Folder
            ServerScreen.Connect -> leaveSetup()
            ServerScreen.Day -> mutableScreen.value = ServerScreen.Days
            else -> home()
        }
    }

    private fun leaveSetup() {
        val to = origin
        home()
        if (to != ServerScreen.Home) open(to)
    }

    fun pickedKey(uri: Uri) {
        viewModelScope.launch {
            val (name, bytes) =
                withContext(Dispatchers.IO) {
                    runCatching {
                            val name =
                                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                                    if (it.moveToFirst()) it.getString(0) else null
                                }
                            val bytes =
                                context.contentResolver.openInputStream(uri)?.use { input ->
                                    val buffer = ByteArray(MaxKeyBytes + 1)
                                    var size = 0
                                    while (size < buffer.size) {
                                        val read = input.read(buffer, size, buffer.size - size)
                                        if (read < 0) break
                                        size += read
                                    }
                                    buffer.copyOf(size).also { buffer.fill(0) }
                                }
                            name to bytes?.takeIf { it.size in 1..MaxKeyBytes }
                        }
                        .getOrDefault(null to null)
                }
            if (bytes == null) {
                mutableSetup.update { it.copy(problem = RemoteFailure.AUTHENTICATION, refusal = RemoteRefusal.KEY_NOT_OPENED) }
            } else {
                key?.fill(0)
                key = bytes
                mutableSetup.update { it.copy(keyName = name ?: uri.lastPathSegment.orEmpty(), problem = null) }
            }
        }
    }

    fun connect(draft: ServerDraft, password: CharArray) {
        val before = mutableSetup.value.editing
        // A server confirmed before, even a moment ago, stays confirmed as long as it is the same computer.
        val known = mutableSetup.value.profile ?: before
        val same = known != null && known.isSameServer(draft.protocol, draft.host, draft.port)
        val profile =
            RemoteProfile(
                id = before?.id ?: UUID.randomUUID().toString(),
                name = draft.name.ifBlank { draft.host }.take(120),
                protocol = draft.protocol,
                host = draft.host,
                port = draft.port,
                username = draft.username,
                root = if (same && before != null && before.host == draft.host && before.share == draft.share) before.root else "/",
                share = draft.share,
                domain = draft.domain,
                authKind = if (draft.withKey) RemoteAuthKind.PRIVATE_KEY else RemoteAuthKind.PASSWORD,
                trustedHostKey = known?.trustedHostKey.takeIf { same },
                tls = draft.tls,
            )
        secret?.close()
        secret = Secret(password, key.takeIf { draft.withKey })
        mutableSetup.update { it.copy(draft = draft, profile = profile, busy = true, problem = null, code = null) }
        attempt { tryServer(profile) }
    }

    /** Signs in; what comes next depends on whether the server was already confirmed. */
    private suspend fun tryServer(profile: RemoteProfile) {
        disconnect()
        val access = secret ?: throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
        // Adding a server for albums goes through these steps too: its checks are not a backup.
        val albums = connected?.let { RemoteTrafficBook.of(context).setup(profile.id) }
        val next = ServerSession(profile, access::credentials, albums)
        session = next
        try {
            next.use { it.stat(RemotePath.Root) }
        } catch (error: RemoteStorageException) {
            val code = error.observedHostKey
            if (code == null || error.failure !in Identity) throw error
            mutableSetup.update { it.copy(busy = false, code = code) }
            mutableScreen.value = ServerScreen.Identity
            return
        }
        val before = mutableSetup.value.editing
        if (profile.isConfirmed(before)) afterIdentity(profile)
        else {
            mutableSetup.update { it.copy(busy = false, code = null) }
            mutableScreen.value = ServerScreen.Identity
        }
    }

    fun confirmIdentity() {
        val state = mutableSetup.value
        val profile = (state.profile ?: return).let { if (state.code != null) it.copy(trustedHostKey = state.code) else it }
        if (state.busy) return
        state.code?.let { acceptedIdentity = it }
        mutableSetup.update { it.copy(profile = profile, busy = true) }
        attempt { if (state.code != null) tryServer(profile) else afterIdentity(profile) }
    }

    fun rejectIdentity() = home()

    private suspend fun afterIdentity(profile: RemoteProfile) {
        connected?.let { done ->
            save(profile)
            connected = null
            home()
            done(profile)
            return
        }
        val before = mutableSetup.value.editing
        if (before != null && before.root == profile.root && before.share == profile.share && before.host == profile.host) {
            save(profile)
            val fix = stores.status(profile.id).status.value.state == BackupRunState.NeedsAttention
            chosen.value = profile.id
            leaveSetup()
            if (fix) ScheduledBackupInstaller.backUpNow(context, profile.id)
            return
        }
        mutableSetup.update { it.copy(profile = profile, busy = false, folder = ServerFolderState()) }
        mutableScreen.value = ServerScreen.Folder
        val personal = RemotePath.parse("/home").let { home -> runCatching { home.child(profile.username) }.getOrNull() }
        val start =
            personal?.takeIf { path ->
                try {
                    session?.use { it.stat(path) }?.directory == true
                } catch (_: RemoteStorageException) {
                    false
                }
            } ?: RemotePath.Root
        browse(start.segments)
    }

    private suspend fun save(profile: RemoteProfile) {
        val credentials =
            secret?.credentials()
                ?: withContext(Dispatchers.IO) { vault.load(profile.id) }
                ?: throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
        val accepted = acceptedIdentity?.takeIf { it == profile.trustedHostKey }
        if (accepted != null) {
            withContext(Dispatchers.IO) {
                RemoteBackupProfiles.read(context).firstOrNull { it.id == profile.id }
                    ?.let { acceptServerIdentity(context, it, accepted) }
            }
        }
        controller.value?.saveProfile(profile, credentials)
    }

    private fun attempt(block: suspend () -> Unit) {
        work?.cancel()
        work =
            viewModelScope.launch {
                try {
                    block()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    val problem = (error as? RemoteStorageException)?.failure ?: RemoteFailure.INVALID_PATH
                    disconnect()
                    mutableSetup.update { it.copy(busy = false, problem = problem, refusal = (error as? RemoteStorageException)?.refusal) }
                    mutableScreen.value = ServerScreen.Connect
                }
            }
    }

    // The folder.

    /** [orStart] goes to the top when the folder is gone. */
    fun browse(path: List<String>, orStart: Boolean = false) {
        mutableSetup.update { it.copy(folder = ServerFolderState(path)) }
        folderWork {
            val listing =
                try {
                    it.use { browser -> browser.listFollowingLinks(RemotePath(path)) }
                } catch (error: RemoteStorageException) {
                    if (!orStart || path.isEmpty() || error.failure != RemoteFailure.NOT_FOUND) throw error
                    return@folderWork browse(emptyList())
                }
            val folders = listing.items.filter { item -> item.directory && !item.name.startsWith('.') }.map { item -> item.name }
            mutableSetup.update { state -> state.copy(folder = ServerFolderState(path, folders.sortedWith(String.CASE_INSENSITIVE_ORDER))) }
        }
    }

    fun createFolder(name: String) {
        val path = mutableSetup.value.folder.path
        mutableSetup.update { it.copy(folder = it.folder.copy(creating = true)) }
        folderWork {
            it.use { browser -> browser.createFolder(RemotePath(path).child(name)) }
            browse(path + name)
        }
    }

    /** Before anything is saved, the server has to show that it never writes over a file there. */
    fun useFolder() {
        val state = mutableSetup.value
        val profile = (state.profile ?: return).copy(root = RemotePath(state.folder.path).toString())
        mutableSetup.update { it.copy(folder = it.folder.copy(creating = true)) }
        folderWork {
            withContext(Dispatchers.IO) {
                val access = secret?.credentials() ?: vault.load(profile.id) ?: throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
                OwnStorageConnectionFactory().connect(profile, access, RemoteCancellation()).use { connection ->
                    connection.publishingProblem?.let { throw RemoteStorageException(it) }
                }
            }
            if (state.editing == null) {
                val schedule =
                    BackupSchedule(
                        enabled = true,
                        frequency = BackupFrequency.Daily,
                        profileId = profile.id,
                        scope = BackupScope(BackupScopeKind.All),
                        chargingOnly = false,
                    )
                mutableSetup.update { now -> now.copy(profile = profile, folder = state.folder, schedule = schedule) }
                loadAlbums()
                mutableScreen.value = ServerScreen.Plan
            } else {
                if (profile != state.editing) {
                    if (secret != null) save(profile)
                    else withContext(Dispatchers.IO) { vault.load(profile.id) }?.let { controller.value?.saveProfile(profile, it) }
                    // What the earlier folder holds stays there; the new one starts without copies.
                    withContext(Dispatchers.IO) {
                        ScheduledBackupInstaller.stop(context, profile.id)
                        stores.startOver(profile.id)
                    }
                }
                chosen.value = profile.id
                leaveSetup()
            }
        }
    }

    private fun folderWork(block: suspend (ServerSession) -> Unit) {
        val open = session ?: return
        work?.cancel()
        work =
            viewModelScope.launch {
                try {
                    block(open)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    val problem = (error as? RemoteStorageException)?.failure ?: RemoteFailure.INVALID_PATH
                    mutableSetup.update { it.copy(folder = it.folder.copy(folders = null, problem = problem, creating = false)) }
                }
            }
    }

    // What to copy and when.

    fun plan(schedule: BackupSchedule) = mutableSetup.update { it.copy(schedule = schedule) }

    fun start() {
        val state = mutableSetup.value
        val profile = state.profile ?: return
        if (state.busy) return
        mutableSetup.update { it.copy(busy = true) }
        attempt {
            save(profile)
            chosen.value = profile.id
            apply(profile.id, state.schedule)
            home()
            // The first copy does not wait for a day to pass, but it does wait for Wi-Fi if that was asked.
            if (state.schedule.frequency != BackupFrequency.Manual) {
                ScheduledBackupInstaller.backUpNow(context, profile.id, unmetered = state.schedule.unmeteredOnly)
            }
        }
    }

    fun change(schedule: BackupSchedule) {
        current.value?.profile?.id?.let { apply(it, schedule) }
    }

    private fun apply(server: String, schedule: BackupSchedule) {
        val next = schedule.copy(profileId = server, enabled = schedule.frequency != BackupFrequency.Manual)
        stores.schedule(server).update { next }
        ScheduledBackupInstaller.apply(context, server, next)
    }

    fun copyNow() {
        current.value?.takeIf { it.withoutPlan }?.let { return planCopies(it.profile) }
        current.value?.profile?.id?.let { ScheduledBackupInstaller.backUpNow(context, it) }
    }

    fun stop(pause: Boolean) {
        current.value?.profile?.id?.let { ScheduledBackupInstaller.stop(context, it, pause) }
    }

    /** [keepAccess] when a folder of the phone is still kept the same on that server. */
    fun remove(keepAccess: (String) -> Boolean) {
        val id = current.value?.profile?.id ?: return
        home()
        viewModelScope.launch {
            GalleryServerRestoreWorker.stop(context, id)
            withContext(Dispatchers.IO) { ScheduledBackupInstaller.remove(context, id) }
            albumsOnServers.removeServer(id)
            controller.value?.deleteProfile(id, keepAccess(id))
        }
    }

    // Bringing photos back.

    fun readServer(server: String? = current.value?.profile?.id) {
        val profile = servers.value?.firstOrNull { it.profile.id == server }?.profile ?: return
        work?.cancel()
        disconnect()
        val open = ServerSession.saved(context, profile)
        session = open
        mutableContents.value = ServerContents()
        work =
            viewModelScope.launch {
                mutableContents.value =
                    try {
                        val items = open.use { it.listFollowingLinks(RemotePath.parse(profile.root), MaxCopies) }.items.filter { !it.directory }
                        withContext(Dispatchers.Default) {
                            val zone = ZoneId.systemDefault()
                            val copies = items.mapNotNull { ServerCopy.of(it.name, it.size, it.modifiedMillis) }
                            ServerContents(
                                copyDays(copies) { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() },
                                older = items.any { it.name.endsWith(".lightforge.zip", ignoreCase = true) },
                                settings = ServerSettingsFile.found(
                                    items.map { it.name to it.modifiedMillis },
                                    own = stores.settingsSent(profile.id).takeIf { it.isFile }?.readText(),
                                ),
                            )
                        }
                    } catch (error: RemoteStorageException) {
                        ServerContents(problem = error.failure)
                    }
            }
    }

    /**
     * What each of [files] holds, the most useful one first. A file that cannot be read is left out, so the list
     * can be empty when the server stopped answering.
     */
    suspend fun settingsChoices(files: List<ServerSettingsEntry>): List<ServerSettingsChoice> =
        withContext(Dispatchers.IO) {
            ServerSettingsFile.ordered(
                files.mapNotNull { file ->
                    try {
                        val held = GalleryBackupCodec.count(readSettings(file.name))
                        ServerSettingsChoice(file, held.servers, held.albums, held.favorites)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.w("ServerBackup", "A settings file on the server cannot be read", error)
                        null
                    }
                },
            )
        }

    /** The settings file [name] of the chosen server, read on its own connection. */
    suspend fun readSettings(name: String): String {
        val profile = checkNotNull(current.value?.profile)
        val open = ServerSession.saved(context, profile)
        return try {
            open.use { browser ->
                browser.open(RemotePath.parse(profile.root).child(name)).use { source ->
                    check(source.size in 1..MaxSettingsBytes) { "Settings file of an unexpected size" }
                    val bytes = ByteArray(source.size.toInt())
                    var position = 0
                    while (position < bytes.size) {
                        val count = source.read(position.toLong(), bytes, position, bytes.size - position)
                        if (count <= 0) throw RemoteStorageException(RemoteFailure.CONNECTION)
                        position += count
                    }
                    String(bytes, Charsets.UTF_8)
                }
            }
        } finally {
            open.close()
        }
    }

    fun openDay(value: ServerCopyDay) {
        mutableDay.value = value
        mutableScreen.value = ServerScreen.Day
    }

    fun restore(copies: List<ServerCopy>, folder: Uri?) {
        val id = current.value?.profile?.id ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { GalleryServerRestoreWorker.start(context, id, copies, folder) }
            home()
            mutableScreen.value = ServerScreen.Restoring
        }
    }

    fun stopRestoring() {
        current.value?.profile?.id?.let { GalleryServerRestoreWorker.stop(context, it) }
    }

    suspend fun picture(copy: ServerCopy) = session?.let { pictures.onServer(it, copy) }

    // Choosing photos of the phone.

    private fun readPhone(server: String? = current.value?.profile?.id) {
        if (server == null) return
        mutablePhotos.value = null
        work?.cancel()
        work =
            viewModelScope.launch {
                mutablePhotos.value =
                    withContext(Dispatchers.IO) {
                        val ledger = stores.ledgers.load(server)
                        GalleryDatabaseFactory.open(context)
                            .libraryDao()
                            .scheduledBackupCandidates()
                            .sortedByDescending { it.timelineSortMillis }
                            .map {
                                PhonePhoto(
                                    id = it.mediaStoreId,
                                    name = it.displayName.orEmpty(),
                                    isVideo = it.mediaType == android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                                    size = it.sizeBytes,
                                    takenAt = it.timelineSortMillis,
                                    saved = UploadLedger.ledgerKey(it.mediaStoreId, it.generationModified) in ledger,
                                )
                            }
                    }
            }
    }

    fun copyChosen(photos: Set<Long>) {
        val id = current.value?.profile?.id ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ScheduledBackupInstaller.backUpNow(context, id, photos) }
            home()
        }
    }

    private fun loadAlbums() {
        viewModelScope.launch {
            mutableAlbums.value =
                withContext(Dispatchers.IO) {
                    runCatching { GalleryDatabaseFactory.open(context).libraryDao().scheduledBackupAlbums() }
                        .getOrDefault(emptyList())
                        .map { AlbumOption(it.bucketId, it.name ?: it.bucketId.toString(), it.itemCount) }
                        .sortedWith(compareBy(NaturalOrder) { it.name })
                }
        }
    }

    override fun onCleared() {
        val old = session
        if (old != null) kotlin.concurrent.thread(name = "server-session-close") { old.close() }
        secret?.close()
        key?.fill(0)
    }

    /** Typed once and used for each attempt, because every connection wipes its own copy. */
    private class Secret(private val text: CharArray, key: ByteArray?) : java.io.Closeable {
        private val key = key?.copyOf()

        constructor(
            saved: RemoteCredentials
        ) : this(
            when (saved) {
                is RemoteCredentials.Password -> saved.value.copyOf()
                is RemoteCredentials.PrivateKey -> saved.passphrase.copyOf()
            },
            (saved as? RemoteCredentials.PrivateKey)?.bytes,
        )

        fun credentials(): RemoteCredentials =
            if (key != null) RemoteCredentials.PrivateKey(key.copyOf(), text.copyOf()) else RemoteCredentials.Password(text.copyOf())

        override fun close() {
            text.fill('\u0000')
            key?.fill(0)
        }
    }

    private companion object {
        const val MaxKeyBytes = 1024 * 1024
        const val MaxCopies = 200_000
        val Identity = setOf(RemoteFailure.IDENTITY_REQUIRED, RemoteFailure.IDENTITY_CHANGED)
    }
}
