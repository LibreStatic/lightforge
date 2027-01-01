package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.MemoryVisibleCte
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.selection.MediaQuery

class RoomSelectionTargetSource(database: GalleryDatabase) {
    private val dao = database.libraryDao()

    suspend fun page(query: MediaQuery, afterExclusive: MediaKey?, limit: Int): List<MediaActionTarget> {
        require(limit in 1..500)
        return dao.rawSelectionPage(build(query, afterExclusive, limit)).map { row ->
            MediaActionTarget(
                MediaKey(row.volumeName, row.mediaStoreId),
                if (row.mediaType == 3) MediaKind.Video else MediaKind.Image,
            )
        }
    }

    /** One item of [query], used as the starting point to walk the whole result in source order. */
    suspend fun firstMedia(query: MediaQuery): TimelineMedia? =
        dao.rawSelectionPage(build(query, null, 1, viewerOrder = true)).firstOrNull()?.toTimelineMedia()

    suspend fun count(query: MediaQuery): Long = dao.rawSelectionCount(build(query, null, null))

    /** Apply the same privacy exclusions as manualSource before counting toward the draft limit. */
    suspend fun memoryKeys(query: MediaQuery, limit: Int): List<MediaKey> {
        require(query.scope == MediaQuery.Scope.Timeline && limit in 1..500)
        return dao.rawSelectionPage(build(query, null, limit, memory = true)).map {
            MediaKey(it.volumeName, it.mediaStoreId)
        }
    }

    private fun build(query: MediaQuery, after: MediaKey?, limit: Int?, memory: Boolean = false, viewerOrder: Boolean = false): SimpleSQLiteQuery {
        require(query.sort == MediaQuery.Sort.NewestFirst || query.sort == MediaQuery.Sort.OldestFirst)
        val args = mutableListOf<Any>()
        val from = if (memory) "memory_base m" else when (val scope = query.scope) {
            is MediaQuery.Scope.VirtualAlbum -> {
                args += scope.albumId
                "virtual_album_media vm JOIN media_items m ON m.volumeName=vm.volumeName " +
                    "AND m.mediaStoreId=vm.mediaStoreId"
            }
            is MediaQuery.Scope.Search -> error("Search selection requires the M3 AppSearch bridge")
            else -> CleanupScopeSql.from(scope) ?: "media_items m"
        }
        val where = mutableListOf<String>()
        if (query.scope is MediaQuery.Scope.VirtualAlbum) where += "vm.albumId=?"
        val physicalScope = query.scope as? MediaQuery.Scope.PhysicalAlbum
        if (physicalScope != null) {
            where += "m.volumeName=?"; args += physicalScope.volumeName
            where += "m.bucketId=?"; args += physicalScope.bucketId
        }
        CleanupScopeSql.addPredicates(query.scope, where, args)
        where += "m.isAccessible=1"
        where += "m.isTrashed=?"; args += if (query.trashedOnly) 1 else 0
        when (query.archiveMode) {
            MediaQuery.ArchiveMode.Exclude -> where +=
                "NOT EXISTS (SELECT 1 FROM archived_media am WHERE " +
                    "am.volumeName=m.volumeName AND am.mediaStoreId=m.mediaStoreId)"
            MediaQuery.ArchiveMode.Include -> Unit
            MediaQuery.ArchiveMode.Only -> where +=
                "EXISTS (SELECT 1 FROM archived_media am WHERE " +
                    "am.volumeName=m.volumeName AND am.mediaStoreId=m.mediaStoreId)"
        }
        if (query.favoriteOnly) where += "m.isFavorite=1"
        kindsClause(listOf(query.kindFilter) + query.extraKinds, "m")?.let(where::add)
        FolderSelectionSql.predicate(
            alias = "m",
            defaultSelected = query.folderMode == MediaQuery.FolderMode.AllExceptExcluded,
            rules = query.folderRules,
            args = args,
        )?.let(where::add)
        query.fromTimelineMillisInclusive?.let { where += "m.timelineSortMillis>=?"; args += it }
        query.toTimelineMillisExclusive?.let { where += "m.timelineSortMillis<?"; args += it }
        if (after != null) {
            where += "(m.volumeName>? OR (m.volumeName=? AND m.mediaStoreId>?))"
            args += after.volumeName; args += after.volumeName; args += after.mediaStoreId
        }
        val select = if (limit == null) "SELECT COUNT(*)" else "SELECT m.*"
        val tail = if (limit == null) "" else {
            args += limit
            val direction = if (query.sort == MediaQuery.Sort.OldestFirst) "ASC" else "DESC"
            val order = when {
                viewerOrder && query.trashedOnly ->
                    "$TrashExpiryExpression ASC, m.mediaStoreId ASC, m.volumeName ASC"
                viewerOrder -> {
                    val prefix = query.grouping.viewerGroupExpression()?.let { "$it $direction, " }.orEmpty()
                    "$prefix${query.viewerSortExpression()} $direction, m.mediaStoreId $direction, m.volumeName $direction"
                }
                memory -> "m.timelineSortMillis $direction, m.volumeName ASC, m.mediaStoreId ASC"
                else -> "m.volumeName ASC, m.mediaStoreId ASC"
            }
            " ORDER BY $order LIMIT ?"
        }
        val prefix = if (memory) MemoryVisibleCte else ""
        return SimpleSQLiteQuery("$prefix$select FROM $from WHERE ${where.joinToString(" AND ")}$tail", args.toTypedArray())
    }
}

/** Shared FROM/WHERE fragments for the "Free up space" scopes, used by selection and viewer paging. */
internal object CleanupScopeSql {
    fun from(scope: MediaQuery.Scope): String? = when (scope) {
        is MediaQuery.Scope.BlurryCandidates ->
            "similarity_features sf JOIN media_items m ON m.volumeName=sf.volumeName " +
                "AND m.mediaStoreId=sf.mediaStoreId"
        is MediaQuery.Scope.ExactDuplicateGroup ->
            "duplicate_hashes dh JOIN media_items m ON m.volumeName=dh.volumeName " +
                "AND m.mediaStoreId=dh.mediaStoreId"
        is MediaQuery.Scope.LargeVideos, MediaQuery.Scope.Screenshots, is MediaQuery.Scope.Folder -> "media_items m"
        else -> null
    }

    fun addPredicates(scope: MediaQuery.Scope, where: MutableList<String>, args: MutableList<Any>) {
        when (scope) {
            is MediaQuery.Scope.LargeVideos -> {
                where += "m.mediaType=3"; where += "m.sizeBytes>=?"; args += scope.minimumBytes
            }
            is MediaQuery.Scope.Folder ->
                where += FolderSelectionSql.folderPredicate("m", scope.volumeName, scope.relativePath, scope.includeSubfolders, args)
            MediaQuery.Scope.Screenshots -> where += screenshotPredicate("m")
            is MediaQuery.Scope.BlurryCandidates -> {
                where += "sf.algorithmVersion=?"; args += scope.algorithmVersion
                where += "sf.generationModified=m.generationModified"
                where += "sf.blurScore<=?"; args += scope.maximumScore
            }
            is MediaQuery.Scope.ExactDuplicateGroup -> {
                where += "dh.hashVersion=?"; args += scope.hashVersion
                where += "dh.sha256=?"; args += scope.sha256.lowercase()
                where += "dh.sizeBytes=?"; args += scope.sizeBytes
                where += "dh.generationModified=m.generationModified"
                where += "dh.sizeBytes=m.sizeBytes"
            }
            else -> Unit
        }
    }
}
