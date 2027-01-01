package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.runtime.Immutable
import com.librestatic.lightforge.core.model.MediaEndings
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.NaturalOrder
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/** A folder of a server that the user added to Collections. The photos stay on the server. */
data class RemoteAlbum(
    val id: String = UUID.randomUUID().toString(),
    val connectionId: String,
    val path: RemotePath,
    val name: String,
    /** Folders inside it that the person left out: they are neither listed nor read. See [RemoteFolderSelection]. */
    val excluded: Set<RemotePath> = emptySet(),
    /** How its folders and files were last ordered, and the folders of "All folders". */
    val sort: RemoteMediaSort = RemoteMediaSort.Newest,
    val foldersSort: RemoteMediaSort = RemoteMediaSort.Name,
    /** How it was last seen. */
    val mode: RemoteAlbumMode = RemoteAlbumMode.Folders,
    /** Whether its photos are also in Photos; null follows [RemoteAlbumsData.inPhotos]. */
    val inPhotos: Boolean? = null,
    /** The dates its photos are divided by; null follows [RemoteAlbumsData.libraryView]. */
    val grouping: PhotosGrouping? = null,
)

enum class RemoteNetwork { Wifi, Mobile, Roaming }

/** Whether something may use each kind of network. */
data class RemoteNetworkUse(
    val wifi: Boolean,
    val mobile: Boolean,
    /** Up to version 251 it was not told apart from mobile data. */
    val roaming: Boolean = mobile,
) {
    fun allowed(network: RemoteNetwork?): Boolean =
        when (network) {
            RemoteNetwork.Wifi -> wifi
            RemoteNetwork.Mobile -> mobile
            RemoteNetwork.Roaming -> roaming
            null -> false
        }

    fun with(network: RemoteNetwork, on: Boolean) =
        when (network) {
            RemoteNetwork.Wifi -> copy(wifi = on)
            RemoteNetwork.Mobile -> copy(mobile = on)
            RemoteNetwork.Roaming -> copy(roaming = on)
        }
}

/** What is downloaded by itself on one kind of network. */
data class RemoteAutoLoad(
    /** Complete photos while they are on screen or near. */
    val photos: Boolean,
    /** Complete photos under [SmallPhotoBytes] of the open folder, or of the whole album in "All files". */
    val small: Boolean,
    /** The first seconds of the videos on screen. */
    val videos: Boolean,
    /** Nothing larger comes by itself. */
    val maxMb: Int,
) {
    val maxBytes: Long
        get() = maxMb * 1024L * 1024

    fun loads(ref: RemoteMediaRef): Boolean =
        isPhoto(ref) && ref.size > 0 && (photos && ref.size <= maxBytes || isSmall(ref))

    fun isSmall(ref: RemoteMediaRef): Boolean = small && isPhoto(ref) && ref.size in 1 until SmallPhotoBytes

    private fun isPhoto(ref: RemoteMediaRef) = ref.kind == MediaKind.Image && !ref.isAudio

    companion object {
        val Off = RemoteAutoLoad(photos = false, small = false, videos = false, maxMb = 5)
        val SizesMb = listOf(1, 2, 5, 10, 25, 50, 100, 250)
    }
}

data class RemoteAutoLoads(
    val wifi: RemoteAutoLoad = RemoteAutoLoad(photos = true, small = true, videos = true, maxMb = 50),
    val mobile: RemoteAutoLoad = RemoteAutoLoad(photos = true, small = true, videos = false, maxMb = 5),
    val roaming: RemoteAutoLoad = RemoteAutoLoad.Off,
) {
    operator fun get(network: RemoteNetwork) =
        when (network) {
            RemoteNetwork.Wifi -> wifi
            RemoteNetwork.Mobile -> mobile
            RemoteNetwork.Roaming -> roaming
        }

    fun with(network: RemoteNetwork, load: RemoteAutoLoad) =
        when (network) {
            RemoteNetwork.Wifi -> copy(wifi = load)
            RemoteNetwork.Mobile -> copy(mobile = load)
            RemoteNetwork.Roaming -> copy(roaming = load)
        }

    companion object {
        /**
         * For settings saved before these existed: where the person did not let full files be opened, they do not
         * come by themselves either.
         */
        fun after(openPhotos: RemoteNetworkUse, playVideos: RemoteNetworkUse) =
            RemoteNetwork.entries.fold(RemoteAutoLoads()) { all, network ->
                val opens = openPhotos.allowed(network)
                val load = all[network]
                all.with(
                    network,
                    load.copy(
                        photos = load.photos && opens, small = load.small && opens,
                        videos = load.videos && playVideos.allowed(network),
                    ),
                )
            }
    }
}

