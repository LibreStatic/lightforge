package com.librestatic.lightforge.feature.folders

import com.librestatic.lightforge.core.model.folders.FolderPicture
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.folders.FolderNode
import com.librestatic.lightforge.core.model.folders.FolderStats
import com.librestatic.lightforge.core.model.folders.FolderTotals
import com.librestatic.lightforge.core.model.folders.FolderTree
import com.librestatic.lightforge.core.model.folders.breadcrumb
import com.librestatic.lightforge.core.model.folders.compactSingleChildChains

/**
 * Where the explorer is. A null [volumeName] is the start level: the volume list, or, with a single
 * volume, that volume's root. A null [relativePath] is a volume's root.
 */
data class FolderLocation(val volumeName: String? = null, val relativePath: String? = null) {
    companion object {
        val Start = FolderLocation()
    }
}

/** What the platform says about a volume; [label] is null for the primary volume (the UI localises it). */
data class VolumeSpace(val label: String?, val freeBytes: Long?, val totalBytes: Long?)

/** Whether the explorer browses folders or picks a destination folder for a move or copy. */
sealed interface ExplorerMode {
    data object Browse : ExplorerMode

    /**
     * Choose a folder: cards only navigate, files, menus and hidden badges are not shown.
     * [sourceFolders] are the folders being moved or copied (none when only files move): they are never
     * offered as a destination, nor are their descendants. [withFiles] tells that files travel with them.
     */
    data class PickDestination(
        val purpose: PickPurpose,
        val sourceFolders: List<FolderLocation> = emptyList(),
        val withFiles: Boolean = false,
    ) : ExplorerMode {
        constructor(purpose: PickPurpose, sourceFolder: FolderLocation?) : this(purpose, listOfNotNull(sourceFolder))

        /** The single folder being moved, or null when there are none or several. */
        val sourceFolder: FolderLocation? get() = sourceFolders.singleOrNull()
    }
}

enum class PickPurpose { Move, Copy, MoveFolder, CopyFolder }

/** Whether the purpose copies (as opposed to moves). */
val PickPurpose.isCopy: Boolean get() = this == PickPurpose.Copy || this == PickPurpose.CopyFolder

/**
 * Whether [here] is a valid destination. Nothing is valid at the volume list, and a folder cannot be
 * moved into itself, into one of its descendants, into the parent it already has, or to another volume.
 * With several folders, one that does not fit refuses the destination, except that a move to the parent
 * every folder already has (and no files travelling along) would change nothing.
 */
fun ExplorerMode.PickDestination.canChoose(here: FolderLocation?): Boolean {
    val volume = here?.volumeName ?: return false
    // Android/media/<package> is wiped with its app, so nothing is ever moved or copied into the Android tree.
    if (here.relativePath?.let(::isAndroidAppTree) == true) return false
    val folderPurpose = purpose == PickPurpose.MoveFolder || purpose == PickPurpose.CopyFolder
    if (sourceFolders.isEmpty()) return !folderPurpose
    val herePath = normalizedFolderPath(here.relativePath.orEmpty())
    val moving = purpose == PickPurpose.Move || purpose == PickPurpose.MoveFolder
    var allInPlace = true
    for (source in sourceFolders) {
        // A folder is only moved within its volume; a copy may go to another one.
        if (moving && source.volumeName != volume) return false
        val sourcePath = normalizedFolderPath(source.relativePath.orEmpty())
        if (sourcePath.isEmpty()) return false
        // Neither into itself nor into one of its own descendants (on the same volume).
        if (source.volumeName == volume && herePath.startsWith(sourcePath)) return false
        if (moving) {
            val parent = sourcePath.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            if (herePath != parent) allInPlace = false
        }
    }
    // A copy into the parent is allowed: it makes "Name (1)".
    return !(moving && allInPlace && !withFiles)
}

sealed interface FolderAction {
    /** Navigate into a folder that has sub-folders. */
    data class Enter(val location: FolderLocation) : FolderAction

