package com.librestatic.lightforge

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.Log
import com.librestatic.lightforge.core.data.GalleryHighlight
import com.librestatic.lightforge.core.data.GalleryHighlightKind
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentSummaryRow
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.TimelineStack
import com.librestatic.lightforge.core.preferences.FolderSelectionTarget
import com.librestatic.lightforge.core.selection.MediaQuery
import com.librestatic.lightforge.core.thumbnail.SavedThumbnails
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoadPriority
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.feature.collections.SavedCollections
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The top of Photos as it was last seen: its first rows, the item counts by day and the cards above them. */
internal data class SavedPhotos(
    val rows: List<TimelineEntry>,
    val days: List<TimelineDayBucket>?,
    val highlights: List<GalleryHighlight>,
    /** "Years ago" cards are only right on the day they were made. */
    val highlightsDay: Long,
)

/**
 * What Photos and Collections showed last, with small copies of the pictures. The next launch opens with it, and
 * the library replaces it once it has been read, so nobody sees the app load. Everything here is a copy of data the
 * library already has: an unreadable or missing file only means that launch starts without it.
 */
internal class LaunchView(
    directory: File,
    scope: CoroutineScope,
    usable: Boolean,
    /** The storage volumes connected now; only asked when something saved is on a card or drive. */
    connectedVolumes: () -> Set<String> = { emptySet() },
) {
    private val photosFile = AtomicFile(File(directory, "launch-photos.bin"))
    private val collectionsFile = AtomicFile(File(directory, "launch-collections.bin"))
    val pictures = LaunchPictures(File(directory, "launch-pictures"), scope, usable)
    /** As of this launch; they do not change while the app runs. */
    val photos: SavedPhotos? = if (usable) read(photosFile, LaunchViewCodec::decodePhotos)?.onConnected(connectedVolumes)?.takeIf { it.rows.isNotEmpty() } else null
    val collections: SavedCollections? = if (usable) read(collectionsFile, LaunchViewCodec::decodeCollections)?.onConnected(connectedVolumes) else null

    /** Draws the saved pictures until the library is open; null without a saved view. */
    val loader: ThumbnailLoader? = if (photos == null && collections == null) null else ThumbnailLoader(
        source = { _, _ -> throw IOException("The library is not open yet") },
        maxCacheBytes = 1,
        threadCount = 1,
        saved = pictures,
    )
    init { Log.i(Tag, "Opening with ${photos?.rows?.size ?: 0} saved rows, collections=${collections != null}, usable=$usable") }

    private val mutex = Mutex()
    private val forgotten = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<MediaKey, Boolean>())
    private var lastPhotos: Pair<SavedPhotos, List<ThumbnailRequest>>? = null
    private var lastCollections: SavedCollections? = null

    /** False until a launch has something to open with. Anything is better than nothing then, so saving is urgent. */
    @Volatile var hasPhotos = photos != null
        private set
    @Volatile var hasCollections = collections != null
        private set

    suspend fun save(photos: SavedPhotos, wanted: List<ThumbnailRequest>, loader: ThumbnailLoader) = withContext(Dispatchers.IO) {
        mutex.withLock {
            @Suppress("NAME_SHADOWING") val photos = photos.without(forgotten)
            @Suppress("NAME_SHADOWING") val wanted = wanted.filterNot { it.mediaKey in forgotten }
            if (lastPhotos == photos to wanted) return@withLock
            // The app can be closed at any point: a first save puts the rows first, a later one keeps the old
            // rows and their pictures until the new pictures are there.
            val rows = LaunchViewCodec.encode(photos)
            if (!hasPhotos && !write(photosFile, rows)) return@withLock
            val kept = pictures.store(LaunchPictures.Photos, wanted, loader)
            if (hasPhotos && !write(photosFile, rows)) return@withLock
            pictures.keepOnly(LaunchPictures.Photos, kept)
            hasPhotos = true
            lastPhotos = photos to wanted
        }
    }

    suspend fun save(collections: SavedCollections, wanted: List<ThumbnailRequest>, loader: ThumbnailLoader) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (lastCollections == collections) return@withLock
            val page = LaunchViewCodec.encode(collections)
            if (!hasCollections && !write(collectionsFile, page)) return@withLock
            val kept = pictures.store(LaunchPictures.Covers, wanted.filterNot { it.mediaKey in forgotten }, loader)
            if (hasCollections && !write(collectionsFile, page)) return@withLock
            pictures.keepOnly(LaunchPictures.Covers, kept)
            hasCollections = true
            lastCollections = collections
        }
    }

    /**
     * Takes [keys] out of what is kept, with their small pictures: they are being removed, as after a move to the
     * private album, and nothing of them may stay behind.
     */
    suspend fun forget(keys: Set<MediaKey>) = withContext(Dispatchers.IO) {
        forgotten += keys
        mutex.withLock {
            pictures.drop(keys)
            val kept = read(photosFile, LaunchViewCodec::decodePhotos)
            if (kept != null && kept != kept.without(keys)) write(photosFile, LaunchViewCodec.encode(kept.without(keys)))
            // The page of Collections is made again at the next visit; its covers name photos too.
            collectionsFile.delete()
            lastPhotos = null
            lastCollections = null
        }
    }

    fun allow(keys: Set<MediaKey>) { forgotten.removeAll(keys) }

    private fun SavedPhotos.without(keys: Set<MediaKey>) = copy(
        rows = rows.filterNot { it is TimelineEntry.Media && it.value.key in keys },
        highlights = highlights.filterNot { it.cover.key in keys },
    )

    private fun <T> read(file: AtomicFile, decode: (ByteArray) -> T?): T? =
        if (!file.baseFile.exists()) null
        else runCatching { decode(file.readFully()) }.onFailure { Log.w(Tag, "Ignoring ${file.baseFile.name}", it) }.getOrNull()

    private fun write(file: AtomicFile, bytes: ByteArray): Boolean {
        val output = runCatching { file.startWrite() }.getOrNull() ?: return false
        return try {
            output.write(bytes)
            file.finishWrite(output)
            true
        } catch (failure: IOException) {
            file.failWrite(output)
            Log.w(Tag, "Could not save ${file.baseFile.name}", failure)
            false
        }
    }

    private companion object { const val Tag = "LaunchView" }
}

