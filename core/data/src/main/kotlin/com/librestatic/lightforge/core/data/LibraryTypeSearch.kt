package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.AnnotationDao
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
private const val ImageMediaType = 1

/**
 * The user-annotation part of a library search: `tag:` and `rating:` filters and, when [textTerms] is set, the
 * items whose tags or description contain every free-text term (the AppSearch index knows nothing of them).
 * [mediaType], [favoriteOnly] and the date bounds repeat the parsed filters so such a text-only query respects them.
 */
data class LibraryAnnotationFilter(
    val tags: List<String> = emptyList(),
    val ratingMin: Int? = null,
    val ratingMax: Int? = null,
    val textTerms: List<String> = emptyList(),
    /** Other words that satisfy a term of [textTerms]: what was typed when the term is a category's name. */
    val typedWords: Map<String, Set<String>> = emptyMap(),
    val mediaType: Int? = null,
    val favoriteOnly: Boolean = false,
    val fromMillisInclusive: Long? = null,
    val toMillisExclusive: Long? = null,
) {
    companion object {
        val None = LibraryAnnotationFilter()
    }
}

/** The tag and rating filters of [parsed] only; the index judges everything else of the query. */
fun annotationFilterOf(parsed: com.librestatic.lightforge.core.search.ParsedSearchQuery) =
    LibraryAnnotationFilter(tags = parsed.tags, ratingMin = parsed.ratingMin, ratingMax = parsed.ratingMax)

/** Every filter of [parsed] plus its free-text terms, matched against tags and descriptions. */
fun annotationTextFilterOf(parsed: com.librestatic.lightforge.core.search.ParsedSearchQuery) =
    annotationFilterOf(parsed).copy(
        textTerms = parsed.normalizedTerms,
        typedWords = parsed.typedWords,
        mediaType = parsed.kind?.let { if (it == MediaKind.Video) VideoMediaType else ImageMediaType },
        favoriteOnly = parsed.favoriteOnly,
        fromMillisInclusive = parsed.fromMillisInclusive,
        toMillisExclusive = parsed.toMillisExclusive,
    )

/**
 * Why an item matched the annotation part of a search: its [itemTags] (normalized) and [searchText] (normalized
 * description) against [filter]. `tag:` and a free-text term found in a tag give Tag, a term found in the description
 * gives Description, a `rating:` range gives Rating. Empty when [filter] asks for none of them.
 */
fun annotationMatchReasons(filter: LibraryAnnotationFilter, itemTags: Collection<String>, searchText: String?): List<SearchMatchReason> {
    val kinds = mutableListOf<SearchMatchReason>()
    if (filter.tags.isNotEmpty()) kinds += SearchMatchReason(SearchMatchReason.Kind.Tag)
    if (filter.ratingMin != null || filter.ratingMax != null) kinds += SearchMatchReason(SearchMatchReason.Kind.Rating)
    val words = filter.textTerms.flatMap(filter::wordsFor)
    if (words.any { term -> itemTags.any { it.contains(term) } }) kinds += SearchMatchReason(SearchMatchReason.Kind.Tag)
    if (searchText != null && words.any { searchText.contains(it) }) kinds += SearchMatchReason(SearchMatchReason.Kind.Description)
    return SearchMatchReason.merge(kinds)
}

/** Adds the annotation reasons of [filter] to each hit, merged with the reasons it already has. */
suspend fun List<MediaSearchHit>.withAnnotationReasons(filter: LibraryAnnotationFilter, dao: AnnotationDao): List<MediaSearchHit> {
    if (isEmpty() || filter == LibraryAnnotationFilter.None) return this
    val keys = map { it.key }
    val tagsByKey = dao.tagsOfKeys(keys).groupBy({ MediaKey(it.volumeName, it.mediaStoreId) }, { it.tag })
    val textByKey = dao.annotationsOfKeys(keys).associate { MediaKey(it.volumeName, it.mediaStoreId) to it.searchText }
    return map { hit ->
        val reasons = annotationMatchReasons(filter, tagsByKey[hit.key].orEmpty(), textByKey[hit.key])
        if (reasons.isEmpty()) hit else hit.copy(reasons = SearchMatchReason.merge(hit.reasons, reasons))
    }
}

private fun LibraryAnnotationFilter.wordsFor(term: String): List<String> = listOf(term) + typedWords[term].orEmpty()

private fun likeContains(term: String) = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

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
    annotation: LibraryAnnotationFilter = LibraryAnnotationFilter.None,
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
        annotation.tags.forEach { tag ->
            append("AND EXISTS (SELECT 1 FROM media_tags t WHERE t.volumeName=m.volumeName AND t.mediaStoreId=m.mediaStoreId AND t.tag=?) ")
            args += tag
        }
        if (annotation.ratingMin != null || annotation.ratingMax != null) {
            append("AND COALESCE((SELECT a.rating FROM media_annotations a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId),0) BETWEEN ? AND ? ")
            args += annotation.ratingMin ?: 0
            args += annotation.ratingMax ?: 5
        }
        // Every term must match, as itself or as any of its typed words.
        annotation.textTerms.forEach { term ->
            annotation.wordsFor(term).joinTo(this, " OR ", "AND (", ") ") { word ->
                val pattern = likeContains(word)
                args += pattern
                args += pattern
                "EXISTS (SELECT 1 FROM media_tags t WHERE t.volumeName=m.volumeName AND t.mediaStoreId=m.mediaStoreId AND t.tag LIKE ? ESCAPE '\\') " +
                    "OR EXISTS (SELECT 1 FROM media_annotations a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId AND a.searchText LIKE ? ESCAPE '\\')"
            }
        }
        if (annotation.mediaType != null) {
            append("AND m.mediaType=? ")
            args += annotation.mediaType
        }
        if (annotation.favoriteOnly) append("AND m.isFavorite=1 ")
        annotation.fromMillisInclusive?.let { append("AND m.timelineSortMillis>=? "); args += it }
        annotation.toMillisExclusive?.let { append("AND m.timelineSortMillis<? "); args += it }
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
    private val annotation: LibraryAnnotationFilter = LibraryAnnotationFilter.None,
) : SearchResultCursor {
    private var last: MediaItemEntity? = null
    private var done = false

    /** The other filters say nothing about photos of servers. */
    private val isQrCollection =
        qrOnly && !rawOnly && !selfieOnly && folderLikePattern == null && annotation == LibraryAnnotationFilter.None

    override suspend fun nextPage(): MediaSearchPage {
        if (done) return MediaSearchPage(emptyList(), true)
        val device = dao.rawSelectionPage(libraryTypeQuery(rawOnly, selfieOnly, folderLikePattern, last, pageSize, qrOnly, annotation))
        val rows = if (!isQrCollection) device else {
            val servers = dao.serverMediaWithQrAfter(
                last?.timelineSortMillis ?: Long.MAX_VALUE, last?.mediaStoreId ?: Long.MAX_VALUE, last?.volumeName.orEmpty(), pageSize,
            )
            (device + servers).sortedWith(NewestFirst).take(pageSize)
        }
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