data class RemoteAlbumSettings(
    /** How many folder levels get their thumbnails ahead of time; 1 is only the open folder, [NoLevelLimit] all of them. */
    val levels: Int = DefaultLevels,
    val openPhotos: RemoteNetworkUse = RemoteNetworkUse(wifi = true, mobile = true),
    val playVideos: RemoteNetworkUse = RemoteNetworkUse(wifi = true, mobile = true),
    val loadAhead: RemoteNetworkUse = RemoteNetworkUse(wifi = true, mobile = false),
    val autoLoad: RemoteAutoLoads = RemoteAutoLoads(),
    /** Rename, move and delete on the server. Off until the user turns it on after reading the warning. */
    val allowChanges: Boolean = false,
    /** Whether the first bytes of a file say what it is, instead of the end of its name. */
    val readTypes: Boolean = true,
    /** Whether folders the server hides, by a dot in their name or by a mark, are shown as any other. */
    val showHidden: Boolean = false,
    /** Whether files that turned out to be no photo or video stay in the folder instead of leaving it. */
    val keepOtherFiles: Boolean = false,
    /** Whether folders with nothing to show, in them or below, are left out once all of that was read. */
    val hideEmptyFolders: Boolean = true,
    /** The most connections open at once to a server for thumbnails, or [AutomaticConnections]. */
    val connections: Int = AutomaticConnections,
) {
    init {
        require(levels in LevelChoices)
        require(connections in ConnectionChoices)
    }

    fun mayOpen(kind: MediaKind, network: RemoteNetwork?): Boolean =
        (if (kind == MediaKind.Video) playVideos else openPhotos).allowed(network)

    /** What comes by itself now: never what the person could not open there either. */
    fun autoLoad(network: RemoteNetwork?): RemoteAutoLoad {
        val load = autoLoad[network ?: return RemoteAutoLoad.Off]
        val opens = openPhotos.allowed(network)
        return load.copy(photos = load.photos && opens, small = load.small && opens, videos = load.videos && playVideos.allowed(network))
    }

    /** What a thumbnail may cost: never a whole file where opening them is off, nor a large one where data is limited. */
    fun thumbnailEffort(ref: RemoteMediaRef, network: RemoteNetwork?): RemoteThumbnailEffort {
        if (network == null) return RemoteThumbnailEffort.None
        val load = autoLoad(network)
        // Only the index and one picture are read from both: the cover of a song is inside it.
        val played = ref.kind == MediaKind.Video || ref.isAudio
        val whole =
            mayOpen(if (played) MediaKind.Video else ref.kind, network) &&
                when {
                    network == RemoteNetwork.Wifi -> true
                    played -> network == RemoteNetwork.Mobile || load.videos
                    network == RemoteNetwork.Mobile -> ref.size <= load.maxBytes
                    else -> load.loads(ref)
                }
        return RemoteThumbnailEffort(embedded = true, full = whole)
    }

    companion object {
        const val AutomaticConnections = 0
        const val MostConnections = 8
        val ConnectionChoices = AutomaticConnections..MostConnections
        const val DefaultLevels = 2
        const val NoLevelLimit = 0
        val LevelChoices = listOf(1, 2, 3, 4, 5, NoLevelLimit)
    }
}

