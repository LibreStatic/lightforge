package com.librestatic.lightforge.feature.remotealbums

import android.util.Log
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A photo or video of a server for the library, and where it goes while nobody knows when it was taken. */
data class RemoteIndexedPhoto(val ref: RemoteMediaRef, val fileDateMillis: Long)

/** The part of the library of the app that holds the photos of servers shown in Photos. It never reaches a server. */
interface RemotePhotosIndex {
    /** Before a collection is read. [address] tells the server apart in any install. */
    suspend fun begin(connectionId: String, root: RemotePath, address: String)

    /** When the collection was last read to the end by these [rules]; 0 when it was not. */
    suspend fun completedAt(connectionId: String, root: RemotePath, rules: String): Long

    /** What is in one folder now; there is more in it when not [whole]. */
    suspend fun save(connectionId: String, folder: RemotePath, photos: List<RemoteIndexedPhoto>, whole: Boolean)

    /** The audio of the same folder, which is never among its photos. */
    suspend fun saveSounds(connectionId: String, folder: RemotePath, sounds: List<RemoteIndexedPhoto>, whole: Boolean) = Unit

    /**
     * Every folder was gone through: these were [seen], and nothing is known about the [unread] ones. [cut] when the
     * collection has more than what is kept of one.
     */
    suspend fun finish(connectionId: String, root: RemotePath, rules: String, seen: Set<RemotePath>, unread: Set<RemotePath>, cut: Boolean)

    /** Hides at once what is not [shown]; [servers] are the ones that are still in the app, or null when that is not known. */
    suspend fun show(servers: Set<String>?, collections: Set<Pair<String, RemotePath>>, shown: (connectionId: String, folder: RemotePath) -> Boolean)

    /** What the contents of that version of the file say. */
    suspend fun learn(photo: RemoteIndexedPhoto, width: Int, height: Int, durationMillis: Long, takenMillis: Long?)

    /** The app renamed or moved a file or a folder on the server. */
    suspend fun moved(connectionId: String, from: RemotePath, to: RemotePath)

    /** The app deleted a file or a folder on the server. */
    suspend fun deleted(connectionId: String, path: RemotePath)
}

/**
 * Reads the collections that are shown in Photos without their screens being open. Only listings: not one file is
 * opened, and pictures and the date a photo was taken come later, with its thumbnail.
 *
 * It never uses roaming, and other networks only as far as the person lets the app load ahead on them. When a server
 * cannot be reached what is known of it stays as it is.
 */