    /** Open the folder's own files in the album screen. */
    data class OpenFiles(val album: AlbumSummary) : FolderAction
}

data class FolderCardUi(
    val key: String,
    val name: String,
    /** Items in the folder and everything below it. */
    val itemCount: Long,
    val sizeBytes: Long,
    val subfolderCount: Int,
    val cover: MediaKey?,
    val action: FolderAction,
    /** The folder this card stands for (the deepest one of a compacted chain). */
    val location: FolderLocation,
    /** Advanced mode only: the folder is excluded from the system gallery by a .nomedia. */
    val isHidden: Boolean = false,
    /** Hidden by this app, so the app can unhide it. */
    val isHiddenByApp: Boolean = false,
    /** Advanced mode only: a directory without any media. */
    val isEmptyDirectory: Boolean = false,
    /** Items stored directly in the folder. */
    val directCount: Long = 0,
    val minSortMillis: Long? = null,
    val maxSortMillis: Long? = null,
    /** When the last changed item was changed. */
    val maxModifiedMillis: Long? = null,
    /** The folder rules leave this folder out of the library; it is shown dimmed so it can be included again. */
    val isExcluded: Boolean = false,
    val isPinned: Boolean = false,
    /** The user chose this folder's cover; it replaces the newest item. */
    val hasCustomCover: Boolean = false,
    /** Advanced mode only: Photos lists this hidden folder's items even while hidden items are not shown. */
    val showEvenIfHidden: Boolean = false,
    /** Search results only: the folder's parent path, so equally named folders can be told apart. */
    val pathLabel: String? = null,
    /** The pictures that stand for the folder, at most three: the chosen cover, then the newest. */
    val pictures: List<MediaKey> = listOfNotNull(cover),
)

/**
 * What deleting folders removes from the disk, counted on the file system and not from the index:
 * [otherFiles] are not photos or videos, [hiddenMedia] sit in hidden folders, [trashedFiles] are items of the
 * Trash kept under hidden names (a delete is refused while there are any).
 */
data class FolderDeleteSummary(
    val files: Long = 0,
    val folders: Long = 0,
    val bytes: Long = 0,
    val otherFiles: Long = 0,
    val hiddenMedia: Long = 0,
    val trashedFiles: Long = 0,
)

/** One hidden image or video, for the read-only grid of a hidden folder. */
data class HiddenItemUi(
    val volumeName: String,
    val relativePath: String,
    val mediaStoreId: Long,
    val name: String,
    val mimeType: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val dateMillis: Long,
    val uri: String,
    /** Where the file is on disk, for a thumbnail when the media index cannot make one; null when unknown. */
    val absolutePath: String? = null,
)

/** What the inline file grid of a folder shows. */
data class FolderMediaScope(
    val volumeName: String,
    val relativePath: String,
    val includeSubfolders: Boolean,
    /** Which kinds of file the folder lists; follows the folder's view options. */
    val filter: FolderFileFilter = FolderFileFilter.All,
    /** The order of the files; follows the folder's view options. */
    val sort: FolderFileSort = FolderFileSort.NewestFirst,
)

data class VolumeCardUi(
    val volumeName: String,
    val label: String?,
    val freeBytes: Long?,
    val totalBytes: Long?,
    val itemCount: Long,
    val sizeBytes: Long,
    val cover: MediaKey?,
    val location: FolderLocation,
)

/** One breadcrumb segment. [title] is null for the volume segment, whose label the UI resolves. */
data class CrumbUi(
    val title: String?,
    val volumeName: String,
    val volumeLabel: String?,
    val location: FolderLocation,
    val isCurrent: Boolean,
)

sealed interface FolderExplorerUiState {
    data object Loading : FolderExplorerUiState

    data object Empty : FolderExplorerUiState

    /** The folder tree could not be read; the screen offers Retry. */
    data object Error : FolderExplorerUiState