/** What one server does differently; null follows the general settings. */
data class RemoteServerOverrides(
    val levels: Int? = null,
    val openPhotos: RemoteNetworkUse? = null,
    val playVideos: RemoteNetworkUse? = null,
    val loadAhead: RemoteNetworkUse? = null,
    val autoLoad: RemoteAutoLoads? = null,
    val allowChanges: Boolean? = null,
    val readTypes: Boolean? = null,
    val showHidden: Boolean? = null,
    val keepOtherFiles: Boolean? = null,
    val hideEmptyFolders: Boolean? = null,
    val connections: Int? = null,
) {
    val isEmpty: Boolean
        get() = this == RemoteServerOverrides()

    fun applyTo(general: RemoteAlbumSettings) =
        RemoteAlbumSettings(
            levels = levels ?: general.levels,
            openPhotos = openPhotos ?: general.openPhotos,
            playVideos = playVideos ?: general.playVideos,
            loadAhead = loadAhead ?: general.loadAhead,
            autoLoad = autoLoad ?: general.autoLoad,
            allowChanges = allowChanges ?: general.allowChanges,
            readTypes = readTypes ?: general.readTypes,
            showHidden = showHidden ?: general.showHidden,
            keepOtherFiles = keepOtherFiles ?: general.keepOtherFiles,
            hideEmptyFolders = hideEmptyFolders ?: general.hideEmptyFolders,
            connections = connections ?: general.connections,
        )
}

/** How much room the list of folders takes beside the photos, where the screen is wide enough for it. */
enum class RemoteFolderList { Full, Compact, Hidden }

/**
 * How the folders of an album are gone through. They are the first tiles of the grid of photos, or with [separate]
 * a block of their own above it.
 */
data class RemoteFolderView(
    val list: RemoteFolderList = RemoteFolderList.Full,
    val separate: Boolean = false,
    /** The choice of list or grid made last, for the places that have none of their own. */
    val last: RemoteListChoice = RemoteListChoice(),
    /** By place, so that each one stays as it was left. */
    val places: Map<String, RemoteListChoice> = emptyMap(),
) {
    fun choiceAt(place: String): RemoteListChoice = places[place] ?: last

    fun choose(place: String, choice: RemoteListChoice): RemoteFolderView {
        // The oldest choices go first.
        val kept = (places - place).entries.toList().takeLast(MaxListPlaces - 1).associate { it.key to it.value }
        return copy(last = choice, places = kept + (place to choice))
    }
}

/** Whether the folders and the files of a place are a list instead of a grid. */
data class RemoteListChoice(val folders: Boolean = false, val files: Boolean = false)

private const val MaxListPlaces = 200

