package com.librestatic.lightforge.core.data

import androidx.room.withTransaction
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.ServerItemEntity
import com.librestatic.lightforge.core.database.ServerSourceEntity
import com.librestatic.lightforge.core.database.ServerItemsVolume
import com.librestatic.lightforge.core.database.nameSortKey
import com.librestatic.lightforge.core.database.pathSortKey
import com.librestatic.lightforge.core.database.serverRelativePath
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.PortableServerMark
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.selection.MediaQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** One photo or video in a folder of a server, as its listing says. */
data class ServerFile(
    val name: String,
    val isVideo: Boolean,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    val isAnimated: Boolean = false,
    /** Where it goes in the timeline while nobody knows when it was taken. */
    val fileDateMillis: Long = modifiedMillis,
)

/** The same row that the timeline has for it. */
fun ServerItemEntity.toTimelineMedia() =
    TimelineMedia(
        key = MediaKey(ServerItemsVolume, itemId),
        kind = if (mediaType == 3) MediaKind.Video else MediaKind.Image,
        generationModified = maxOf(modifiedMillis, 0) / 1000 * 1000 + pictureVersion,
        timelineSortMillis = timelineSortMillis,
        width = width,
        height = height,
        durationMillis = durationMillis,
        isFavorite = isFavorite,
        displayName = displayName,
        relativePath = serverRelativePath(folder),
        sizeBytes = sizeBytes,
        dateModifiedSeconds = maxOf(modifiedMillis, 0) / 1000,
        detailsPending = mediaType == 3 && durationMillis == 0L,
    )

/**
 * The photos of server collections that Photos shows. Everything here is about the library of the app: nothing
 * reaches a server.
 *
 * What stops being listed is hidden and not deleted, so that a photo that comes back, with its collection or with a
 * disk that was not there for a while, is the same one for the rest of the app.
 */