/** Small copies of the pictures on the first screen, decoded together as soon as the app starts. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class LaunchPictures(private val directory: File, scope: CoroutineScope, usable: Boolean) : SavedThumbnails {
    @Volatile private var decoding: Map<MediaKey, Deferred<Bitmap?>> = run {
        val decoders = Dispatchers.IO.limitedParallelism(DecoderCount)
        val files = if (usable) directory.listFiles().orEmpty().mapNotNull(::pictureOf) else emptyList()
        // Photos opens first, so its pictures go first.
        files.sortedBy { it.owner != Photos }.groupBy { it.key }.mapValues { (_, copies) ->
            val file = copies.maxBy { it.width }.file
            scope.async(decoders) { runCatching { BitmapFactory.decodeFile(file.path, DecodeOptions()) }.getOrNull() }
        }
    }

    val ready: Boolean get() = decoding.values.all { it.isCompleted }

    override fun get(key: MediaKey): Bitmap? = decoding[key]?.takeIf { it.isCompleted && !it.isCancelled }?.getCompleted()
    override suspend fun await(key: MediaKey): Bitmap? = decoding[key]?.await()

    /** The library draws by itself now; tiles on screen keep the pictures they already show. */
    fun release() { decoding = emptyMap() }

    /** Copies the [wanted] pictures of [owner] and returns their files. Pictures already there are not written again. */
    suspend fun store(owner: Char, wanted: List<ThumbnailRequest>, loader: ThumbnailLoader): Set<File> = coroutineScope {
        directory.mkdirs()
        val stale = System.currentTimeMillis() - RenewMillis
        val present = directory.listFiles().orEmpty().mapNotNull(::pictureOf).filter { it.owner == owner }
        val writers = Semaphore(WriterCount)
        wanted.distinctBy { it.mediaKey }.map { request ->
            async {
                writers.withPermit {
                    val same = present.firstOrNull {
                        it.key == request.mediaKey && it.generation == request.generationModified &&
                            it.width in request.widthPx * 3 / 4..request.widthPx * 2 && it.file.lastModified() > stale
                    }
                    if (same != null) return@withPermit same.file
                    val bitmap = try { loader.load(request, ThumbnailLoadPriority.Prefetch) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { return@withPermit null }
                    write(File(directory, nameOf(owner, request)), bitmap)
                }
            }
        }.awaitAll().filterNotNullTo(HashSet())
    }

    /** Removes every saved picture of [keys]. */
    fun drop(keys: Set<MediaKey>) {
        decoding = decoding - keys
        for (file in directory.listFiles().orEmpty()) {
            if (pictureOf(file)?.key in keys) file.delete()
        }
    }

    /** Removes the pictures of [owner] that are not in [kept], and what an interrupted save left. */
    fun keepOnly(owner: Char, kept: Set<File>) {
        for (file in directory.listFiles().orEmpty()) {
            if (file.name.endsWith(PendingSuffix) || file !in kept && pictureOf(file)?.owner == owner) file.delete()
        }
    }

    private fun write(file: File, bitmap: Bitmap): File? {
        val pending = File(directory, file.name + PendingSuffix)
        return try {
            val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val written = pending.outputStream().use { bitmap.compress(format, Quality, it) }
            if (written && pending.renameTo(file)) file else { pending.delete(); null }
        } catch (_: IOException) {
            pending.delete()
            null
        } catch (_: IllegalStateException) {
            // Recycled meanwhile.
            pending.delete()
            null
        }
    }

    internal class Picture(val file: File, val owner: Char, val key: MediaKey, val generation: Long, val width: Int)

    companion object {
        const val Photos = 'p'
        const val Covers = 'c'
        private const val PendingSuffix = ".pending"
        private const val DecoderCount = 4
        private const val WriterCount = 4
        private const val Quality = 88
        /** Covers carry no version, so a picture edited in place is picked up after this long. */
        private const val RenewMillis = 3L * 24 * 60 * 60 * 1000

        // Hardware bitmaps are on the GPU already when the first frame is drawn.
        private fun DecodeOptions() = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE }

        internal fun nameOf(owner: Char, request: ThumbnailRequest): String =
            "$owner-${request.generationModified}-${request.widthPx}-${request.mediaKey.mediaStoreId}-${request.mediaKey.volumeName}"

        internal fun pictureOf(file: File): Picture? {
            if (file.name.endsWith(PendingSuffix)) return null
            val parts = file.name.split('-', limit = 5)
            if (parts.size != 5 || parts[0].length != 1) return null
            return Picture(
                file, parts[0][0], MediaKey(parts[4], parts[3].toLongOrNull() ?: return null),
                parts[1].toLongOrNull() ?: return null, parts[2].toIntOrNull() ?: return null,
            )
        }
    }
}