data class RemoteAlbumsData(
    val albums: List<RemoteAlbum> = emptyList(),
    val settings: RemoteAlbumSettings = RemoteAlbumSettings(),
    val overrides: Map<String, RemoteServerOverrides> = emptyMap(),
    /** For everything that is kept on the device, or [NoLimitMb]. */
    val cacheLimitMb: Int = DefaultCacheLimitMb,
    /** How "All files" was last ordered; its filters start over each time. */
    val libraryView: RemoteLibraryView = RemoteLibraryView(),
    val folderView: RemoteFolderView = RemoteFolderView(),
    /** Whether the photos of the albums are also in Photos. An album can say otherwise. */
    val inPhotos: Boolean = true,
    /** Whether fewer thumbnails are made at once while the phone is hot, and while it saves battery. */
    val slowWhenHot: Boolean = true,
    val slowWhenSaving: Boolean = true,
    /** FTP servers from when backups could not use them. They move to the store of all servers at the next start. */
    val ownConnections: List<RemoteProfile> = emptyList(),
) {
    fun isInPhotos(album: RemoteAlbum): Boolean = album.inPhotos ?: inPhotos

    fun settingsFor(connectionId: String): RemoteAlbumSettings =
        overrides[connectionId]?.applyTo(settings) ?: settings

    /** Null for no limit. */
    val cacheLimitBytes: Long?
        get() = if (cacheLimitMb == NoLimitMb) null else cacheLimitMb * 1024L * 1024

    /** Whether [path] is in an album and not in a folder that was left out of it. The nearest of both decides. */
    fun shows(connectionId: String, path: RemotePath): Boolean {
        fun Iterable<RemotePath>.nearest() = filter { it.contains(path) }.maxOfOrNull { it.segments.size } ?: -1
        return albums.filter { it.connectionId == connectionId }.map { it.path }.nearest() > leftOut(connectionId).nearest()
    }

    /** With [more] too, except the folders that are already an album. */
    fun withAlbums(more: List<RemoteAlbum>): RemoteAlbumsData {
        val known = albums.map { it.connectionId to it.path }.toSet()
        return copy(albums = albums + more.filter { (it.connectionId to it.path) !in known })
    }

    /** What the albums of a server leave out. A folder that is here is in no listing of that server. */
    fun leftOut(connectionId: String): Set<RemotePath> =
        albums.filter { it.connectionId == connectionId }.flatMapTo(HashSet()) { it.excluded }

    /**
     * With exactly these [albums] for one server. Without any, how that server is seen stays for when one is added
     * again; only the permission to change its files has to be given anew.
     */
    fun withAlbumsOf(connectionId: String, albums: List<RemoteAlbum>): RemoteAlbumsData {
        val kept = albums.associateBy { it.id }
        val before = this.albums.mapNotNullTo(HashSet()) { if (it.connectionId == connectionId) it.id else null }
        return copy(
            albums =
                this.albums.mapNotNull { if (it.connectionId == connectionId) kept[it.id] else it } +
                    albums.filter { it.id !in before },
        )
            .let { if (albums.isEmpty()) it.withOverrides(connectionId) { set -> set.copy(allowChanges = null) } else it }
    }

    fun withOverrides(connectionId: String, change: (RemoteServerOverrides) -> RemoteServerOverrides): RemoteAlbumsData {
        val next = change(overrides[connectionId] ?: RemoteServerOverrides())
        return copy(overrides = if (next.isEmpty) overrides - connectionId else overrides + (connectionId to next))
    }

    /** The server left the app. */
    fun withoutServer(connectionId: String): RemoteAlbumsData =
        withAlbumsOf(connectionId, emptyList()).let { it.copy(overrides = it.overrides - connectionId) }

    /** One value for each server, shown and changed in all places. It follows the general one while both say the same. */
    fun showingHidden(connectionId: String, show: Boolean): RemoteAlbumsData =
        withOverrides(connectionId) { it.copy(showHidden = show.takeIf { show != settings.showHidden }) }

    /** What it left out stays so in the album around it, if there is one: taking an album away never shows more. */
    fun withoutAlbum(id: String): RemoteAlbumsData {
        val connectionId = albums.firstOrNull { it.id == id }?.connectionId ?: return this
        val (gone, kept) = albums.filter { it.connectionId == connectionId }.partition { it.id == id }
        return withAlbumsOf(connectionId, kept.leavingOut(kept.flatMap { it.excluded } + gone.flatMap { it.excluded }))
    }

    /** After the folder [from] became [to] on the server. */
    fun withFolderRenamed(connectionId: String, from: RemotePath, to: RemotePath): RemoteAlbumsData {
        fun RemotePath.now() = if (from.contains(this)) RemotePath(to.segments + segments.drop(from.segments.size)) else this
        return copy(
            albums =
                albums.map {
                    if (it.connectionId != connectionId) it
                    else it.copy(path = it.path.now(), excluded = it.excluded.mapTo(LinkedHashSet()) { path -> path.now() })
                }
        )
    }

    companion object {
        const val DefaultCacheLimitMb = 2_000
        const val NoLimitMb = 0
        val CacheLimitsMb = listOf(100, 250, 500, 1_000, 2_000, 5_000, 10_000, 15_000, 20_000, 25_000, NoLimitMb)
    }
}