class ServerItemsRepository(
    private val database: GalleryDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.serverItemsDao()

    /**
     * Before the first folder of a reading. What a backup brought for the server at [address], or what was left when
     * it was taken away, belongs to it from here on.
     */
    suspend fun begin(connectionId: String, root: String, address: String) {
        require(address.startsWith(AddressPrefix) && !connectionId.startsWith(AddressPrefix))
        database.withTransaction {
            val before = dao.source(connectionId, root)
            if (before?.address != address) {
                dao.upsertSource(before?.copy(address = address) ?: ServerSourceEntity(connectionId, root, address, rules = "", completedAtMillis = 0))
            }
            moveAll(address, connectionId)
        }
    }

    /** When the collection was last read to the end with these [rules]; 0 when it has to be read. */
    suspend fun completedAt(connectionId: String, root: String, rules: String): Long =
        dao.source(connectionId, root)?.takeIf { it.rules == rules }?.completedAtMillis ?: 0

    /**
     * What a folder holds now. With [whole] false there is more in it than was listed, so nothing is taken for gone.
     * A folder that did not change writes nothing.
     */
    suspend fun saveFolder(connectionId: String, folder: String, files: List<ServerFile>, whole: Boolean) {
        val known = dao.versions(connectionId, folder).associateByTo(HashMap()) { it.displayName }
        val changed =
            files.filter { file ->
                val before = known.remove(file.name)
                before == null || before.missingSinceMillis != null || before.sizeBytes != file.sizeBytes ||
                    before.modifiedMillis != file.modifiedMillis || before.mimeType != file.mimeType || before.mediaType != file.mediaType
            }
        // In parts: a folder of tens of thousands must not keep everybody else from writing.
        for (part in changed.distinctBy { it.name }.chunked(Part)) {
            database.withTransaction {
                val seen = now()
                val added = mutableListOf<ServerItemEntity>()
                for (file in part) {
                    val before = dao.item(connectionId, folder, file.name)
                    when {
                        before == null -> added += file.entity(connectionId, folder, seen)
                        before.sizeBytes == file.sizeBytes && before.modifiedMillis == file.modifiedMillis ->
                            dao.correctType(before.itemId, file.mediaType, file.mimeType, file.isAnimated)
                        else ->
                            dao.replaceVersion(
                                before.itemId, file.mediaType, file.mimeType, file.sizeBytes, file.modifiedMillis,
                                fileDate(before.firstSeenMillis, file.fileDateMillis), file.isAnimated,
                            )
                    }
                }
                if (added.isNotEmpty()) dao.insert(added)
            }
        }
        if (whole) {
            known.values.filter { it.missingSinceMillis == null }.map { it.itemId }.chunked(Part).forEach { dao.setMissing(it, now()) }
        }
    }

    /**
     * After every folder of a collection was gone through: hides what is in the folders that are no longer there.
     * [seen] are the ones that were read; [unread] the ones that could not be, which keep what they had with
     * everything below them. [cut] when there is more in the collection than what fits in Photos.
     */
    suspend fun finish(connectionId: String, root: String, rules: String, seen: Set<String>, unread: Set<String>, cut: Boolean = false) {
        for (folder in dao.shownFolders(connectionId)) {
            if (!folder.isIn(root) || folder in seen || unread.any { folder.isIn(it) }) continue
            dao.setFolderMissing(connectionId, folder, now())
        }
        database.withTransaction {
            val source = dao.source(connectionId, root) ?: return@withTransaction
            dao.upsertSource(source.copy(rules = rules, completedAtMillis = now(), isCut = cut))
        }
        dao.deleteMissing(now() - KeptMissingMillis)
    }

    /** Hides at once what is in none of the collections that Photos shows, as when one is turned off. */
    suspend fun keepOnly(connectionId: String, shown: (folder: String) -> Boolean) {
        for (folder in dao.shownFolders(connectionId)) {
            if (!shown(folder)) dao.setFolderMissing(connectionId, folder, now())
        }
    }

    /** The collections that are read. One that is no longer among them is read from the start when it is back. */
    suspend fun keepSources(shown: Set<Pair<String, String>>) {
        dao.sources().forEach {
            // The row stays, because only it knows the address of the server.
            if ((it.connectionId to it.root) !in shown && it.completedAtMillis != 0L) dao.upsertSource(it.copy(completedAtMillis = 0))
        }
    }

    /** For servers that left the app. What the person decided waits, by the address of the server, for it to be added again. */
    suspend fun keepServers(connectionIds: Set<String>) {
        for ((connectionId, sources) in dao.sources().groupBy { it.connectionId }) {
            if (connectionId in connectionIds) continue
            database.withTransaction {
                dao.deleteUnmarked(connectionId)
                dao.shownFolders(connectionId).forEach { dao.setFolderMissing(connectionId, it, now()) }
                moveAll(connectionId, sources.first().address)
                dao.deleteSources(connectionId)
            }
        }
    }

    /**
     * What is shown from now on: the servers in the app, null when that is not known, the collections that Photos
     * shows, and whether a folder is in one of them.
     */
    suspend fun show(servers: Set<String>?, collections: Set<Pair<String, String>>, shown: (connectionId: String, folder: String) -> Boolean) {
        if (servers != null) keepServers(servers)
        keepSources(collections)
        for (connectionId in dao.sources().map { it.connectionId }.distinct()) keepOnly(connectionId) { shown(connectionId, it) }
    }

    /** What the contents of that version of the file say; without [takenMillis] the date of the file goes on counting. */
    suspend fun learn(
        connectionId: String, folder: String, name: String, sizeBytes: Long, modifiedMillis: Long,
        width: Int, height: Int, durationMillis: Long, takenMillis: Long?, fileDateMillis: Long = modifiedMillis,
    ) {
        val item = dao.item(connectionId, folder, name) ?: return
        dao.setDetails(
            connectionId, folder, name, sizeBytes, modifiedMillis, width, height, durationMillis, takenMillis,
            fileDate(item.firstSeenMillis, fileDateMillis),
        )
    }

    /** After the app deleted a file or a folder on the server. */
    suspend fun deleted(connectionId: String, path: String) {
        dao.setFileMissing(connectionId, path.substringBeforeLast('/').ifEmpty { "/" }, path.substringAfterLast('/'), now())
        dao.shownFolders(connectionId).filter { it.isIn(path) }.forEach { dao.setFolderMissing(connectionId, it, now()) }
    }

    /** The collections, as server and folder, of which Photos shows only a part because they are too large. */
    val cut: Flow<Set<Pair<String, String>>> =
        dao.observeCutSources()
            .map { all -> all.filter { it.completedAtMillis != 0L }.mapTo(HashSet<Pair<String, String>>()) { it.connectionId to it.root } }
            .distinctUntilChanged()

    /** Photos asks for the pictures of these again: there is a better one, or, without [better], the last try failed. */
    suspend fun newPictures(ids: Collection<Long>, better: Boolean) =
        ids.chunked(Part).forEach { if (better) dao.setPictureReady(it) else dao.retryPicture(it) }

    /** What is known about a photo that is shown in Photos. */
    suspend fun shown(id: Long): ServerItemEntity? = dao.item(id)?.takeIf { it.missingSinceMillis == null }

    /** The same for its key; null for one that is not of the library. */
    suspend fun shown(key: MediaKey): ServerItemEntity? = if (key.volumeName == ServerItemsVolume) shown(key.mediaStoreId) else null

    /** The same for the photo at this place. */
    suspend fun shown(connectionId: String, folder: String, name: String): ServerItemEntity? =
        dao.item(connectionId, folder, name)?.takeIf { it.missingSinceMillis == null }

    /** After the app renamed or moved a file or a folder on the server: the photos are still the same ones. */
    suspend fun moved(connectionId: String, from: String, to: String) {
        if (from == to) return
        database.withTransaction {
            dao.item(connectionId, from.substringBeforeLast('/').ifEmpty { "/" }, from.substringAfterLast('/'))?.let {
                place(it, connectionId, to.substringBeforeLast('/').ifEmpty { "/" }, to.substringAfterLast('/'))
            }
            for (folder in dao.folders(connectionId)) {
                if (!folder.isIn(from)) continue
                val target = to + folder.removePrefix(from)
                dao.itemsIn(connectionId, folder).forEach { place(it, connectionId, target, it.displayName) }
            }
        }
    }

    suspend fun setFavorite(ids: Collection<Long>, favorite: Boolean) =
        database.withTransaction { ids.chunked(Part).forEach { dao.setFavorite(it, favorite) } }

    suspend fun setArchived(ids: Collection<Long>, archived: Boolean) =
        database.withTransaction { ids.chunked(Part).forEach { if (archived) dao.archive(it, now()) else dao.unarchive(it) } }

    /** The favourites that Photos shows, newest first. */
    suspend fun favorites(): List<ServerItemEntity> = dao.favorites(MaxFavorites)

    /** Whether a list like this has photos of servers when Photos shows them. */
    fun belongIn(query: MediaQuery): Boolean = ServerTimelineQuery.covers(query)

    /** The photos of servers in the list that [query] describes, for which [belongIn] is true, newest first. */
    suspend fun keysOf(query: MediaQuery): List<MediaKey> =
        dao.numbers(ServerTimelineQuery.serverIds(query)).map { MediaKey(ServerItemsVolume, it) }

    suspend fun countOf(query: MediaQuery): Long = dao.numbers(ServerTimelineQuery.serverIds(query, count = true)).single()

    fun archivedCount(): Flow<Long> = dao.observeArchivedCount().distinctUntilChanged()

    fun isFavorite(id: Long): Flow<Boolean> = dao.observeFavorite(id).map { it == true }.distinctUntilChanged()

    fun isArchived(id: Long): Flow<Boolean> = dao.observeArchived(id).map { it == true }.distinctUntilChanged()

    /** What the person decided, for a backup, and how many of those decisions do not fit in one. */
    suspend fun exportMarks(): Pair<List<PortableServerMark>, Long> =
        database.withTransaction {
            val addresses = dao.sources().associate { it.connectionId to it.address }
            val rows = dao.marks(PortableServerMark.Maximum + 1)
            var omitted = 0L
            var bytes = 0
            // The same server can be in the app twice: one decision for each photo then.
            val marks = LinkedHashMap<Triple<String, String, String>, PortableServerMark>()
            for (row in rows) {
                val server = if (row.connectionId.startsWith(AddressPrefix)) row.connectionId else addresses[row.connectionId]
                val mark = server?.let { PortableServerMark(it, row.folder, row.displayName, row.isFavorite, row.archivedAtMillis) }
                val before = mark?.let { marks[Triple(it.server, it.folder, it.name)] }
                when {
                    mark == null || !mark.fits -> omitted++
                    before != null ->
                        marks[Triple(mark.server, mark.folder, mark.name)] =
                            before.copy(
                                isFavorite = before.isFavorite || mark.isFavorite,
                                archivedAtMillis = before.archivedAtMillis ?: mark.archivedAtMillis,
                            )
                    marks.size == PortableServerMark.Maximum || bytes + mark.bytes > PortableServerMark.MaximumTotalBytes -> omitted++
                    else -> {
                        bytes += mark.bytes
                        marks[Triple(mark.server, mark.folder, mark.name)] = mark
                    }
                }
            }
            marks.values.toList() to omitted
        }

    /** Adds what a backup says to what is here; nothing that the person decided on this phone is taken back. */
    suspend fun importMarks(marks: List<PortableServerMark>) =
        database.withTransaction {
            val servers = dao.sources().groupBy({ it.address }, { it.connectionId })
            for (mark in marks) {
                for (connectionId in servers[mark.server]?.distinct() ?: listOf(mark.server)) {
                    val id =
                        dao.item(connectionId, mark.folder, mark.name)?.itemId
                            ?: run {
                                // Not shown until its server lists it, which also says what it is.
                                dao.insert(
                                    listOf(
                                        ServerFile(mark.name, false, "", -1, 0).entity(connectionId, mark.folder, now())
                                            .copy(missingSinceMillis = now()),
                                    ),
                                )
                                dao.item(connectionId, mark.folder, mark.name)!!.itemId
                            }
                    dao.addMarks(id, mark.isFavorite, mark.archivedAtMillis)
                }
            }
        }

    private suspend fun moveAll(from: String, to: String) {
        var after = 0L
        while (true) {
            val items = dao.itemsOf(from, after)
            items.forEach { place(it, to, it.folder, it.displayName) }
            after = items.lastOrNull()?.itemId ?: return
        }
    }

    /** Where there is another photo already, that one stays, with the decisions of both. */
    private suspend fun place(item: ServerItemEntity, connectionId: String, folder: String, name: String) {
        val there = dao.item(connectionId, folder, name)
        if (there != null && there.itemId != item.itemId) {
            dao.addMarks(there.itemId, item.isFavorite, item.archivedAtMillis)
            dao.delete(item.itemId)
        } else {
            dao.setPlace(item.itemId, connectionId, folder, name, nameSortKey(name), sortPath(folder, name))
        }
    }

    private val ServerFile.mediaType get() = if (isVideo) 3 else 1

    private fun ServerFile.entity(connectionId: String, folder: String, seen: Long) =
        ServerItemEntity(
            connectionId = connectionId,
            folder = folder,
            displayName = name,
            mediaType = mediaType,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            modifiedMillis = modifiedMillis,
            dateTakenMillis = null,
            timelineSortMillis = fileDate(seen, fileDateMillis),
            width = 0,
            height = 0,
            durationMillis = 0,
            isAnimated = isAnimated,
            isFavorite = false,
            archivedAtMillis = null,
            firstSeenMillis = seen,
            missingSinceMillis = null,
            nameSortKey = nameSortKey(name),
            pathSortKey = sortPath(folder, name),
        )

    private fun sortPath(folder: String, name: String) = pathSortKey(ServerItemsVolume, serverRelativePath(folder), name)

    /** A server that does not know the date of a file, or tells one from before digital photos, gives no place to it. */
    private fun fileDate(seen: Long, date: Long) = if (date >= FirstBelievableMillis) date else seen

    private fun String.isIn(folder: String) = folder == "/" || this == folder || startsWith("$folder/")

    companion object {
        /** Begins every address, so that none is ever taken for the id of a server of the app. */
        const val AddressPrefix = PortableServerMark.AddressPrefix
        /** How long what is not listed any more is remembered when the person decided nothing about it. */
        const val KeptMissingMillis = 30L * 24 * 60 * 60 * 1000
        private const val Part = 500
        private const val MaxFavorites = 5_000
        /** 1990, as for the photos of the device. */
        private const val FirstBelievableMillis = 631_152_000_000L
    }
}