class RemotePhotosReader(
    private val folders: RemoteFolders,
    private val index: RemotePhotosIndex,
    private val data: StateFlow<RemoteAlbumsData>,
    private val servers: () -> List<RemoteProfile>,
    private val network: () -> RemoteNetwork?,
    private val networkChanges: Flow<RemoteNetwork?>,
    /** Whether there is room to save more. */
    private val mayStore: () -> Boolean,
    private val io: CoroutineDispatcher,
    private val limits: RemoteLibrary.Limits = RemoteLibrary.Limits(),
    private val refreshMillis: Long = 6 * 60 * 60 * 1000L,
    private val retryMillis: Long = 15 * 60 * 1000L,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Nothing is saved between a change of the settings and hiding what they no longer show. */
    private val saving = Mutex()

    /** Goes on until it is cancelled. */
    suspend fun run() =
        withContext(io) {
            coroutineScope {
                launch {
                    data.map(::shownPart).distinctUntilChanged().collect {
                        try {
                            hideTheRest()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Log.w("RemotePhotos", "Could not hide a collection", error)
                        }
                    }
                }
                combine(data.map(::plan).distinctUntilChanged(), networkChanges.onStart { emit(network()) }.distinctUntilChanged(), ::Pair)
                    .collectLatest {
                        while (true) {
                            delay(if (readAll()) refreshMillis else retryMillis)
                        }
                    }
            }
        }

    /** False when a server that should have been read could not be. */
    internal suspend fun readAll(): Boolean {
        var well = true
        val current = data.value
        for (album in current.albums.filter(current::isInPhotos)) {
            if (!allowed(album.connectionId)) continue
            well =
                try {
                    val read = index.completedAt(album.connectionId, album.path, rules(current, album.connectionId))
                    now() - read in 0 until refreshMillis || read(album)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // The storage may be full; what is saved is still good.
                    Log.w("RemotePhotos", "Could not save a collection", error)
                    false
                } && well
        }
        return well
    }

    /** A folder that was read for another reason, as when the person opens it. */
    suspend fun folderRead(connectionId: String, path: RemotePath, folder: RemoteFolder) {
        saving.withLock {
            if (data.value.showsInPhotos(connectionId, path)) save(connectionId, path, folder)
        }
    }

    /** What making the thumbnail of a photo told about it. */
    suspend fun learned(ref: RemoteMediaRef, thumbnail: RemoteThumbnail) {
        if (!thumbnail.dateRead || !data.value.showsInPhotos(ref.connectionId, ref.path.parent ?: return)) return
        index.learn(indexed(ref, ZoneId.systemDefault()), thumbnail.width, thumbnail.height, thumbnail.durationMillis, thumbnail.takenMillis)
    }

    suspend fun moved(connectionId: String, from: RemotePath, to: RemotePath) =
        saving.withLock {
            index.moved(connectionId, from, to)
            fun shown(path: RemotePath) = path.parent?.let { data.value.showsInPhotos(connectionId, it) } == true
            // It is still the same photo, for when it is back.
            if (shown(from) && !shown(to)) index.deleted(connectionId, to)
        }

    suspend fun deleted(connectionId: String, path: RemotePath) = saving.withLock { index.deleted(connectionId, path) }

    /** The app changed what is in these folders, which may not be open. */
    suspend fun changed(connectionId: String, changed: List<RemotePath>) =
        withContext(io) {
            for (path in changed) {
                if (!data.value.showsInPhotos(connectionId, path)) continue
                try {
                    folderRead(connectionId, path, folders.loadLast(connectionId, path))
                } catch (error: RemoteStorageException) {
                    currentCoroutineContext().ensureActive()
                    // The next time that the collection is read finds it.
                    Log.i("RemotePhotos", "Could not read a folder that changed: ${error.failure}")
                }
            }
        }

    private suspend fun hideTheRest() =
        saving.withLock {
            val current = data.value
            val known = runCatching { servers().mapTo(HashSet()) { it.id } }.getOrNull()
            val collections = current.albums.filter(current::isInPhotos).mapTo(HashSet()) { it.connectionId to it.path }
            index.show(known, collections, current::showsInPhotos)
        }

    private fun allowed(connectionId: String): Boolean {
        val current = network() ?: return false
        return current != RemoteNetwork.Roaming && data.value.settingsFor(connectionId).loadAhead.allowed(current)
    }

    private fun mayGoOn(album: RemoteAlbum) =
        allowed(album.connectionId) && mayStore() && data.value.let { now -> now.albums.any { it.id == album.id && now.isInPhotos(it) } }

    /** Folder by folder, keeping none of the photos in memory. */
    private suspend fun read(album: RemoteAlbum): Boolean {
        val connectionId = album.connectionId
        val address = servers().firstOrNull { it.id == connectionId }?.photosAddress ?: return true
        val rules = rules(data.value, connectionId)
        index.begin(connectionId, album.path, address)
        val queue = ArrayDeque(listOf(album.path))
        val seen = HashSet<RemotePath>()
        val unread = HashSet<RemotePath>()
        val marks = HashMap<RemotePath, RemoteFolderMark>()
        var files = 0
        var cut = false
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            // Starts again when the network, the settings or the room for it change.
            if (!mayGoOn(album)) return false
            val path = queue.removeFirst()
            if (seen.size >= limits.folders || files >= limits.files) {
                unread += path
                cut = true
                continue
            }
            val folder =
                try {
                    val listed = folders.loadLast(connectionId, path, refreshMillis)
                    // The ones without an ending are only known to be photos by how they begin.
                    val unnamed = listed.unchecked.filter { RemoteMediaTypes.known(it.name) == null }
                    if (unnamed.isEmpty()) listed else folders.checkTypes(connectionId, path, listed, unnamed) {}
                } catch (error: RemoteStorageException) {
                    currentCoroutineContext().ensureActive()
                    // Without its first folder there is nothing to compare with, not even when it is said not to exist: a
                    // disk that is not connected looks like that.
                    if (error.failure in EndsReading || path == album.path) return false
                    if (error.failure != RemoteFailure.NOT_FOUND) unread += path
                    continue
                }
            // The same folder again, through a link.
            if (folder.mark.repeatsAbove(path, marks)) continue
            marks[path] = folder.mark
            val saved =
                saving.withLock {
                    currentCoroutineContext().ensureActive()
                    data.value.showsInPhotos(connectionId, path).also { if (it) save(connectionId, path, folder) }
                }
            if (!saved) continue
            seen += path
            files += folder.media.size + folder.sounds.size
            if (folder.truncated) cut = true
            for (inside in folder.folders) {
                if (path.segments.size >= limits.depth || isSystemFolder(path, folder.folders, inside.name)) continue
                queue += path.child(inside.name)
            }
        }
        saving.withLock {
            // With other settings than at the start, what was read is not what they ask for.
            if (rules != rules(data.value, connectionId) || !mayGoOn(album)) return false
            index.finish(connectionId, album.path, rules, seen, unread, cut)
        }
        return true
    }

    private suspend fun save(connectionId: String, path: RemotePath, folder: RemoteFolder) {
        val zone = ZoneId.systemDefault()
        index.save(connectionId, path, folder.media.map { indexed(it, zone) }, whole = !folder.truncated)
        index.saveSounds(connectionId, path, folder.sounds.map { indexed(it, zone) }, whole = !folder.truncated)
    }

    private fun indexed(ref: RemoteMediaRef, zone: ZoneId) = RemoteIndexedPhoto(ref, RemoteDates.of(ref, zone, now()))

    /** What decides which files of a server count. */
    private fun rules(current: RemoteAlbumsData, connectionId: String): String {
        val settings = current.settingsFor(connectionId)
        val leftOut = current.leftOut(connectionId).map { it.toString() }.sorted()
        // The word changes when more kinds of files are kept, so that what was read before is read again.
        return remoteKey("audio", settings.showHidden.toString(), settings.readTypes.toString(), *leftOut.toTypedArray())
    }

    /** What it takes to begin again. */
    private fun plan(data: RemoteAlbumsData) =
        data.albums.filter(data::isInPhotos).map { listOf(it.id, it.connectionId, it.path, data.settingsFor(it.connectionId).loadAhead) } to
            data.albums.map { it.connectionId }.toSet().associateWith { rules(data, it) }

    private fun shownPart(data: RemoteAlbumsData) =
        data.albums.map { listOf(it.connectionId, it.path, it.excluded, data.isInPhotos(it)) }

    private companion object {
        val EndsReading =
            setOf(
                RemoteFailure.AUTHENTICATION, RemoteFailure.IDENTITY_REQUIRED, RemoteFailure.IDENTITY_CHANGED,
                RemoteFailure.CONNECTION, RemoteFailure.CANCELLED,
            )
    }
}

/** Whether the photos of this folder are among the ones of the device. */
internal fun RemoteAlbumsData.showsInPhotos(connectionId: String, folder: RemotePath): Boolean =
    copy(albums = albums.filter(::isInPhotos)).shows(connectionId, folder)

/** The same for the same account of the same server in any install, and it does not say which one it is. */
internal val RemoteProfile.photosAddress: String
    get() = "address:" + remoteKey(protocol.name, host.lowercase(), port.toString(), username, share.lowercase(), domain.lowercase())