/** Binary form of the saved views. Bump [Version] when a layout changes: older files are then ignored. */
internal object LaunchViewCodec {
    private const val Version = 1

    fun encode(value: SavedPhotos): ByteArray = bytes {
        list(value.rows) { row ->
            writeBoolean(row is TimelineEntry.DayHeader)
            when (row) {
                is TimelineEntry.DayHeader -> { writeLong(row.epochDay); writeByte(row.granularity.ordinal) }
                is TimelineEntry.Media -> media(row.value)
            }
        }
        writeBoolean(value.days != null)
        value.days?.let { days -> list(days) { writeLong(it.epochDay); writeInt(it.count) } }
        writeLong(value.highlightsDay)
        list(value.highlights) { highlight ->
            text(highlight.id)
            writeByte(highlight.kind.ordinal)
            writeInt(highlight.yearsAgo ?: -1)
            media(highlight.cover)
            writeLong(highlight.query.fromTimelineMillisInclusive ?: Long.MIN_VALUE)
            writeLong(highlight.query.toTimelineMillisExclusive ?: Long.MIN_VALUE)
            list(highlight.query.folderRules.keys.filterIsInstance<FolderSelectionTarget.Bucket>()) { text(it.volumeName); writeLong(it.bucketId) }
        }
    }

    /** Null for another version; throws on a damaged file. */
    fun decodePhotos(bytes: ByteArray): SavedPhotos? = read(bytes) {
        val rows = list {
            if (readBoolean()) TimelineEntry.DayHeader(readLong(), TimelineGrouping.entries[readByte().toInt()])
            else TimelineEntry.Media(media())
        }
        val days = if (readBoolean()) list { TimelineDayBucket(readLong(), readInt()) } else null
        val day = readLong()
        SavedPhotos(rows, days, list { highlight() }, day)
    }

