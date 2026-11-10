package com.librestatic.lightforge.core.data

import androidx.room.withTransaction
import com.librestatic.lightforge.core.data.AlbumFolderRules.MAX_FOLDER_DEPTH
import com.librestatic.lightforge.core.database.AlbumFolderEntity
import com.librestatic.lightforge.core.database.AlbumFolderMemberCoverRow
import com.librestatic.lightforge.core.database.AlbumFolderMemberEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.PhysicalAlbumRow
import com.librestatic.lightforge.core.database.VirtualAlbumRow
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumFolderRef
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Direct contents of one level: subfolders (by name) and the keys of albums that sit directly in it. */
data class AlbumFolderListing(
    val folders: List<AlbumFolder>,
    val albumKeys: List<AlbumKey>,
)

/**
 * Virtual folders that group virtual and device-folder albums to any depth (up to [MAX_FOLDER_DEPTH]).
 * Nothing here touches albums or files: deleting a folder only moves its contents up.
 * Rule violations throw [IllegalArgumentException], like [GalleryAlbumRepository.createVirtualAlbum].
 */
class AlbumFolderRepository(
    private val database: GalleryDatabase,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.libraryDao()

    /** Creates a folder under [parentId] (null = top level) and returns its id. */
    suspend fun createFolder(name: String, parentId: Long? = null): Long {
        val displayName = AlbumFolderRules.displayName(name)
        val normalized = AlbumFolderRules.normalized(displayName)
        return database.withTransaction {
            val parentDepth = depthOf(parentId)
            AlbumFolderRules.requireDepthAllowed(parentDepth)
            requireNoConflict(parentId, normalized, exceptFolderId = 0)
            val now = nowMillis()
            dao.insertAlbumFolder(
                AlbumFolderEntity(
                    parentFolderId = parentId,
                    name = displayName,
                    normalizedName = normalized,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                ),
            )
        }
    }

    /** Returns false when the folder does not exist. */
    suspend fun renameFolder(folderId: Long, name: String): Boolean {
        require(folderId > 0)
        val displayName = AlbumFolderRules.displayName(name)
        val normalized = AlbumFolderRules.normalized(displayName)
        return database.withTransaction {
            val folder = dao.albumFolder(folderId) ?: return@withTransaction false
            requireNoConflict(folder.parentFolderId, normalized, exceptFolderId = folderId)
            dao.renameAlbumFolder(folderId, displayName, normalized, nowMillis()) == 1
        }
    }

    /**
     * Moves the folder's albums and subfolders to its parent (top level when it was top level), then deletes it.
     * Subfolders whose name is taken in the parent get a numeric suffix. Never deletes albums.
     */
    suspend fun deleteFolder(folderId: Long): Boolean {
        require(folderId > 0)
        return database.withTransaction {
            val folder = dao.albumFolder(folderId) ?: return@withTransaction false
            val parentId = folder.parentFolderId
            val now = nowMillis()
            val taken = dao.childAlbumFolders(parentId).filter { it.folderId != folderId }
                .mapTo(mutableSetOf()) { it.normalizedName }
            dao.childAlbumFolders(folderId).forEach { child ->
                val name = AlbumFolderRules.uniqueName(child.name, taken)
                taken += AlbumFolderRules.normalized(name)
                if (name != child.name) dao.renameAlbumFolder(child.folderId, name, AlbumFolderRules.normalized(name), now)
                dao.setAlbumFolderParent(child.folderId, parentId, now)
            }
            if (parentId == null) {
                dao.deleteAlbumFolderMembers(folderId)
            } else {
                dao.reparentAlbumFolderMembers(folderId, parentId)
            }
            dao.deleteAlbumFolder(folderId) == 1
        }
    }

    /** Puts albums into [targetFolderId], or back at top level when null. An album is in at most one folder. */
    suspend fun moveAlbums(keys: List<AlbumKey>, targetFolderId: Long?): Int {
        require(keys.size <= GalleryAlbumRepository.MaxMutationChunk) { "Album mutations must be streamed in bounded chunks" }
        return database.withTransaction {
            if (targetFolderId != null) {
                requireNotNull(dao.albumFolder(targetFolderId)) { "Folder does not exist" }
            }
            val distinct = keys.distinct()
            if (targetFolderId == null) {
                distinct.forEach { key ->
                    val (kind, volume, ref) = key.memberTriple()
                    dao.deleteAlbumFolderMember(kind, volume, ref)
                }
            } else {
                dao.upsertAlbumFolderMembers(
                    distinct.map { key ->
                        val (kind, volume, ref) = key.memberTriple()
                        AlbumFolderMemberEntity(kind, volume, ref, targetFolderId)
                    },
                )
            }
            distinct.size
        }
    }

    /**
     * Moves a folder with its subtree under [newParentId] (null = top level). Rejects itself, any descendant
     * and a result deeper than [MAX_FOLDER_DEPTH] counting the moved subtree. Returns false when unknown.
     */
    suspend fun moveFolder(folderId: Long, newParentId: Long?): Boolean {
        require(folderId > 0)
        return database.withTransaction {
            val folder = dao.albumFolder(folderId) ?: return@withTransaction false
            if (newParentId != null) requireNotNull(dao.albumFolder(newParentId)) { "Folder does not exist" }
            val subtree = dao.albumFolderSubtree(folderId)
            AlbumFolderRules.requireMoveAllowed(
                folderId = folderId,
                newParentId = newParentId,
                descendantIds = subtree.mapTo(mutableSetOf()) { it.folderId },
                subtreeHeight = (subtree.maxOfOrNull { it.depth } ?: 0) + 1,
                newParentDepth = depthOf(newParentId),
            )
            if (newParentId == folder.parentFolderId) return@withTransaction true
            requireNoConflict(newParentId, folder.normalizedName, exceptFolderId = folderId)
            dao.setAlbumFolderParent(folderId, newParentId, nowMillis()) == 1
        }
    }

    /** Subfolders of [parentId] (null = top level) sorted by name, and the albums directly in it. */
    fun observe(parentId: Long?): Flow<AlbumFolderListing> = combine(
        dao.observeAlbumFolders(),
        dao.observeAlbumFolderMembers(),
    ) { folders, members ->
        val nodes = folders.map { AlbumFolderRules.Node(it.folderId, it.parentFolderId, it.name) }
        val membersByFolder = members.groupBy { it.folderId }
        val children = folders.filter { it.parentFolderId == parentId }
            .sortedWith(compareBy({ it.normalizedName }, { it.folderId }))
        AlbumFolderListing(
            folders = children.map { folder ->
                val subtree = AlbumFolderRules.subtree(folder.folderId, nodes)
                AlbumFolder(
                    id = folder.folderId,
                    parentId = folder.parentFolderId,
                    name = folder.name,
                    albumCount = subtree.sumOf { membersByFolder[it]?.size ?: 0 },
                    childFolderCount = folders.count { it.parentFolderId == folder.folderId },
                    covers = AlbumFolderRules.mosaicCovers(
                        folder.folderId,
                        nodes,
                        membersByFolder.mapValues { (_, rows) -> rows.mapNotNull { it.cover() } },
                    ),
                )
            },
            albumKeys = parentId?.let { membersByFolder[it].orEmpty().map { row -> row.key() } }.orEmpty(),
        )
    }.distinctUntilChanged()

    /** Keys of every album that sits in some folder, so top-level lists can hide them. Orphans are excluded. */
    fun observeGroupedAlbumKeys(): Flow<Set<AlbumKey>> =
        dao.observeAlbumFolderMembers().map { rows -> rows.mapTo(mutableSetOf()) { it.key() } }.distinctUntilChanged()

    /** Summaries of the albums directly in [folderId], newest first. */
    fun observeAlbums(folderId: Long): Flow<List<AlbumSummary>> = combine(
        dao.observeFolderVirtualAlbums(folderId),
        dao.observeFolderPhysicalAlbums(folderId),
    ) { virtual, physical ->
        (virtual.map { it.summary() } + physical.map { it.summary() })
            .sortedWith(compareByDescending<AlbumSummary> { it.latestSortMillis ?: Long.MIN_VALUE })
    }

    /** Every folder as a flat node list, for pickers that draw the whole tree. */
    fun observeFolderNodes(): Flow<List<AlbumFolderRules.Node>> = dao.observeAlbumFolders().map { folders ->
        folders.map { AlbumFolderRules.Node(it.folderId, it.parentFolderId, it.name) }
    }.distinctUntilChanged()

    /** Breadcrumb, root first, ending with [folderId]; empty once the folder is gone. */
    fun observePath(folderId: Long): Flow<List<AlbumFolderRef>> = dao.observeAlbumFolders().map { folders ->
        AlbumFolderRules.path(folderId, folders.map { AlbumFolderRules.Node(it.folderId, it.parentFolderId, it.name) })
    }.distinctUntilChanged()

    private suspend fun depthOf(folderId: Long?): Int {
        if (folderId == null) return 0
        val path = dao.albumFolderPath(folderId)
        require(path.isNotEmpty()) { "Folder does not exist" }
        return path.size
    }

    private suspend fun requireNoConflict(parentId: Long?, normalized: String, exceptFolderId: Long) {
        AlbumFolderRules.requireNoNameConflict(
            normalized,
            if (dao.siblingAlbumFolderId(parentId, normalized, exceptFolderId) != null) setOf(normalized) else emptySet(),
        )
    }

    private fun AlbumKey.memberTriple(): Triple<String, String, Long> = when (this) {
        is AlbumKey.Virtual -> Triple(AlbumFolderMemberEntity.Virtual, "", albumId)
        is AlbumKey.Physical -> Triple(AlbumFolderMemberEntity.Physical, volumeName, bucketId)
    }

    private fun AlbumFolderMemberCoverRow.key(): AlbumKey =
        if (kind == AlbumFolderMemberEntity.Virtual) AlbumKey.Virtual(albumRef) else AlbumKey.Physical(volumeName, albumRef)

    private fun AlbumFolderMemberCoverRow.cover(): MediaKey? =
        if (coverVolumeName != null && coverMediaStoreId != null) MediaKey(coverVolumeName!!, coverMediaStoreId!!) else null

    private fun PhysicalAlbumRow.summary() = AlbumSummary(
        key = AlbumKey.Physical(volumeName, bucketId),
        name = displayName?.takeIf(String::isNotBlank),
        itemCount = itemCount,
        latestSortMillis = latestSortMillis,
        cover = coverMediaStoreId?.let { MediaKey(volumeName, it) },
        availability = if (isAvailable) AlbumAvailability.Available else AlbumAvailability.VolumeUnavailable,
    )

    private fun VirtualAlbumRow.summary() = AlbumSummary(
        key = AlbumKey.Virtual(albumId),
        name = name,
        itemCount = itemCount,
        latestSortMillis = latestSortMillis,
        cover = if (coverVolumeName != null && coverMediaStoreId != null) MediaKey(coverVolumeName!!, coverMediaStoreId!!) else null,
        availability = AlbumAvailability.Available,
    )
}