/**
 * One version of a photo or video on a server. A file that changes size or date is a different ref, so
 * nothing saved for the old one is shown for the new one.
 *
 * [Immutable] is load-bearing: without it a composable compares refs by instance in `remember(ref)` and by value
 * in `LaunchedEffect(ref)`, so reading a folder again replaced what a tile remembers and left its load writing
 * into the old one.
 */
@Immutable
data class RemoteMediaRef(
    val connectionId: String,
    val path: RemotePath,
    val size: Long,
    val modifiedMillis: Long,
    val kind: MediaKind,
    /** From the contents of the file once they were looked at, otherwise from its name. */
    val mimeType: String = RemoteMediaTypes.mimeType(path.name),
) {
    val name: String
        get() = path.name

    /**
     * Names files and addresses without revealing where the file is on the server. A file whose name is wrong
     * gets another key when its real type is known, so nothing made with the wrong one is used again.
     */
    val key: String by lazy {
        val parts = listOf(connectionId, path.toString(), size.toString(), modifiedMillis.toString())
        val corrected = listOfNotNull(mimeType.takeIf { it != RemoteMediaTypes.mimeType(name) })
        remoteKey(*(parts + corrected).toTypedArray())
    }
}

/**
 * What a folder shows: its subfolders and its photos and videos, newest first. Links are in none of the other
 * lists, so nothing reads through one: see [RemoteFolders.follow].
 */
data class RemoteFolder(
    val folders: List<RemoteItem>,
    val media: List<RemoteMediaRef>,
    val truncated: Boolean,
    val readAtMillis: Long,
    /** Files known only by their name, first the ones whose name does not look like a photo or video. */
    val unchecked: List<RemoteItem> = emptyList(),
    val mark: RemoteFolderMark = RemoteFolderMark(0, 0, false),
    val links: List<RemoteItem> = emptyList(),
    /** Files that are neither photo nor video, as far as is known. The ones of [unchecked] are not here. */
    val others: List<RemoteItem> = emptyList(),
    /** The audio files, by name. They are in [others] too, or in [unchecked] while only their name is known. */
    val sounds: List<RemoteMediaRef> = emptyList(),
) {
    /**
     * The places of the files that are not a photo or a video, or that may turn out to be one. With [looking] each
     * file whose name says nothing has its place from the start; once they were looked at, only [keep] leaves the
     * ones that are something else.
     */
    fun places(connectionId: String, path: RemotePath, looking: Boolean, keep: Boolean): List<RemoteMediaRef> =
        ((if (looking || keep) unchecked.filter { RemoteMediaTypes.known(it.name) == null && RemoteAudioTypes.known(it.name) == null } else emptyList()) + if (keep) others else emptyList())
            .map { RemoteMediaRef(connectionId, path.child(it.name), it.size, it.modifiedMillis, MediaKind.Image, RemoteMediaTypes.Unknown) }
}

/** Whether it is known to be a photo or a video, and so can be opened and selected. */
val RemoteMediaRef.isMedia: Boolean
    get() = mimeType != RemoteMediaTypes.Unknown

/** One folder to choose from. */
data class RemoteFolderChoice(val name: String, val hidden: Boolean = false)

/** The folders inside another one, hidden ones too, and whether this server shows those from the start. */
data class RemoteFolderChoices(val folders: List<RemoteFolderChoice>, val showHidden: Boolean = false)

internal fun RemoteFolder.choices(withLinks: Boolean): List<RemoteFolderChoice> {
    // What a link leads to is not known until it is opened; the ones named as a photo are not folders.
    val linked = if (withLinks) links.filter { RemoteMediaTypes.known(it.name) == null } else emptyList()
    return (folders + linked).map { RemoteFolderChoice(it.name, it.isHidden) }.sortedWith(compareBy(NaturalNames) { it.name })
}