    data class Volumes(val volumes: List<VolumeCardUi>) : FolderExplorerUiState

    /**
     * [files] describes the folder's own items and heads the inline grid ([media]). [hiddenItems] are the
     * hidden items of a hidden folder (advanced mode). [rootSpace] is set at the root of a single volume.
     */
    data class Folder(
        val crumbs: List<CrumbUi>,
        val files: FolderCardUi?,
        val folders: List<FolderCardUi>,
        val media: FolderMediaScope? = null,
        /** The folder whose audio is listed after its photos and videos, or alone with [FolderFileFilter.Audio]. */
        val sounds: FolderMediaScope? = null,
        val hiddenItems: List<HiddenItemUi> = emptyList(),
        val rootSpace: VolumeSpace? = null,
        val options: FolderViewOptions = FolderViewOptions(),
        /** The name filter applied to the folders below; blank when not searching. */
        val query: String = "",
        /** The first level of the explorer: the root of the only volume. */
        val isStart: Boolean = false,
    ) : FolderExplorerUiState {
        /** Nothing to show below the breadcrumb: a placeholder takes the whole viewport. */
        val isEmpty: Boolean get() = files == null && media == null && sounds == null && folders.isEmpty() && hiddenItems.isEmpty()
    }
}

/** A synthetic single-child folder is shown merged into its child ("A/B"), so it is never a stop. */
private fun FolderNode<FolderStats>.isPassThrough() = direct == null && children.size == 1

/** Whether [this] is merged into its only child; false for every node when compaction is switched off. */
private fun FolderNode<FolderStats>.mergesIntoChild(compact: Boolean) = compact && isPassThrough()

/** Clamps [location] to something that exists: a missing folder falls back to its nearest existing ancestor. */
fun resolveLocation(tree: FolderTree, location: FolderLocation): FolderLocation {
    val volumes = tree.volumes
    if (volumes.isEmpty()) return FolderLocation.Start
    val volume = location.volumeName?.let { name -> volumes.firstOrNull { it.volumeName == name } }
        ?: volumes.singleOrNull()
        ?: return FolderLocation.Start
    val path = location.relativePath ?: return FolderLocation(volume.volumeName, null)
    val existing = breadcrumb(path).lastOrNull { tree.find(volume.volumeName, it.relativePath) != null }
    return FolderLocation(volume.volumeName, existing?.relativePath)
}

/** The location Back leads to, or null when [location] is already the start level. */
fun parentLocation(tree: FolderTree, location: FolderLocation, compactChains: Boolean = true): FolderLocation? {
    val resolved = resolveLocation(tree, location)
    val volume = resolved.volumeName ?: return null
    val path = resolved.relativePath ?: return if (tree.volumes.size > 1) FolderLocation.Start else null
    for (crumb in breadcrumb(path).dropLast(1).asReversed()) {
        val node = tree.find(volume, crumb.relativePath) ?: continue
        if (!node.mergesIntoChild(compactChains)) return FolderLocation(volume, crumb.relativePath)
    }
    return FolderLocation(volume, null)
}

/**
 * [isRecordedHide] tells whether this app hid the folder (advanced mode); [hiddenItems] are all hidden
 * rows, of which the ones stored in the current folder are shown; [includeSubfolders] widens the inline
 * file grid to the whole subtree. [compactChains] merges chains of single-child folders into one card.
 */