    fun encode(value: FolderView): ByteArray = bytes {
        list(value.rows) { media(it) }
        list(value.days) { writeLong(it.epochDay); writeInt(it.count) }
    }

    fun decodeFolder(bytes: ByteArray): FolderView? = read(bytes) {
        FolderView(list { media() }, list { TimelineDayBucket(readLong(), readInt()) })
    }

    fun encode(value: SavedCollections): ByteArray = bytes {
        list(value.folders) { folder ->
            writeLong(folder.id); writeLong(folder.parentId ?: -1); text(folder.name)
            writeInt(folder.albumCount); writeInt(folder.childFolderCount)
            list(folder.covers) { key(it) }
        }
        list(value.virtualAlbums) { album(it) }
        list(value.physicalAlbums) { album(it) }
        list(value.moments) { row ->
            val moment = row.moment
            text(moment.momentId); text(moment.origin); text(moment.state); text(moment.algorithmVersion)
            writeLong(moment.startMillis); writeLong(moment.endMillis)
            text(moment.title); text(moment.titleMode); writeBoolean(moment.isUserEdited)
            writeLong(moment.createdAtMillis); writeLong(moment.updatedAtMillis); writeBoolean(moment.includeSpecialMedia)
            writeLong(row.memberCount); text(row.coverVolumeName); writeLong(row.coverMediaStoreId ?: -1)
        }
        writeLong(value.dogCount); key(value.dogCover)
        writeLong(value.catCount); key(value.catCover)
        writeLong(value.peopleCount); key(value.peopleCover)
        writeLong(value.documentCount); writeLong(value.archiveCount); writeLong(value.trashCount); writeLong(value.qrPhotos)
    }

    fun decodeCollections(bytes: ByteArray): SavedCollections? = read(bytes) {
        SavedCollections(
            folders = list {
                AlbumFolder(readLong(), readLong().takeIf { it >= 0 }, requireText(), readInt(), readInt(), list { requireNotNull(key()) })
            },
            virtualAlbums = list { album() },
            physicalAlbums = list { album() },
            moments = list {
                MomentSummaryRow(
                    MomentEntity(
                        requireText(), requireText(), requireText(), requireText(), readLong(), readLong(),
                        text(), requireText(), readBoolean(), readLong(), readLong(), readBoolean(),
                    ),
                    readLong(), text(), readLong().takeIf { it >= 0 },
                )
            },
            dogCount = readLong(), dogCover = key(),
            catCount = readLong(), catCover = key(),
            peopleCount = readLong(), peopleCover = key(),
            documentCount = readLong(), archiveCount = readLong(), trashCount = readLong(), qrPhotos = readLong(),
        )
    }

    private fun bytes(content: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use { it.writeInt(Version); it.content() }
    }.toByteArray()

    private fun <T> read(bytes: ByteArray, content: DataInputStream.() -> T): T? =
        DataInputStream(ByteArrayInputStream(bytes)).use { if (it.readInt() != Version) null else it.content() }

    private fun <T> DataOutputStream.list(items: List<T>, write: (T) -> Unit) { writeInt(items.size); items.forEach(write) }
    private fun <T> DataInputStream.list(read: () -> T): List<T> {
        val size = readInt()
        require(size in 0..100_000) { "Unexpected size" }
        return List(size) { read() }
    }

    private fun DataOutputStream.text(value: String?) { writeBoolean(value != null); value?.let(::writeUTF) }
    private fun DataInputStream.text(): String? = if (readBoolean()) readUTF() else null
    private fun DataInputStream.requireText(): String = requireNotNull(text())

    private fun DataOutputStream.key(value: MediaKey?) { text(value?.volumeName); value?.let { writeLong(it.mediaStoreId) } }
    private fun DataInputStream.key(): MediaKey? = text()?.let { MediaKey(it, readLong()) }

