package com.librestatic.lightforge.feature.remotealbums

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.RemoteVolume
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoadPriority
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.core.thumbnail.ThumbnailSource
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** A remote photo or video as the viewer and its filmstrip know the ones on the device. */
data class RemoteMedia(
    val ref: RemoteMediaRef,
    override val mediaKey: MediaKey,
    override val width: Int = 0,
    override val height: Int = 0,
    override val durationMillis: Long = 0,
) : ViewerMedia {
    override val viewerId: String
        get() = "remote:${ref.key}"

    override val kind: MediaKind
        get() = ref.kind

    override val generationModified: Long
        get() = QuickGeneration

    override val timelineSortMillis: Long
        get() = ref.modifiedMillis

    override val isFavorite: Boolean
        get() = false

    override val displayName: String
        get() = ref.name

    internal companion object {
        /** Whatever is at hand first; [FullGeneration] is the good one that replaces it. */
        const val QuickGeneration = 0L
        const val FullGeneration = 1L
    }
}

/**
 * Pictures of remote files for grids and the viewer, through the same loader as the rest of the app: visible
 * tiles first, and nothing for the ones that already scrolled away.
 */
class RemoteTiles(
    private val thumbnails: RemoteThumbnails,
    private val effort: (RemoteMediaRef) -> RemoteThumbnailEffort,
    maxMemoryBytes: Long,
    /** From the complete photo, when it is on the device: for tiles larger than a thumbnail. */
    private val complete: (RemoteMediaRef, Int) -> Bitmap? = { _, _ -> null },
    /** Changes when a server that did not answer does. */
    private val returns: StateFlow<Int> = MutableStateFlow(0),
) : RemoteTimelineTiles {
    private class Facts(val full: Boolean, val width: Int, val height: Int, val durationMillis: Long)

    private val ids = AtomicLong()
    private val keys = ConcurrentHashMap<String, MediaKey>()
    private val refs = ConcurrentHashMap<Long, RemoteMediaRef>()
    private val facts = ConcurrentHashMap<String, Facts>()
    /** Which picture of each file the timeline shows: an odd number is a good one, a higher number a new try. */
    private val generations = ConcurrentHashMap<Long, Long>()
    private val failed: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val mutableChanges = MutableStateFlow(0)

    /** The last tiles that are larger than their picture, with the size they need. */
    private val wide = LinkedHashMap<Long, Int>()

    /** The last tiles that got a small picture or none, with the size they need. */
    private val lacking = LinkedHashMap<Long, Int>()
    private val lackingChanges = MutableStateFlow(0)

    override val changes: StateFlow<Int> = mutableChanges.asStateFlow()

    val loader =
        ThumbnailLoader(
            source =
                ThumbnailSource { request, signal ->
                    val ref = refs[request.mediaKey.mediaStoreId] ?: throw IOException("Unknown photo")
                    signal.throwIfCanceled()
                    val edge = maxOf(request.widthPx, request.heightPx)
                    val large = ref.kind == MediaKind.Image && isWide(edge)
                    if (large && request.generationModified % 2 == 1L) {
                        runCatching { complete(ref, minOf(edge, MaxEdgePx)) }.getOrNull()?.let { return@ThumbnailSource it }
                    }
                    if (large) remember(wide, request.mediaKey.mediaStoreId, edge)
                    val thumbnail =
                        try {
                            thumbnails.obtain(ref, needFull = request.generationModified % 2 == 1L, effort(ref), stillWanted = signal::throwIfCanceled)
                                ?: throw IOException("No thumbnail yet")
                        } catch (error: IOException) {
                            failed += request.mediaKey.mediaStoreId
                            lacks(request)
                            throw error
                        }
                    if (!thumbnail.full) lacks(request)
                    val known = facts.put(ref.key, Facts(thumbnail.full, thumbnail.width, thumbnail.height, thumbnail.durationMillis))
                    if (known == null && ref.kind == MediaKind.Video) mutableChanges.update { it + 1 }
                    if (thumbnail.isEmpty) throw IOException("No picture in this file")
                    decode(thumbnail.image, maxOf(request.widthPx, request.heightPx))
                        ?: throw IOException("Damaged thumbnail")
                },
            maxCacheBytes = maxMemoryBytes,
        )

    /**
     * [chosen] are the numbers of connections for thumbnails in use, general and of each server. That many tiles are
     * read at once; how many of them reach one server is up to its connections.
     */
    fun atOnce(chosen: Collection<Int>) = loader.setThreads(threadsFor(chosen))

    fun media(ref: RemoteMediaRef): RemoteMedia {
        val key =
            keys.computeIfAbsent(ref.key) {
                MediaKey(Volume, ids.incrementAndGet()).also { refs[it.mediaStoreId] = ref }
            }
        val known = facts[ref.key]
        return RemoteMedia(ref, key, known?.width ?: 0, known?.height ?: 0, known?.durationMillis ?: 0)
    }

    override fun ref(key: MediaKey): RemoteMediaRef? = refs[key.mediaStoreId].takeIf { key.volumeName == Volume }

    override fun timeline(ref: RemoteMediaRef, time: Long): TimelineMedia =
        updated(
            TimelineMedia(
                key = media(ref).mediaKey,
                kind = ref.kind,
                generationModified = RemoteMedia.QuickGeneration,
                timelineSortMillis = time,
                width = 0,
                height = 0,
                durationMillis = 0,
                displayName = ref.name,
                sizeBytes = ref.size,
                dateModifiedSeconds = ref.modifiedMillis / 1_000,
            )
        )

    override fun updated(media: TimelineMedia): TimelineMedia {
        val known = ref(media.key)?.let { facts[it.key] }
        val next =
            media.copy(
                generationModified = generations[media.key.mediaStoreId] ?: RemoteMedia.QuickGeneration,
                width = known?.width ?: 0,
                height = known?.height ?: 0,
                durationMillis = known?.durationMillis ?: 0,
                detailsPending = known == null && media.kind == MediaKind.Video,
            )
        return if (next == media) media else next
    }

    private fun lacks(request: ThumbnailRequest) {
        remember(lacking, request.mediaKey.mediaStoreId, maxOf(request.widthPx, request.heightPx))
        lackingChanges.update { it + 1 }
    }

    private fun remember(tiles: LinkedHashMap<Long, Int>, id: Long, edge: Int) {
        synchronized(tiles) {
            tiles.remove(id)
            tiles[id] = edge
            if (tiles.size > MaxLacking) tiles.keys.iterator().run { next(); remove() }
        }
    }

    /** The complete photo is on the device: a large tile of the timeline gets a picture as large as it is. */
    suspend fun arrived(ref: RemoteMediaRef) {
        val id = keys[ref.key]?.mediaStoreId ?: return
        val edge = synchronized(wide) { wide.remove(id) } ?: return
        val now = generations[id] ?: RemoteMedia.QuickGeneration
        val next = if (now % 2 == 1L) now + 2 else now + 1
        if (picture(ThumbnailRequest(MediaKey(Volume, id), next, edge, edge)) == null) return
        generations[id] = next
        mutableChanges.update { it + 1 }
    }

    /** As large as the tile, from the complete photo; null when that is not needed or not here. */
    suspend fun sharp(ref: RemoteMediaRef, edgePx: Int): Bitmap? {
        if (ref.kind != MediaKind.Image || !isWide(edgePx) || !thumbnails.isHere(ref)) return null
        return picture(ThumbnailRequest(media(ref).mediaKey, SharpGeneration, edgePx, edgePx))
    }

    fun isWide(edgePx: Int) = edgePx > EdgePx * 115 / 100

    /**
     * Gives the tiles of the timeline that were last on screen a better picture than the small one inside the
     * photo, or a first one when the connection had failed. Goes on until it is cancelled; each call tries
     * each photo once, and again when a server is back.
     */
    suspend fun improveShown() {
        val tried = HashSet<Long>()
        var back = returns.value
        while (true) {
            if (returns.value != back) {
                back = returns.value
                tried.clear()
            }
            val seen = lackingChanges.value
            val next = synchronized(lacking) { lacking.entries.filter { it.key !in tried }.map { it.key to it.value } }.asReversed()
            if (next.isEmpty()) {
                combine(lackingChanges, returns, ::Pair).first { it != seen to back }
                continue
            }
            for (group in next.chunked(3)) {
                coroutineScope {
                    group.forEach { (id, edge) ->
                        launch {
                            improve(id, edge)
                            if (id !in failed) synchronized(lacking) { lacking.remove(id) }
                        }
                    }
                }
                tried += group.map { it.first }
            }
        }
    }

    private suspend fun improve(id: Long, edgePx: Int) {
        val ref = refs[id] ?: return
        val key = MediaKey(Volume, id)
        val now = generations[id] ?: RemoteMedia.QuickGeneration
        fun request(generation: Long) = ThumbnailRequest(key, generation, edgePx, edgePx)
        if (id !in failed && loader.cached(request(now)) == null) picture(request(now))
        val known = facts[ref.key]
        val next =
            when {
                id in failed -> now + 2
                known == null || known.full || !effort(ref).full -> return
                else -> now + 1
            }
        failed -= id
        if (picture(request(next)) == null) return
        generations[id] = next
        mutableChanges.update { it + 1 }
    }

    fun cached(ref: RemoteMediaRef): Bitmap? {
        val key = media(ref).mediaKey
        return loader.cached(request(key, RemoteMedia.FullGeneration)) ?: loader.cached(request(key, RemoteMedia.QuickGeneration))
    }

    /** Calls [show] with the first picture at hand and again with a better one; false when there is none. */
    suspend fun load(ref: RemoteMediaRef, show: (Bitmap) -> Unit): Boolean {
        val key = media(ref).mediaKey
        val quick = picture(request(key, RemoteMedia.QuickGeneration))
        if (quick != null) show(quick)
        if (facts[ref.key]?.full != false) return quick != null
        picture(request(key, RemoteMedia.FullGeneration))?.let(show)
        return quick != null
    }

    private suspend fun picture(request: ThumbnailRequest): Bitmap? =
        try {
            loader.load(request, ThumbnailLoadPriority.Visible)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

    private fun request(key: MediaKey, generation: Long) = ThumbnailRequest(key, generation, EdgePx, EdgePx)

    companion object {
        /** No larger than what a tile of [edge] needs. */
        fun decode(image: ByteArray, edge: Int): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(image, 0, image.size, options)
            val longest = maxOf(options.outWidth, options.outHeight)
            val sample = generateSequence(1) { it * 2 }.first { longest / (it * 2) < edge }
            return BitmapFactory.decodeByteArray(image, 0, image.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }

        private const val MaxLacking = 48
        private const val MaxEdgePx = 1_440
        /** Odd, as every good one, and never reached by counting tries. */
        private const val SharpGeneration = 1_000_001L
        const val Volume = RemoteVolume
        const val EdgePx = 384
    }
}

/** As many as always, or the largest number that was chosen. */
internal fun threadsFor(chosen: Collection<Int>): Int = maxOf(3, chosen.maxOrNull() ?: 0).coerceAtMost(RemoteAlbumSettings.MostConnections)