fun buildFolderExplorerUiState(
    tree: FolderTree,
    location: FolderLocation,
    spaces: Map<String, VolumeSpace> = emptyMap(),
    includeSubfolders: Boolean = false,
    hiddenItems: List<HiddenItemUi> = emptyList(),
    isRecordedHide: (FolderLocation) -> Boolean = { false },
    compactChains: Boolean = true,
    options: FolderViewOptions = FolderViewOptions(),
    query: String = "",
    /** Whether the folder rules leave the folder out: volume, bucket id (null for a folder without files of its own) and path. */
    isExcluded: (volumeName: String, bucketId: Long?, relativePath: String) -> Boolean = { _, _, _ -> false },
    /** Pin keys (see [pinKeyOf]) of the pinned folders. */
    pinned: Set<String> = emptySet(),
    /** Pin-style keys (see [pinKeyOf]) of the folders Photos shows even if hidden. */
    showEvenIfHidden: Set<String> = emptySet(),
    /** Covers the user chose, by pin key. */
    covers: Map<String, MediaKey> = emptyMap(),
    /** The person wants audio among photos and videos. */
    audioWithPhotos: Boolean = false,
): FolderExplorerUiState {
    if (tree.volumes.isEmpty()) return FolderExplorerUiState.Empty
    val resolved = resolveLocation(tree, location)
    val volumeName = resolved.volumeName
    if (volumeName == null) {
        return FolderExplorerUiState.Volumes(
            tree.volumes.map { root ->
                val totals = tree.totals(root)
                val space = spaces[root.volumeName]
                VolumeCardUi(
                    volumeName = root.volumeName,
                    label = space?.label,
                    freeBytes = space?.freeBytes,
                    totalBytes = space?.totalBytes,
                    itemCount = totals.totalCount,
                    sizeBytes = totals.totalBytes,
                    cover = totals.cover(root.volumeName),
                    location = FolderLocation(root.volumeName, null),
                )
            },
        )
    }
    val path = resolved.relativePath
    val node = if (path == null) tree.volumes.first { it.volumeName == volumeName } else tree.find(volumeName, path)!!
    val files = node.direct
        ?.takeIf { it.directCount > 0 && it.bucketId != null }
        ?.let { filesCard(node, it) }
    // The volume root has no folder path to query, so its files are never listed inline.
    val listed = path?.takeIf { files != null || (includeSubfolders && tree.totals(node).totalCount > 0) }
        ?.let { FolderMediaScope(volumeName, it, includeSubfolders, options.fileFilter, options.fileSort) }
    val onlyAudio = options.fileFilter == FolderFileFilter.Audio
    val here = path?.let(::normalizedFolderPath)
    return FolderExplorerUiState.Folder(
        crumbs = crumbs(tree, volumeName, path, spaces[volumeName]?.label, compactChains),
        files = files,
        folders = sortFolderCards(
            if (query.isBlank()) {
                node.children.map { if (compactChains) it.compactSingleChildChains() else it }
                    .map { folderCard(tree, it, isRecordedHide, isExcluded, pinned, showEvenIfHidden, covers) }
            } else {
                searchCards(tree, node, query.trim(), isRecordedHide, isExcluded, pinned, showEvenIfHidden, covers)
            },
            options,
        ),
        media = listed.takeIf { !onlyAudio },
        sounds = listed.takeIf { onlyAudio || audioWithPhotos && options.fileFilter == FolderFileFilter.All },
        hiddenItems = if (here == null) emptyList() else hiddenItems.filter {
            it.volumeName == volumeName && normalizedFolderPath(it.relativePath) == here
        },
        rootSpace = if (path == null && tree.volumes.size == 1) spaces[volumeName] else null,
        options = options,
        query = query.trim(),
        isStart = path == null && tree.volumes.size == 1,
    )
}

/** Every folder below [from] whose own name contains [query] (ignoring case), at any depth, as a flat list. */
private fun searchCards(
    tree: FolderTree,
    from: FolderNode<FolderStats>,
    query: String,
    isRecordedHide: (FolderLocation) -> Boolean,
    isExcluded: (String, Long?, String) -> Boolean,
    pinned: Set<String>,
    showEvenIfHidden: Set<String>,
    covers: Map<String, MediaKey>,
): List<FolderCardUi> {
    val found = ArrayList<FolderCardUi>()
    fun walk(node: FolderNode<FolderStats>) {
        for (child in node.children) {
            if (child.name.contains(query, ignoreCase = true)) {
                val parent = child.relativePath.orEmpty().trim('/').substringBeforeLast('/', "")
                found += folderCard(tree, child, isRecordedHide, isExcluded, pinned, showEvenIfHidden, covers).copy(pathLabel = parent.takeIf { it.isNotEmpty() })
            }
            walk(child)
        }
    }
    walk(from)
    return found
}

