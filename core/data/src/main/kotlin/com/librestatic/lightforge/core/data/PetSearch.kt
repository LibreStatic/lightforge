package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.AnnotationDao
import com.librestatic.lightforge.core.database.LibraryDao
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.MediaSearchPage
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchResultCursor
import com.librestatic.lightforge.core.search.SearchTextNormalizer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Items that only carry the word in their own text; far beyond what a library plausibly holds. */
private const val WordMatchLimit = 1_000
private const val SnippetLead = 24
private const val SnippetTail = 72
private val PlainWord = Regex("[a-z]+")

/**
 * The library items that may carry one of [words] as a whole word in their tags, description, text found in the
 * photo or file name, visible and not archived, newest first. [wordMatchReasons] has the final say per item.
 */
internal fun wholeWordQuery(words: List<String>, limit: Int): SimpleSQLiteQuery {
    val args = mutableListOf<Any?>()
    // The normalized texts keep "-" and "_" inside words, so both count as a gap here.
    fun padded(column: String) = "(' '||REPLACE(REPLACE($column,'-',' '),'_',' ')||' ') LIKE ?"
    val matches = words.joinToString(" OR ") { word ->
        args += "% $word %"
        args += "% $word %"
        args += "% $word %"
        args += "*[^a-z]$word[^a-z]*"
        "EXISTS (SELECT 1 FROM media_tags t WHERE t.volumeName=m.volumeName AND t.mediaStoreId=m.mediaStoreId AND ${padded("t.tag")}) OR " +
            "EXISTS (SELECT 1 FROM media_annotations a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId AND ${padded("a.searchText")}) OR " +
            "EXISTS (SELECT 1 FROM media_ocr o WHERE o.volumeName=m.volumeName AND o.mediaStoreId=m.mediaStoreId AND ${padded("o.normalizedText")}) OR " +
            "(' '||LOWER(COALESCE(m.displayName,''))||' ') GLOB ?"
    }
    return SimpleSQLiteQuery(
        "SELECT m.* FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 " +
            "AND NOT EXISTS (SELECT 1 FROM archived_media x WHERE x.volumeName=m.volumeName AND x.mediaStoreId=m.mediaStoreId) " +
            "AND ($matches) ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT $limit",
        args.toTypedArray(),
    )
}

private fun String.wordsOf(digitsBelong: Boolean): List<String> =
    SearchTextNormalizer.normalize(this).split(Regex(if (digitsBelong) "[^\\p{L}\\p{N}]+" else "[^\\p{L}]+"))

/**
 * Why an item carries one of [words] (normalized) as a whole word: its [tags], [description], file [displayName]
 * (without its extension, where digits often follow the word) or the [ocrText] found in it, shown around the match.
 */
internal fun wordMatchReasons(
    words: Collection<String>,
    displayName: String?,
    tags: Collection<String>,
    description: String?,
    ocrText: String?,
): List<SearchMatchReason> {
    fun String.has(digitsBelong: Boolean = true) = wordsOf(digitsBelong).any { it in words }
    val reasons = mutableListOf<SearchMatchReason>()
    if (tags.any { it.has() }) reasons += SearchMatchReason(SearchMatchReason.Kind.Tag)
    if (description?.has() == true) reasons += SearchMatchReason(SearchMatchReason.Kind.Description)
    if (displayName?.substringBeforeLast('.')?.has(digitsBelong = false) == true) {
        reasons += SearchMatchReason(SearchMatchReason.Kind.Name)
    }
    if (ocrText != null) {
        SearchMatchReason.highlightRanges(ocrText, words.toList())
            .firstOrNull { SearchTextNormalizer.normalize(ocrText.substring(it)) in words }
            ?.let { found ->
                val from = (found.first - SnippetLead).coerceAtLeast(0)
                val to = (found.last + 1 + SnippetTail).coerceAtMost(ocrText.length)
                reasons += SearchMatchReason(
                    SearchMatchReason.Kind.Ocr,
                    ocrText.substring(from, to).map { if (it.isWhitespace()) ' ' else it }.joinToString(""),
                    listOf(found.first - from..found.last - from),
                )
            }
    }
    return SearchMatchReason.merge(reasons)
}

/**
 * The items among [hits] whose own tags, description, file name or text found in the photo say one of [words].
 * The person's word for a photo counts for more than what the recogniser made of it.
 */
