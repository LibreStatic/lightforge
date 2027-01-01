package com.librestatic.lightforge

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.librestatic.lightforge.core.data.AudioListRepository
import com.librestatic.lightforge.core.data.AudioListRequest
import com.librestatic.lightforge.core.data.ServerAudioRepository
import com.librestatic.lightforge.core.data.serverFolder
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.database.audioServer
import com.librestatic.lightforge.core.model.DeviceVolumes
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.audioVolume
import com.librestatic.lightforge.core.preferences.AudioSettings
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaTypes
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** The picture inside an audio file, if it has one, and how long it is when that is known. */
internal data class AudioCover(val image: Bitmap?, val durationMillis: Long)

/** The lists of audio of the whole app: what is in them, what is selected and what can be done with it. */
internal class AudioListViewModel(application: Application) : AndroidViewModel(application) {
    private val database by lazy { GalleryDatabaseFactory.open(application) }
    private val lists by lazy { AudioListRepository(database) }
    private val servers by lazy { ServerAudioRepository(database) }
    private val engine by lazy { (application as RemoteAlbumsHost).remoteAlbums }

    /** The last lists, so that going back to one finds it as it was. */
    private val opened = object : LinkedHashMap<AudioListRequest, Flow<PagingData<AudioItemEntity>>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<AudioListRequest, Flow<PagingData<AudioItemEntity>>>) = size > 4
    }

    fun pages(request: AudioListRequest): Flow<PagingData<AudioItemEntity>> = opened.getOrPut(request) {
        flow { emitAll(Pager(PagingConfig(pageSize = 90, jumpThreshold = 360, maxSize = 720)) { lists.pages(request) }.flow) }
            .flowOn(Dispatchers.IO)
            .cachedIn(viewModelScope)
    }

    fun count(request: AudioListRequest): Flow<Long> = flow { emitAll(lists.count(request)) }.flowOn(Dispatchers.IO)

    /** The file of a tile that is among photos. */
    suspend fun item(key: MediaKey): AudioItemEntity? =
        withContext(Dispatchers.IO) { key.audioVolume?.let { lists.item(it, key.mediaStoreId) } }

    /** Plays [tapped] and, if the person wants it so, the rest of its folder after it. */
    fun play(tapped: AudioItemEntity, settings: AudioSettings) {
        viewModelScope.launch {
            val folder = if (settings.queueFolder) withContext(Dispatchers.IO) { lists.folderOf(tapped, settings.kinds) } else emptyList()
            val context = getApplication<Application>()
            val ref = tapped.ref()
            if (ref == null) playDeviceAudio(context, tapped, folder, settings.queueFolder)
            else playServerAudio(context, engine, ref, folder.mapNotNull { it.ref() }, settings.queueFolder)
        }
    }

    // Pictures

    private val covers = object : LruCache<String, AudioCover>(MaxCoverBytes) {
        override fun sizeOf(key: String, value: AudioCover) = 64 + (value.image?.allocationByteCount ?: 0)
    }
    private val reading = Semaphore(3)

    fun knownCover(item: AudioItemEntity): AudioCover? = covers[item.version()]

    /** Null when it could not be found out now. */
    suspend fun cover(item: AudioItemEntity, edgePx: Int): AudioCover? {
        knownCover(item)?.let { return it }
        val ref = item.ref()
        val found = if (ref == null) deviceCover(item, edgePx) else serverCover(ref)
        return found?.also { covers.put(item.version(), it) }
    }

    private suspend fun deviceCover(item: AudioItemEntity, edgePx: Int): AudioCover = reading.withPermit {
        withContext(Dispatchers.IO) {
            val edge = edgePx.coerceIn(96, 512)
            val image = try {
                getApplication<Application>().contentResolver.loadThumbnail(item.deviceUri(), Size(edge, edge), null)
            } catch (_: IOException) {
                // Most recordings have none.
                null
            } catch (_: SecurityException) {
                null
            }
            AudioCover(image, item.durationMillis)
        }
    }

    /** By the rules of the person for each network, as in the folders of a server. */
    private suspend fun serverCover(ref: RemoteMediaRef): AudioCover? {
        var image: Bitmap? = engine.tiles.cached(ref)
        val found = image != null || engine.tiles.load(ref) { image = it }
        val duration = engine.tiles.media(ref).durationMillis
        if (duration > 0) withContext(Dispatchers.IO) { servers.learnDuration(ref.connectionId, ref.path.toString(), duration) }
        return if (found || duration > 0) AudioCover(image, duration) else null
    }

    // Selection: only files of the device, because nothing here can be done with one of a server.

    private val mutableSelected = MutableStateFlow<Map<String, AudioItemEntity>>(emptyMap())
    val selected = mutableSelected.asStateFlow()
    private var selectedIn: AudioListRequest? = null

    /** What was selected in one list is not selected in another. */
    fun enter(request: AudioListRequest) {
        if (selectedIn?.scope != request.scope || selectedIn?.kinds != request.kinds) clearSelection()
        selectedIn = request
    }

    fun select(item: AudioItemEntity, chosen: Boolean) {
        if (item.volumeName !in DeviceVolumes) return
        mutableSelected.update { if (chosen) it + (item.audioId to item) else it - item.audioId }
    }

    fun clearSelection() { mutableSelected.value = emptyMap() }

    fun selectAll() {
        val request = selectedIn ?: return
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { onDevice(lists.all(request)).associateBy { it.audioId } }
            if (selectedIn == request) mutableSelected.value = all
        }
    }

    /**
     * The questions Android asks before it deletes the selected files, a few hundred files in each. Null when it
     * cannot ask for them, as when a card was taken out.
     */
    suspend fun deleteRequests(): List<android.app.PendingIntent>? = withContext(Dispatchers.IO) {
        try {
            audioDeletions(selected.value.values).map { part ->
                MediaStore.createDeleteRequest(getApplication<Application>().contentResolver, part.map { it.deviceUri() })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("AudioList", "Could not ask to delete audio", failure)
            null
        }
    }

    private companion object {
        const val MaxCoverBytes = 12 * 1024 * 1024
    }
}