private fun FolderTotals.cover(volumeName: String) = coverMediaStoreId?.let { MediaKey(volumeName, it) }

private fun album(node: FolderNode<FolderStats>, stats: FolderStats) = AlbumSummary(
    key = AlbumKey.Physical(node.volumeName, requireNotNull(stats.bucketId)),
    name = node.name.substringAfterLast('/'),
    itemCount = stats.directCount,
    latestSortMillis = stats.maxSortMillis,
    cover = stats.coverMediaStoreId?.let { MediaKey(node.volumeName, it) },
    availability = if (stats.isAvailable) AlbumAvailability.Available else AlbumAvailability.VolumeUnavailable,
)

/**
 * Android/ and everything under it (Android/media/<package> included) belongs to other apps, so the
 * explorer offers no hide, rename, move or delete there. The storage engine refuses them as well.
 */
fun isAndroidAppTree(relativePath: String): Boolean =
    normalizedFolderPath(relativePath).trim('/').substringBefore('/').equals("Android", ignoreCase = true)

/** Top-level folders every Android install and other apps rely on; the explorer never renames, moves or deletes them. */
private val StandardTopLevelFolders = setOf(
    "DCIM", "Pictures", "Download", "Movies", "Music", "Podcasts", "Ringtones", "Alarms",
    "Notifications", "Documents", "Audiobooks", "Recordings", "Screenshots",
)

/** Whether [relativePath] is a volume root or a standard top-level folder (DCIM, Pictures, Download...). Case-insensitive. */
fun isStandardFolder(relativePath: String?): Boolean {
    val path = normalizedFolderPath(relativePath.orEmpty()).trimEnd('/')
    if (path.isEmpty()) return true
    return !path.contains('/') && StandardTopLevelFolders.any { it.equals(path, ignoreCase = true) }
}

/** "A/B/" for any spelling of the same folder path, so MediaStore and disk paths compare equal. */
fun normalizedFolderPath(path: String): String =
    path.trim('/').takeIf { it.isNotEmpty() }?.let { "$it/" } ?: ""

/** Where the not yet created folder [name] goes when it is made inside [parent]. */
fun pendingFolderLocation(parent: FolderLocation, name: String): FolderLocation =
    FolderLocation(parent.volumeName, normalizedFolderPath(parent.relativePath.orEmpty()) + name.trim().trim('/') + "/")

private fun filesCard(node: FolderNode<FolderStats>, stats: FolderStats) = FolderCardUi(
    key = "files",
    name = node.name,
    itemCount = stats.directCount,
    sizeBytes = stats.totalBytes,
    subfolderCount = node.children.size,
    cover = stats.coverMediaStoreId?.let { MediaKey(node.volumeName, it) },
    action = FolderAction.OpenFiles(album(node, stats)),
    location = FolderLocation(node.volumeName, node.relativePath),
    directCount = stats.directCount,
    minSortMillis = stats.minSortMillis,
    maxSortMillis = stats.maxSortMillis,
    maxModifiedMillis = stats.maxModifiedMillis.takeIf { it > 0 },
)

