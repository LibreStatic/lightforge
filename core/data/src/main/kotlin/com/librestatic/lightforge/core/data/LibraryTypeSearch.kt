package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.LibraryDao
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.MediaSearchPage
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchRankingDebug
import com.librestatic.lightforge.core.search.SearchResultCursor

private const val VideoMediaType = 3

/**
 * The SQL of a library-only `type:raw` / `type:selfie` / `has:qr` search: the same predicates as the chip
 * counts (RAW photos, selfie folders) and the stored QR codes, visible and not archived, newest first, resuming after the
 * [after] row (timeline sort, id, volume) so every page is stable and complete.
 */
internal fun libraryTypeQuery(
    rawOnly: Boolean,
    selfieOnly: Boolean,
    folderLikePattern: String?,
    after: MediaItemEntity?,
    limit: Int,
    qrOnly: Boolean = false,
): SimpleSQLiteQuery {
    val args = mutableListOf<Any?>()
    val sql = buildString {
        append("SELECT m.* FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 ")
        append("AND NOT EXISTS (SELECT 1 FROM archived_media a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId) ")
        if (rawOnly) append("AND m.mediaType=1 AND ").append(rawPredicate("m")).append(' ')
        if (selfieOnly) {
            append("AND ").append(selfiePredicate("m")).append(' ')
        }
        if (qrOnly) {
            append("AND EXISTS (SELECT 1 FROM media_qr_codes q WHERE q.volumeName=m.volumeName AND q.mediaStoreId=m.mediaStoreId) ")
        }
        if (folderLikePattern != null) {
            append("AND COALESCE(m.relativePath,'') LIKE ? ESCAPE '\\' ")
            args += folderLikePattern
        }
        if (after != null) {
            append("AND (m.timelineSortMillis, m.mediaStoreId, m.volumeName) < (?, ?, ?) ")
            args += after.timelineSortMillis
            args += after.mediaStoreId
            args += after.volumeName
        }
        append("ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT ").append(limit)
    }
    return SimpleSQLiteQuery(sql, args.toTypedArray())
}

internal fun MediaItemEntity.toSearchHit(
    query: String,
    strategy: String,
    reasons: List<SearchMatchReason> = emptyList(),
) = MediaSearchHit(
    key = MediaKey(volumeName, mediaStoreId),
    kind = if (mediaType == VideoMediaType) MediaKind.Video else MediaKind.Image,
    displayName = displayName,
    timelineSortMillis = timelineSortMillis,
    generationModified = generationModified,
    favorite = isFavorite,
    debug = SearchRankingDebug(query, strategy, 1.0, listOf("library")),
    durationMillis = durationMillis,
    width = width,
    height = height,
    reasons = reasons,
)

/** Pages a library-only type query with keyset pagination; the last short page is terminal. */
class LibraryTypeSearchCursor(
    private val dao: LibraryDao,
    private val query: String,
    private val rawOnly: Boolean,
    private val selfieOnly: Boolean,
    private val folderLikePattern: String?,
    private val pageSize: Int = 100,
    private val qrOnly: Boolean = false,
) : SearchResultCursor {
    private var last: MediaItemEntity? = null
    private var done = false

    override suspend fun nextPage(): MediaSearchPage {
        if (done) return MediaSearchPage(emptyList(), true)
        val rows = dao.rawSelectionPage(libraryTypeQuery(rawOnly, selfieOnly, folderLikePattern, last, pageSize, qrOnly))
        last = rows.lastOrNull() ?: last
        done = rows.size < pageSize
        val reasons = buildList {
            if (qrOnly) add(SearchMatchReason(SearchMatchReason.Kind.Qr))
            if (folderLikePattern != null || selfieOnly) add(SearchMatchReason(SearchMatchReason.Kind.Folder))
        }
        return MediaSearchPage(rows.map { it.toSearchHit(query, "library-type", reasons) }, done)
    }

    override fun close() {
        done = true
    }
}
