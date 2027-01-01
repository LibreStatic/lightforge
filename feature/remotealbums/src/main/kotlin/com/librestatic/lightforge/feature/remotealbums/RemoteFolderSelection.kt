package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath

/** How a folder is shown where folders are chosen. */
enum class RemoteFolderMarkState {
    Chosen,
    /** Chosen, with some of the folders inside left out. */
    Partly,
    Not,
}

/**
 * What the person is choosing on one server, until it is saved. A chosen folder brings the ones inside it, which
 * are not kept one by one: for any folder, what counts is the nearest one, itself or above it, that was either
 * chosen or left out.
 */
class RemoteFolderSelection
private constructor(
    private val connectionId: String,
    /** The albums of this server as they are saved. */
    val saved: List<RemoteAlbum>,
    /** The albums as they will be. */
    val albums: List<RemoteAlbum>,
) {
    constructor(connectionId: String, saved: List<RemoteAlbum>) : this(connectionId, saved.normal(), saved.normal())

    private val leftOut: Set<RemotePath> = albums.flatMapTo(LinkedHashSet()) { it.excluded }

    val added: Int
        get() = albums.count { album -> saved.none { it.id == album.id } }

    val removed: Int
        get() = saved.count { album -> albums.none { it.id == album.id } }

    /** Albums that stay with another name or with other folders left out. */
    val changed: Int
        get() = albums.count { album -> saved.any { it.id == album.id && it != album } }

    val hasChanges: Boolean
        get() = added + removed + changed > 0

    /** The album that is exactly this folder. */
    fun albumAt(path: RemotePath): RemoteAlbum? = albums.firstOrNull { it.path == path }

    /** The album that this very folder was left out of. */
    fun leftOutOf(path: RemotePath): RemoteAlbum? = albums.firstOrNull { path in it.excluded }

    fun willBeRemoved(path: RemotePath): Boolean = albumAt(path) == null && saved.any { it.path == path } && !isIn(path)

    /** Only by what its own album leaves out: one inside that is an album of its own shows that in its own row. */
    fun stateOf(path: RemotePath): RemoteFolderMarkState {
        val album = albums.nearest(path, leftOut) ?: return RemoteFolderMarkState.Not
        return if (album.excluded.any { path.contains(it) }) RemoteFolderMarkState.Partly else RemoteFolderMarkState.Chosen
    }

    /** The [folders] inside [parent] with the chosen ones first, whole or in part. Each group keeps the order it had. */
    fun chosenFirst(parent: RemotePath, folders: List<RemoteFolderChoice>): List<RemoteFolderChoice> {
        val (chosen, others) = folders.partition { stateOf(parent.child(it.name)) != RemoteFolderMarkState.Not }
        return chosen + others
    }

    /** Whether a folder that is not chosen has one inside that is. */
    fun hasChosenInside(path: RemotePath): Boolean = !isIn(path) && albums.any { path.contains(it.path) }

    /** Whether something was said about this very folder or about one inside it: it is listed also when hidden. */
    fun concerns(path: RemotePath): Boolean = (albums + saved).any { path.contains(it.path) } || leftOut.any { path.contains(it) }

    /**
     * What a tap on the box does: chosen with some left out, then chosen whole, then not chosen, and again. Folders
     * inside that are albums of their own are never touched by a tap on another one.
     */
    fun toggle(path: RemotePath, name: String): RemoteFolderSelection =
        when (stateOf(path)) {
            RemoteFolderMarkState.Partly -> {
                val own = albums.nearest(path, leftOut)?.excluded.orEmpty()
                with(albums, leftOut - own.filter { path.contains(it) }.toSet())
            }
            RemoteFolderMarkState.Chosen -> {
                val others = albums.filterNot { it.path == path }
                val next = with(others, leftOut)
                // Taking an album away is not enough when a chosen folder above still brings it.
                if (next.isIn(path)) with(others, leftOut + path) else next
            }
            RemoteFolderMarkState.Not -> {
                // One that was saved comes back as it was, not as a new album.
                val before = saved.firstOrNull { it.path == path }
                val out = leftOut - path
                when {
                    before != null -> with(albums + before, out + before.excluded)
                    path in leftOut -> with(albums, out)
                    else -> with(albums + RemoteAlbum(connectionId = connectionId, path = path, name = name), out)
                }
            }
        }

    fun rename(path: RemotePath, name: String): RemoteFolderSelection =
        RemoteFolderSelection(connectionId, saved, albums.map { if (it.path == path) it.copy(name = name) else it })

    private fun with(albums: List<RemoteAlbum>, leftOut: Collection<RemotePath>) =
        RemoteFolderSelection(connectionId, saved, albums.leavingOut(leftOut))

    private fun isIn(path: RemotePath): Boolean = albums.nearest(path, leftOut) != null
}

/** The album that brings [path]: null when a folder that was left out is nearer than any album, or without albums. */
private fun List<RemoteAlbum>.nearest(path: RemotePath, leftOut: Collection<RemotePath>): RemoteAlbum? {
    val album = filter { it.path.contains(path) }.maxByOrNull { it.path.segments.size } ?: return null
    return album.takeIf { leftOut.none { it.contains(path) && it.segments.size > album.path.segments.size } }
}

/**
 * These albums of one server with [leftOut] as what they leave out. Each folder goes to the album that would bring
 * it, and is dropped when none would.
 */
internal fun List<RemoteAlbum>.leavingOut(leftOut: Collection<RemotePath>): List<RemoteAlbum> {
    val owners = leftOut.toSet().groupBy { path -> path.parent?.let { nearest(it, leftOut) }?.id }
    return map { it.copy(excluded = owners[it.id].orEmpty().toSet()) }
}

private fun List<RemoteAlbum>.normal() = leavingOut(flatMap { it.excluded })

/** Whether any album of this server still brings [path]. */
internal fun RemoteAlbumsData.shows(connectionId: String, path: RemotePath): Boolean =
    albums.filter { it.connectionId == connectionId }.nearest(path, leftOut(connectionId)) != null

/** The screens that still make sense after the albums of a server changed: none is in a folder that is gone from them. */
internal fun List<RemoteScreen>.within(data: RemoteAlbumsData, connectionId: String): List<RemoteScreen> =
    mapNotNull { screen ->
        when (screen) {
            is RemoteScreen.Folder -> screen.takeIf { it.connectionId != connectionId || data.shows(connectionId, it.path) }
            is RemoteScreen.AllFiles -> screen.takeIf { it.connectionId != connectionId || data.shows(connectionId, it.root) }
            is RemoteScreen.AllFolders -> screen.takeIf { it.connectionId != connectionId || data.shows(connectionId, it.root) }
            else -> screen
        }
    }
