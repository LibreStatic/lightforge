package com.librestatic.lightforge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.CancellationSignal
import android.util.Log
import com.librestatic.lightforge.core.data.ServerAudioRepository
import com.librestatic.lightforge.core.data.ServerItemsRepository
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.database.ServerItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ServerVolume
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.core.thumbnail.ThumbnailSource
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsEngine
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.remotealbums.RemoteTiles
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** The photos of server collections in Photos, one for the whole app. Creating it touches neither the disk nor a server. */
internal class ServerPhotos(private val context: Context, engine: () -> RemoteAlbumsEngine) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine by lazy(engine)
    private val items by lazy { ServerItemsRepository(GalleryDatabaseFactory.open(context)) }
    private val pictures by lazy { ServerPhotoPictures(context, this.engine, items, scope) }
    private val started = AtomicBoolean()

    /** Whether Photos shows any collection. */
    val shown: Flow<Boolean> = flow { emitAll(this@ServerPhotos.engine.showsInPhotos()) }.flowOn(Dispatchers.IO)

    /** The collections, as server and folder, that have more than what Photos keeps of one. */
    val cut: Flow<Set<Pair<String, String>>> = flow { emitAll(items.cut) }.flowOn(Dispatchers.IO)

    val loader: ThumbnailLoader
        get() = pictures.loader

    /** Goes on reading the collections, by the rules of each network, for as long as the app is there. */
    fun start() {
        if (started.compareAndSet(false, true)) scope.launch { engine.showInPhotos(ServerPhotosIndex(items, ServerAudioRepository(GalleryDatabaseFactory.open(context)))) }
    }

    suspend fun ref(key: MediaKey): RemoteMediaRef? =
        if (key.volumeName == ServerVolume) items.shown(key.mediaStoreId)?.ref() else null

    suspend fun item(ref: RemoteMediaRef): ServerItemEntity? =
        items.shown(ref.connectionId, (ref.path.parent ?: return null).toString(), ref.name)
}

internal fun ServerItemEntity.ref() =
    RemoteMediaRef(
        connectionId,
        RemotePath(folder.split('/').filter { it.isNotEmpty() } + displayName),
        sizeBytes,
        modifiedMillis,
        if (mediaType == 3) MediaKind.Video else MediaKind.Image,
        mimeType,
    )

/**
 * Pictures of these photos, from the same saved ones and by the same rules for each network as in the screens of a
 * server. The small one that is inside most photos comes first. When it is too small for its tile a good one replaces
 * it, which Photos sees as another version of the photo.
 */
internal class ServerPhotoPictures(
    context: Context,
    private val engine: RemoteAlbumsEngine,
    private val items: ServerItemsRepository,
    private val scope: CoroutineScope,
) {
    /** The last tiles that need a better picture, the newest one at the end. */
    private val small = LinkedHashMap<Long, RemoteMediaRef>()
    private val failed = LinkedHashSet<Long>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val watching = AtomicBoolean()

    /** Apart from the one for the photos of the device, which never waits for a server. */
    val loader = ThumbnailLoader(ThumbnailSource(::picture), MaxMemoryBytes, callbackContext = context.applicationContext)

    init {
        scope.launch { for (more in wake) improve() }
    }

    private fun picture(request: ThumbnailRequest, signal: CancellationSignal): Bitmap {
        val id = request.mediaKey.mediaStoreId
        val ref = runBlocking { items.shown(id) }?.ref() ?: throw IOException("Not in Photos any more")
        signal.throwIfCanceled()
        val thumbnail =
            try {
                // A tile on screen: it loads also while the phone is too full to save anything.
                engine.thumbnails.obtain(ref, needFull = request.generationModified % 2 == 1L, engine.shownEffort(ref))
                    ?: throw IOException("No picture yet")
            } catch (error: IOException) {
                lacks(id)
                throw error
            }
        // It may have been made before the photo was in Photos.
        engine.tellPhotos { learned(ref, thumbnail) }
        if (thumbnail.isEmpty) throw IOException("No picture in this file")
        val edge = maxOf(request.widthPx, request.heightPx)
        if (!thumbnail.full && isSmall(thumbnail.image, edge)) {
            synchronized(small) {
                small.remove(id)
                small[id] = ref
                if (small.size > MaxWaiting) small.keys.iterator().run { next(); remove() }
            }
            wake.trySend(Unit)
        }
        return RemoteTiles.decode(thumbnail.image, edge) ?: throw IOException("Damaged picture")
    }

    private fun isSmall(image: ByteArray, edge: Int): Boolean {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(image, 0, image.size, size)
        return maxOf(size.outWidth, size.outHeight) * 115 / 100 < edge
    }

    /** What was on screen last goes first. */
    private suspend fun improve() {
        while (true) {
            val next = synchronized(small) { small.entries.toList().takeLast(Together).map { it.key to it.value }.onEach { small.remove(it.first) } }
            if (next.isEmpty()) return
            coroutineScope { next.forEach { (id, ref) -> launch { improve(id, ref) } } }
        }
    }

    private suspend fun improve(id: Long, ref: RemoteMediaRef) {
        try {
            val effort = engine.thumbnailEffort(ref)
            if (effort.full && engine.thumbnails.obtain(ref, needFull = true, effort)?.full == true) items.newPictures(listOf(id), better = true)
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            // The small one stays.
        } catch (error: Exception) {
            Log.w("RemotePhotos", "Could not improve a picture", error)
        }
    }

    /** Photos asks again for the ones that could not be had when there is another network. */
    private fun lacks(id: Long) {
        synchronized(failed) {
            failed.remove(id)
            failed += id
            if (failed.size > MaxFailed) failed.iterator().run { next(); remove() }
        }
        if (!watching.compareAndSet(false, true)) return
        scope.launch {
            // The first one is the network there is now.
            engine.networkChanges().drop(1).filterNotNull().collect {
                val again = synchronized(failed) { failed.toList().also { failed.clear() } }
                if (again.isNotEmpty()) items.newPictures(again, better = false)
            }
        }
    }

    private companion object {
        const val MaxMemoryBytes = 24L * 1024 * 1024
        const val MaxWaiting = 48
        const val MaxFailed = 200
        const val Together = 3
    }
}