/** Tells whether two folders are the same one, seen twice through a link. */
data class RemoteFolderMark(val hash: Long, val entries: Int, val dated: Boolean) {
    /** Whether the folder at [path] is one of those above it again, by the [marks] of what was read. */
    fun repeatsAbove(path: RemotePath, marks: Map<RemotePath, RemoteFolderMark>): Boolean {
        if (entries == 0) return false
        val above = (0 until path.segments.size).count { marks[RemotePath(path.segments.take(it))] == this }
        // Two folders with one thing inside can look the same by chance.
        return above >= if (entries >= 3 && dated) 1 else 3
    }
}

internal fun remoteKey(vararg parts: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    parts.forEach {
        digest.update(it.toByteArray())
        digest.update(0)
    }
    // Large folders need tens of thousands of these at once, and a formatter is slow.
    val bytes = digest.digest()
    return buildString(32) {
        for (index in 0 until 16) {
            append(Character.forDigit(bytes[index].toInt() shr 4 and 15, 16))
            append(Character.forDigit(bytes[index].toInt() and 15, 16))
        }
    }
}

object RemoteMediaTypes {
    /** Not a photo nor a video as far as is known. */
    const val Unknown = "application/octet-stream"


    fun kind(name: String): MediaKind? =
        when {
            MediaEndings.image(name) != null -> MediaKind.Image
            MediaEndings.video(name) != null -> MediaKind.Video
            else -> null
        }

    fun mimeType(name: String): String = known(name) ?: Unknown

    /** Null when the name does not end like a photo or a video. */
    fun known(name: String): String? = MediaEndings.media(name)

    fun kindOf(mimeType: String): MediaKind = if (mimeType.startsWith("video/")) MediaKind.Video else MediaKind.Image

    /** Formats straight from the sensor of a camera. */
    fun isRaw(mimeType: String): Boolean = MediaEndings.isRaw(mimeType)

    fun isAnimated(mimeType: String): Boolean = mimeType == "image/gif" || mimeType == AnimatedWebp

    const val AnimatedWebp = MediaEndings.AnimatedWebp
}

/** The type other apps understand. */
val RemoteMediaRef.publicMimeType: String
    get() = mimeType.substringBefore(';')

/** Folders that servers create for themselves; opening them only shows copies and deleted files. */
private val ServerFolders =
    setOf("@eadir", "#recycle", "#snapshot", "@recycle", "\$recycle.bin", "system volume information", "lost+found")

internal val RemoteItem.isHidden: Boolean
    get() = hidden || name.startsWith('.')

/**
 * With [showHidden], hidden folders are as any other, and so are the photos the server marks. A file whose name
 * starts with a dot never is: it is what another device keeps beside a photo, or an upload that did not finish.
 */
private fun isShown(item: RemoteItem, showHidden: Boolean): Boolean {
    if (item.name.lowercase(Locale.ROOT) in ServerFolders) return false
    val folder = item.directory || item.link && RemoteMediaTypes.known(item.name) == null
    return if (item.name.startsWith('.') && !folder) false else showHidden || !item.isHidden
}

