package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.LibraryDao
import com.librestatic.lightforge.core.search.FileNameQuery
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.ParsedSearchQuery
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.putFileNamesFirst
import java.text.Normalizer

/** More than a screenful of names that start alike; the index supplies the rest. */
private const val NameMatchLimit = 200

/** The file names [parsed] may mean, as typed and without the words that were read as filters. */
fun fileNameQueryOf(parsed: ParsedSearchQuery): FileNameQuery = FileNameQuery(
    raw = parsed.original,
    withoutFilters = if (parsed.hasFilters) parsed.normalizedTerms.joinToString(" ") else "",
    prefixes = parsed.normalizedTerms.isNotEmpty(),
)

private val ParsedSearchQuery.hasFilters: Boolean
    get() = ':' in original || kind != null || favoriteOnly || fromMillisInclusive != null || toMillisExclusive != null

/**
 * The visible photos and videos whose file name [names] asks for, exact names first and then the newest. The filters of
 * [parsed] apply, except to a file named exactly like the whole search: "Summer 2023.jpg" is found by "summer 2023"
 * whatever its date. A person filter finds none, because names say nothing about who is in the photo.
 */
suspend fun fileNameHits(dao: LibraryDao, names: FileNameQuery, parsed: ParsedSearchQuery?): List<MediaSearchHit> {
    if (names.candidates.isEmpty() || parsed?.personIds?.isNotEmpty() == true) return emptyList()
    val filter = parsed?.let(::annotationTextFilterOf) ?: LibraryAnnotationFilter.None
    return dao.rawSelectionPage(fileNameQuery(names, filter, NameMatchLimit))
        .map { it.toSearchHit(names.typed, "file-name", listOf(SearchMatchReason(SearchMatchReason.Kind.Name))) }
        .filter { names.match(it.displayName) != FileNameQuery.Match.None }
}

/** Finds a superset of the wanted names: LIKE knows neither accents nor the case of other alphabets. */
internal fun fileNameQuery(names: FileNameQuery, filter: LibraryAnnotationFilter, limit: Int): SimpleSQLiteQuery {
    val args = mutableListOf<Any?>()
    fun like(patterns: List<String>) = patterns.joinToString(" OR ", "(", ")") {
        args += it
        "m.displayName LIKE ? ESCAPE '\\'"
    }
    fun exact(text: String) = likeName(text).let { listOf(it, "$it.%") }
    val sql = buildString {
        append("SELECT m.* FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 ")
        append("AND NOT EXISTS (SELECT 1 FROM archived_media a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId) AND (")
        append(like(exact(names.typed))).append(" OR (")
        append(like(names.candidates.flatMap { if (names.searchesPrefixes) listOf(likeName(it) + "%") else exact(it) }))
        if (filter.mediaType != null) {
            append(" AND m.mediaType=?")
            args += filter.mediaType
        }
        if (filter.favoriteOnly) append(" AND m.isFavorite=1")
        filter.fromMillisInclusive?.let { append(" AND m.timelineSortMillis>=?"); args += it }
        filter.toMillisExclusive?.let { append(" AND m.timelineSortMillis<?"); args += it }
        append(")) ORDER BY CASE WHEN ").append(like(names.candidates.flatMap(::exact)))
        append(" THEN 0 ELSE 1 END, m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT ").append(limit)
    }
    return SimpleSQLiteQuery(sql, args.toTypedArray())
}

/** A letter with an accent or a case SQLite cannot fold matches any one character; spaces and signs match any gap. */
private fun likeName(text: String): String = buildString {
    Normalizer.normalize(text, Normalizer.Form.NFC).forEach { char ->
        when {
            char == '_' -> append("\\_")
            char == '-' || char == '.' -> append(char)
            !char.isLetterOrDigit() -> if (!endsWith("%")) append('%')
            char.code < 128 || char.lowercaseChar() == char.uppercaseChar() -> append(char)
            else -> append('_')
        }
    }
}

/**
 * These hits with the file names [names] asks for on top, the ones they do not hold yet included. [scope] drops the
 * added photos that a filter of the search leaves out (a folder, a tag).
 */
suspend fun List<MediaSearchHit>.withFileNamesFirst(
    dao: LibraryDao?,
    names: FileNameQuery,
    parsed: ParsedSearchQuery? = null,
    scope: (suspend (List<MediaSearchHit>) -> List<MediaSearchHit>)? = null,
): List<MediaSearchHit> {
    val named = dao?.let { fileNameHits(it, names, parsed) }.orEmpty()
    return putFileNamesFirst(names, if (named.isEmpty()) named else scope?.invoke(named) ?: named)
}