    private fun DataOutputStream.media(value: TimelineMedia) {
        key(value.key); writeByte(value.kind.ordinal)
        writeLong(value.generationModified); writeLong(value.timelineSortMillis)
        writeInt(value.width); writeInt(value.height); writeLong(value.durationMillis)
        writeLong(value.dateExpiresMillis ?: -1)
        writeBoolean(value.isFavorite); writeBoolean(value.detailsPending)
        text(value.displayName); writeLong(value.sizeBytes); writeLong(value.dateModifiedSeconds)
        text(value.stack?.id); value.stack?.let { text(it.revision); writeInt(it.count) }
    }

    private fun DataInputStream.media() = TimelineMedia(
        key = requireNotNull(key()), kind = MediaKind.entries[readByte().toInt()],
        generationModified = readLong(), timelineSortMillis = readLong(),
        width = readInt(), height = readInt(), durationMillis = readLong(),
        dateExpiresMillis = readLong().takeIf { it >= 0 },
        isFavorite = readBoolean(), detailsPending = readBoolean(),
        displayName = text(), sizeBytes = readLong(), dateModifiedSeconds = readLong(),
        stack = text()?.let { TimelineStack(it, requireText(), readInt()) },
    )

    private fun DataOutputStream.album(value: AlbumSummary) {
        when (val key = value.key) {
            is AlbumKey.Physical -> { writeBoolean(true); text(key.volumeName); writeLong(key.bucketId) }
            is AlbumKey.Virtual -> { writeBoolean(false); writeLong(key.albumId) }
        }
        text(value.name); writeLong(value.itemCount)
        writeBoolean(value.latestSortMillis != null); value.latestSortMillis?.let(::writeLong)
        key(value.cover); writeByte(value.availability.ordinal); text(value.parentPath)
    }

    private fun DataInputStream.album() = AlbumSummary(
        key = if (readBoolean()) AlbumKey.Physical(requireText(), readLong()) else AlbumKey.Virtual(readLong()),
        name = text(), itemCount = readLong(),
        latestSortMillis = if (readBoolean()) readLong() else null,
        cover = key(), availability = AlbumAvailability.entries[readByte().toInt()], parentPath = text(),
    )

    private fun DataInputStream.highlight(): GalleryHighlight {
        val id = requireText()
        val kind = GalleryHighlightKind.entries[readByte().toInt()]
        val years = readInt().takeIf { it >= 0 }
        val cover = media()
        val from = readLong().takeIf { it != Long.MIN_VALUE }
        val to = readLong().takeIf { it != Long.MIN_VALUE }
        val folders = list { FolderSelectionTarget.Bucket(requireText(), readLong()) }
        return GalleryHighlight(
            id = id, kind = kind, cover = cover, yearsAgo = years,
            query = MediaQuery(
                fromTimelineMillisInclusive = from,
                toTimelineMillisExclusive = to,
                grouping = MediaQuery.Grouping.None,
                folderMode = if (folders.isEmpty()) MediaQuery.FolderMode.AllExceptExcluded else MediaQuery.FolderMode.OnlyIncluded,
                folderRules = folders.associateWith { true },
            ),
        )
    }
}

/**
 * This flow with [saved] in front, and [saved] is certain to be seen: the flow only starts once someone collects.
 * A plain stateIn is not enough. When the library opens before the first frame, its list, still empty, replaces the
 * saved one before anybody has read it.
 */
internal fun <T> Flow<T>.startingWith(saved: T, scope: CoroutineScope): StateFlow<T> {
    val shown = MutableStateFlow(saved)
    scope.launch {
        shown.subscriptionCount.first { it > 0 }
        collect { shown.value = it }
    }
    return shown
}

/** The saved cards that still make sense on [today]. */
internal fun SavedPhotos.highlightsOn(today: Long = LocalDate.now().toEpochDay()): List<GalleryHighlight> =
    if (highlightsDay == today) highlights else highlights.filter { it.kind == GalleryHighlightKind.Selfies }

internal fun SavedPhotos.index(): TimelineIndex? =
    days?.let { days -> TimelineIndex(days, ascending = days.size > 1 && days.first().epochDay < days.last().epochDay) }