/** What of [items] is on the device: nothing of a server may reach a request to Android. */
internal fun onDevice(items: Collection<AudioItemEntity>): List<AudioItemEntity> = items.filter { it.volumeName in DeviceVolumes }

/** The files to delete, in the parts Android accepts. */
internal fun audioDeletions(items: Collection<AudioItemEntity>): List<List<AudioItemEntity>> = onDevice(items).chunked(AudioShareLimit)

/** How many files go to another app or to Android at once. */
internal const val AudioShareLimit = 500

/** Sends these files to another app; null when there is nothing to send. */
internal fun audioShareIntent(items: Collection<AudioItemEntity>): Intent? {
    val files = onDevice(items)
    if (files.isEmpty()) return null
    val uris = ArrayList(files.map { it.deviceUri() })
    return Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = files.mapTo(HashSet()) { it.mimeType }.singleOrNull() ?: "audio/*"
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** One name for one file, also in the queue of the player when it is on the device. */
internal val AudioItemEntity.audioId: String get() = deviceAudioId(volumeName, mediaStoreId)

private fun AudioItemEntity.version() = "$audioId/$generationModified/$sizeBytes"

/** The file on its server; null for one of the device. */
internal fun AudioItemEntity.ref(): RemoteMediaRef? {
    val connectionId = audioServer(volumeName) ?: return null
    val type = mimeType.orEmpty()
    return RemoteMediaRef(
        connectionId,
        RemotePath(serverFolder(relativePath).split('/').filter { it.isNotEmpty() } + displayName.orEmpty()),
        sizeBytes,
        generationModified,
        RemoteMediaTypes.kindOf(type),
        type,
    )
}