internal fun folderCard(
    tree: FolderTree,
    node: FolderNode<FolderStats>,
    isRecordedHide: (FolderLocation) -> Boolean,
    isExcluded: (String, Long?, String) -> Boolean = { _, _, _ -> false },
    pinned: Set<String> = emptySet(),
    showEvenIfHidden: Set<String> = emptySet(),
    covers: Map<String, MediaKey> = emptyMap(),
): FolderCardUi {
    val totals = tree.totals(node)
    val stats = node.direct
    val location = FolderLocation(node.volumeName, node.relativePath)
    // A folder without sub-folders has nothing to navigate into: it opens its own files.
    val action = if (node.children.isEmpty() && stats?.bucketId != null && !stats.isHidden) {
        FolderAction.OpenFiles(album(node, stats))
    } else {
        FolderAction.Enter(location)
    }
    // A folder this app hid is hidden even when its media sits only in sub-folders or it holds none.
    val recordedHide = isRecordedHide(location)
    val customCover = pinKeyOf(location)?.let(covers::get)
    val isHidden = stats?.isHidden == true || recordedHide
    return FolderCardUi(
        key = FolderTree.keyOf(node),
        name = node.name,
        itemCount = totals.totalCount,
        sizeBytes = totals.totalBytes,
        subfolderCount = node.children.size,
        cover = customCover ?: totals.cover(node.volumeName),
        pictures = (listOfNotNull(customCover) + totals.newest.map { MediaKey(node.volumeName, it.mediaStoreId) })
            .ifEmpty { listOfNotNull(totals.cover(node.volumeName)) }.distinct().take(FolderPicture.PerFolder),
        action = action,
        location = location,
        hasCustomCover = customCover != null,
        isHidden = isHidden,
        isHiddenByApp = recordedHide,
        isEmptyDirectory = stats?.isEmptyDirectory == true && totals.totalCount == 0L,
        directCount = stats?.directCount ?: 0,
        minSortMillis = totals.minSortMillis,
        maxSortMillis = totals.maxSortMillis,
        maxModifiedMillis = totals.maxModifiedMillis,
        isExcluded = isExcluded(node.volumeName, stats?.bucketId, node.relativePath.orEmpty()),
        isPinned = pinKeyOf(location) in pinned,
        showEvenIfHidden = pinKeyOf(location) in showEvenIfHidden,
    )
}

/** Why a folder name is refused; the dialog maps each to a message. */
enum class FolderNameProblem { Blank, InvalidCharacters, Reserved, TooLong, AlreadyExists }

/**
 * Checks a new folder name against the rules every file system shares and [siblings], the names that
 * already exist next to it (compared ignoring case, since shared storage is case-insensitive).
 */
fun validateFolderName(name: String, siblings: Collection<String>): FolderNameProblem? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> FolderNameProblem.Blank
        trimmed == "." || trimmed == ".." -> FolderNameProblem.Reserved
        trimmed.any { it == '/' || it == '\\' || it == '\u0000' || it.isISOControl() } -> FolderNameProblem.InvalidCharacters
        trimmed.toByteArray(Charsets.UTF_8).size > 255 -> FolderNameProblem.TooLong
        siblings.any { it.equals(trimmed, ignoreCase = true) } -> FolderNameProblem.AlreadyExists
        else -> null
    }
}

/** The folder's own name: the last path segment of [location], or null at a volume root. */
fun FolderLocation.leafName(): String? =
    relativePath?.trim('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }

private fun crumbs(tree: FolderTree, volumeName: String, path: String?, volumeLabel: String?, compactChains: Boolean): List<CrumbUi> {
    val segments = breadcrumb(path)
    val result = mutableListOf(
        CrumbUi(null, volumeName, volumeLabel, FolderLocation(volumeName, null), isCurrent = segments.isEmpty()),
    )
    var pending: String? = null
    segments.forEachIndexed { index, segment ->
        pending = pending?.let { "$it/${segment.name}" } ?: segment.name
        val isLast = index == segments.lastIndex
        val node = tree.find(volumeName, segment.relativePath)
        // Segments that the card view merges ("Android/media") also merge into one crumb.
        if (isLast || node == null || !node.mergesIntoChild(compactChains)) {
            result += CrumbUi(pending, volumeName, volumeLabel, FolderLocation(volumeName, segment.relativePath), isCurrent = isLast)
            pending = null
        }
    }
    return result
}