internal fun remoteFolder(
    connectionId: String,
    path: RemotePath,
    items: List<RemoteItem>,
    truncated: Boolean,
    readAtMillis: Long,
    /** What is already known from the contents of the files; null when only names count. */
    types: Map<String, RemoteFileType>? = null,
    showHidden: Boolean = false,
    order: RemoteMediaSort = RemoteMediaSort.Newest,
    /** Whether [items] already come in that [order]. */
    ordered: Boolean = false,
    likeServer: Boolean = false,
    taken: (RemoteMediaRef) -> Long? = { null },
): RemoteFolder {
    val rows = RemoteRows.of(items)
    val table = RemoteTable(connectionId, path, rows)
    val shown = IntArray(rows.size) { it }.pick { isShown(rows[it], showHidden) }
    val files = shown.pick { !rows.isLink(it) && !rows.isFolder(it) }
    val corrected = HashMap<Int, String>()
    val media = ArrayList<Int>(files.size)
    val doubtful = ArrayList<Int>()
    val unnamed = ArrayList<Int>()
    val others = ArrayList<Int>()
    val sounds = ArrayList<Int>()
    val soundTypes = HashMap<Int, String>()
    for (row in files) {
        val name = rows.name(row)
        val named = RemoteMediaTypes.known(name)
        val type = types?.get(name)?.takeIf { it.size == rows.bytes(row) && it.modifiedMillis == rows.modified(row) }
        val mimeType = if (type != null) type.mimeType else named
        if (mimeType != null) {
            media += row
            if (mimeType != named) corrected[row] = mimeType
        }
        // A sound is only that: never also one of the files that are something else.
        val sound = if (mimeType == null) soundType(name, type) else null
        if (sound != null) {
            sounds += row
            if (sound != RemoteAudioTypes.known(name)) soundTypes[row] = sound
        }
        if (types != null && rows.bytes(row) > 0 && type == null) (if (named == null) unnamed else doubtful) += row
        else if (mimeType == null && sound == null) others += row
    }
    fun byName(rowsOf: IntArray) = RemoteItemRows(table, sorted(rows, rowsOf, RemoteMediaSort.Name))
    val found = RemoteMediaRows(table, media.toIntArray(), corrected)
    return RemoteFolder(
        folders = byName(shown.pick { !rows.isLink(it) && rows.isFolder(it) }),
        media = if (ordered) found else found.inOrder(order, likeServer, taken),
        truncated = truncated,
        readAtMillis = readAtMillis,
        unchecked = RemoteItemRows(table, (unnamed + doubtful).toIntArray()),
        mark = markOf(rows, shown),
        links = byName(shown.pick { rows.isLink(it) }),
        others = RemoteItemRows(table, others.toIntArray()),
        sounds = soundRows(table, sounds.toIntArray(), soundTypes),
    )
}

private val NewestFirst = compareByDescending<RemoteMediaRef> { it.modifiedMillis }.thenBy(NaturalNames) { it.name }

/** Null for a file that is not a photo or a video. */
private fun remoteMedia(connectionId: String, folder: RemotePath, item: RemoteItem, type: RemoteFileType?): RemoteMediaRef? {
    val mimeType =
        (if (type?.isOf(item) == true) type.mimeType else RemoteMediaTypes.known(item.name)) ?: return null
    return RemoteMediaRef(
        connectionId, folder.child(item.name), item.size, item.modifiedMillis, RemoteMediaTypes.kindOf(mimeType), mimeType,
    )
}

/** These photos and videos of [folder] once the contents of [items] were looked at. */
internal fun List<RemoteMediaRef>.corrected(
    connectionId: String,
    folder: RemotePath,
    items: List<RemoteItem>,
    types: Map<String, RemoteFileType>,
): List<RemoteMediaRef> {
    if (this is RemoteMediaRows) return correctedRows(items.mapNotNull { types[it.name]?.let { type -> it.name to type.mimeType } }.toMap()) ?: this
    val looked = items.filter { it.name in types }
    val names = looked.mapTo(HashSet()) { it.name }
    val media = looked.mapNotNull { remoteMedia(connectionId, folder, it, types[it.name]) }
    val before = filter { it.name in names }
    if (before.toSet() == media.toSet()) return this
    return (filterNot { it.name in names } + media).sortedWith(NewestFirst)
}

internal fun RemoteFolder.corrected(
    connectionId: String,
    path: RemotePath,
    items: List<RemoteItem>,
    types: Map<String, RemoteFileType>,
) = copy(
    media = media.corrected(connectionId, path, items, types),
    unchecked = unchecked.without(types.keys),
    others = items.filter { it.name in types && types.getValue(it.name).mimeType == null && soundType(it.name, types[it.name]) == null }.let { if (it.isEmpty()) others else others + it },
    sounds = sounds.correctedSounds(types),
)

/** "Trip 2" before "Trip 10", whatever the capital letters. */
internal object NaturalNames : Comparator<String> by NaturalOrder.Total