suspend fun keysSayingAnyOf(
    words: Collection<String>,
    hits: List<MediaSearchHit>,
    dao: LibraryDao,
    annotations: AnnotationDao,
): Set<MediaKey> {
    if (words.isEmpty() || hits.isEmpty()) return emptySet()
    val keys = hits.map { it.key }
    val tags = annotations.tagsOfKeys(keys).groupBy({ MediaKey(it.volumeName, it.mediaStoreId) }, { it.tag })
    val texts = annotations.annotationsOfKeys(keys).associate { MediaKey(it.volumeName, it.mediaStoreId) to it.searchText }
    return hits.filter { hit ->
        wordMatchReasons(
            words, hit.displayName, tags[hit.key].orEmpty(), texts[hit.key],
            dao.ocr(hit.key.volumeName, hit.key.mediaStoreId)?.rawText,
        ).isNotEmpty()
    }.mapTo(HashSet()) { it.key }
}

/**
 * A search for one kind of pet. It lists the photos the recogniser labelled [canonicalLabel], the same ones the
 * Collections tile counts, and then the items whose own text says one of [words]. It never guesses from how a
 * photo looks, so an empty result means none was found. Empty [words] list the collection alone.
 */
class PetSearchCursor(
    private val dao: LibraryDao,
    private val annotations: AnnotationDao,
    private val query: String,
    private val canonicalLabel: String,
    words: Collection<String>,
    private val pageSize: Int = 100,
) : SearchResultCursor {
    // Only plain letters reach the GLOB pattern, where other characters would be wildcards.
    private val words = words.filter(PlainWord::matches)
    private val seen = HashSet<MediaKey>()
    /** The last row read. A count of rows would skip photos when some of those already read leave the list. */
    private var last: MediaItemEntity? = null
    @Volatile private var done = false
    /** The grid and the viewer read pages of the same search, sometimes at the same time. */
    private val reading = Mutex()

    override suspend fun nextPage(): MediaSearchPage = reading.withLock {
        if (done) return MediaSearchPage(emptyList(), true)
        val after = last
        val sort = after?.timelineSortMillis ?: Long.MAX_VALUE
        val id = after?.mediaStoreId ?: Long.MAX_VALUE
        val volume = after?.volumeName.orEmpty()
        val rows = (dao.labeledMediaAfter(canonicalLabel, sort, id, volume, pageSize) +
            dao.labeledServerMediaAfter(canonicalLabel, sort, id, volume, pageSize))
            .sortedWith(NewestFirst).take(pageSize)
        val recognised = rows
            .map { it.toSearchHit(query, "pet-$canonicalLabel", listOf(SearchMatchReason(SearchMatchReason.Kind.Tag))) }
            .filter { it.key !in seen }
        val terminal = rows.size < pageSize
        val hits = if (terminal) recognised + wordHits(seen + recognised.map { it.key }) else recognised
        // Only now: a read cut short is repeated from the same place.
        last = rows.lastOrNull() ?: after
        hits.mapTo(seen) { it.key }
        if (terminal) done = true
        MediaSearchPage(hits, terminal)
    }

    private suspend fun wordHits(listed: Set<MediaKey>): List<MediaSearchHit> {
        if (words.isEmpty()) return emptyList()
        val rows = dao.rawSelectionPage(wholeWordQuery(words, WordMatchLimit))
            .filter { MediaKey(it.volumeName, it.mediaStoreId) !in listed }
        if (rows.isEmpty()) return emptyList()
        val keys = rows.map { MediaKey(it.volumeName, it.mediaStoreId) }
        val tags = annotations.tagsOfKeys(keys).groupBy({ MediaKey(it.volumeName, it.mediaStoreId) }, { it.tag })
        val texts = annotations.annotationsOfKeys(keys).associate { MediaKey(it.volumeName, it.mediaStoreId) to it.searchText }
        return rows.mapNotNull { row ->
            val key = MediaKey(row.volumeName, row.mediaStoreId)
            val reasons = wordMatchReasons(
                words, row.displayName, tags[key].orEmpty(), texts[key], dao.ocr(row.volumeName, row.mediaStoreId)?.rawText,
            )
            if (reasons.isEmpty()) null else row.toSearchHit(query, "pet-word", reasons)
        }
    }

    override fun close() {
        done = true
    }
}

/** The order in which photos of the device and of servers are read, to put both together. */
internal val NewestFirst = compareByDescending<MediaItemEntity> { it.timelineSortMillis }
    .thenByDescending { it.mediaStoreId }
    .thenByDescending { it.volumeName }
