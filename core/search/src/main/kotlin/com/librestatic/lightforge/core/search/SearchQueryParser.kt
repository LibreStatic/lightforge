package com.librestatic.lightforge.core.search

import com.librestatic.lightforge.core.model.MediaKind
import java.text.Normalizer
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.Locale

data class ParsedSearchQuery(
    val original: String,
    val normalizedTerms: List<String>,
    val kind: MediaKind? = null,
    /**
     * For each term of [normalizedTerms] that is a category's name ("beach"), the words typed for it ("playa").
     * Photo text, tags and descriptions say the typed word, so either one matches.
     */
    val typedWords: Map<String, Set<String>> = emptyMap(),
    val favoriteOnly: Boolean = false,
    val personIds: List<String> = emptyList(),
    val fromMillisInclusive: Long? = null,
    val toMillisExclusive: Long? = null,
    /**
     * Scopes the search to a folder and everything below it: `in:Pictures/Trip` or `in:"Pictures/My Trip"`.
     * Stored as the MediaStore-style relative path with a trailing slash, without the volume.
     */
    val folderPath: String? = null,
    /** `type:raw`: only camera RAW files, judged by `RawFormats.isRaw` (MIME type and extension). */
    val rawOnly: Boolean = false,
    /** `type:selfie`: only media in the library's selfie folders (same rule as the Selfies count). */
    val selfieOnly: Boolean = false,
    /** `has:qr` / `type:qr`: only media with at least one stored QR code or barcode. */
    val hasQr: Boolean = false,
    /** `tag:x` (repeatable, `tag:"two words"`): normalized user tags, all of which an item must carry. */
    val tags: List<String> = emptyList(),
    /** `rating:>=4`: inclusive star range an item's rating (0 when unrated) must fall in; null when unfiltered. */
    val ratingMin: Int? = null,
    val ratingMax: Int? = null,
    /** The natural-language date expression ("last week", "summer 2023") that set the date range, if any. */
    val dateChip: DateChip? = null,
    /** The entries of [normalizedTerms] that were typed in quotes and hold several words: they must appear together, in this order. */
    val phrases: Set<String> = emptySet(),
) {
    val hasAnnotationFilter: Boolean get() = tags.isNotEmpty() || ratingMin != null || ratingMax != null

    val isEmpty: Boolean get() = normalizedTerms.isEmpty() && kind == null && !favoriteOnly &&
        personIds.isEmpty() && fromMillisInclusive == null && toMillisExclusive == null && folderPath == null &&
        !rawOnly && !selfieOnly && !hasQr && !hasAnnotationFilter
}

/**
 * A natural-language date expression recognized in a query. [kind] is the stable [DateMatch.label] key and
 * [sourceText] the raw words consumed, space-joined as typed (used by [removeDateExpression]).
 */
data class DateChip(
    val fromDate: LocalDate,
    val toDateInclusive: LocalDate,
    val kind: String,
    val sourceText: String,
)

/**
 * Removes the words of [chip] (matched whole-word on accent-stripped lowercase, first occurrence, any spacing)
 * from [rawQuery] so the UI chip's X can drop the date filter. The rest of the query is kept as typed.
 */
fun removeDateExpression(rawQuery: String, chip: DateChip): String {
    val wanted = chip.sourceText.split(Regex("\\s+")).filter(String::isNotBlank).map(SearchTextNormalizer::normalize)
    if (wanted.isEmpty()) return rawQuery.trim()
    val tokens = Regex("\\S+").findAll(rawQuery).toList()
    val at = (0..tokens.size - wanted.size).firstOrNull { start ->
        wanted.indices.all { SearchTextNormalizer.normalize(tokens[start + it].value) == wanted[it] }
    } ?: return rawQuery.trim()
    val before = rawQuery.substring(0, tokens[at].range.first).trimEnd()
    val after = rawQuery.substring(tokens[at + wanted.size - 1].range.last + 1).trimStart()
    return listOf(before, after).filter(String::isNotEmpty).joinToString(" ")
}

/**
 * True for a query that is only `type:raw`, `type:selfie` and/or `has:qr` (optionally scoped by `in:`): the
 * library can list every match itself, so the AppSearch index (capped, post-filtered) is skipped.
 * Any free text, kind, favorite, person or date filter keeps the index in charge.
 */
fun isLibraryOnlyTypeQuery(parsed: ParsedSearchQuery): Boolean =
    (parsed.rawOnly || parsed.selfieOnly || parsed.hasQr || parsed.hasAnnotationFilter) && parsed.normalizedTerms.isEmpty() && parsed.kind == null &&
        !parsed.favoriteOnly && parsed.personIds.isEmpty() &&
        parsed.fromMillisInclusive == null && parsed.toMillisExclusive == null

/** Builds the `in:` token for a folder, quoting the path when it has spaces. */
fun folderScopeToken(relativePath: String): String {
    val path = relativePath.trim('/')
    return if (path.any(Char::isWhitespace)) "in:\"$path\"" else "in:$path"
}

object SearchTextNormalizer {
    private val CombiningMarks = Regex("\\p{M}+")
    private val NonWord = Regex("[^\\p{L}\\p{N}_-]+")
    private val Whitespace = Regex("\\s+")

    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(CombiningMarks, "")
        .lowercase(Locale.ROOT)
        .replace(NonWord, " ")
        .replace(Whitespace, " ")
        .trim()

    fun normalizeForIndex(values: List<String>): String = values.asSequence()
        .map(::normalize)
        .filter(String::isNotBlank)
        .distinct()
        .joinToString(" ")
}

/**
 * Words that turn a query into the favorites filter, in every app language, so the localized
 * "Favorites" label can be searched as typed (en, es, pt, fr, de, it).
 */
private val FavoriteTokens = setOf(
    "favorite", "favorites", "favorito", "favoritos", "favori", "favoris",
    "favorit", "favoriten", "preferito", "preferiti",
)

class SearchQueryParser(
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    clock: Clock = Clock.systemDefaultZone(),
    hemisphere: Hemisphere = Hemisphere.North,
    weekStart: DayOfWeek = DayOfWeek.MONDAY,
    /** The app language, so "chat" is a cat only in French (see [SearchVocabulary.resolve]); null accepts all. */
    private val language: String? = null,
) {
    private val naturalDates = NaturalDateParser(clock, zoneId, hemisphere, weekStart)

    fun parse(raw: String): ParsedSearchQuery {
        SearchVocabulary.resolve(raw, language)?.let { concept ->
            return concept.asExactQuery(raw)
        }
        var kind: MediaKind? = null
        var favoriteOnly = false
        var from: Long? = null
        var to: Long? = null
        var folder: String? = null
        var rawOnly = false
        var selfieOnly = false
        var hasQr = false
        val tags = linkedSetOf<String>()
        var ratingMin: Int? = null
        var ratingMax: Int? = null
        val people = linkedSetOf<String>()
        val terms = mutableListOf<String>()
        val typedWords = linkedMapOf<String, MutableSet<String>>()
        val phrases = linkedSetOf<String>()
        val freeText = mutableListOf<FreeTextToken>()

        // A quoted folder keeps its spaces: swap them for a placeholder while the query is split into tokens.
        // Any other quoted words are looked for as written, so "Thursday meeting" is not read as a date.
        val quoted = QuotedText.replace(
            QuotedFolder.replace(raw.trim()) { match ->
                match.groupValues[1] + ":" + match.groupValues[2].replace(' ', SpacePlaceholder)
            },
        ) { match ->
            val phrase = SearchTextNormalizer.normalize(match.groupValues[1])
            terms += phrase
            if (' ' in phrase) phrases += phrase
            " "
        }
        val rawTokens = quoted.split(Whitespace).filter(String::isNotBlank)
        val tokens = rawTokens.map(SearchTextNormalizer::normalize)
        rawTokens.forEachIndexed { position, rawToken ->
            val token = tokens[position]
            val separator = rawToken.indexOf(':')
            val key = if (separator > 0) SearchTextNormalizer.normalize(rawToken.substring(0, separator)) else ""
            val rawValue = if (separator > 0) rawToken.substring(separator + 1) else ""
            val value = SearchTextNormalizer.normalize(rawValue)
            when (key) {
                "tipo", "type", "typ" -> when (value) {
                    "raw" -> rawOnly = true
                    "selfie", "selfies" -> selfieOnly = true
                    "qr" -> hasQr = true
                    else -> kind = parseKind(value) ?: kind
                }
                "has", "tiene", "avec", "com", "hat", "ha" ->
                    if (value == "qr") hasQr = true else terms += token
                "in", "en", "dans", "em" -> parseFolder(rawValue.replace(SpacePlaceholder, ' '))?.let { folder = it }
                "tag", "etiqueta", "etiquette", "etichetta", "marca" ->
                    normalizeTag(rawValue.replace(SpacePlaceholder, ' ')).takeIf(String::isNotEmpty)?.let(tags::add)
                "rating", "estrellas", "stars", "etoiles", "estrelas", "sterne", "stelle" ->
                    parseRating(rawValue)?.let { (low, high) ->
                        ratingMin = maxOf(ratingMin ?: 0, low)
                        ratingMax = minOf(ratingMax ?: MaxRating, high)
                    }
                "persona", "person" -> rawValue.lowercase(Locale.ROOT).validOpaqueId()?.let(people::add)
                "fecha", "date" -> parseDateRange(value)?.let { (start, end) -> from = start; to = end }
                "desde", "from" -> parseDateStart(value)?.let { from = it }
                "hasta", "to" -> parseDateStart(value)?.let {
                    to = java.time.Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate()
                        .plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                }
                else -> when (val concept = SearchVocabulary.resolveWithin(tokens, position, language)) {
                    SearchConcept.Image -> kind = MediaKind.Image
                    SearchConcept.Video -> kind = MediaKind.Video
                    null -> when (token) {
                        in FavoriteTokens -> favoriteOnly = true
                        else -> {
                            freeText += FreeTextToken(position, rawToken, token, terms.size)
                            terms += token
                        }
                    }
                    else -> {
                        val canonical = concept.canonicalTerm
                        if (canonical != null && canonical != token) typedWords.getOrPut(canonical, ::linkedSetOf) += token
                        terms += canonical ?: token
                    }
                }
            }
        }
        val dateChip = if (from == null && to == null) extractNaturalDate(freeText, terms) else null
        if (dateChip != null) {
            from = dateChip.fromDate.startMillis()
            to = dateChip.toDateInclusive.plusDays(1).startMillis()
        }
        return ParsedSearchQuery(
            original = raw,
            normalizedTerms = terms.filter(String::isNotBlank).distinct(),
            typedWords = typedWords,
            kind = kind,
            favoriteOnly = favoriteOnly,
            personIds = people.toList(),
            fromMillisInclusive = from,
            toMillisExclusive = to,
            folderPath = folder,
            rawOnly = rawOnly,
            selfieOnly = selfieOnly,
            hasQr = hasQr,
            tags = tags.toList(),
            ratingMin = ratingMin,
            ratingMax = ratingMax,
            dateChip = dateChip,
            phrases = phrases,
        )
    }

    /** A plain word of the query: its [position] among the raw tokens and its [termIndex] in the term list. */
    private class FreeTextToken(val position: Int, val raw: String, val normalized: String, val termIndex: Int)

    /**
     * Finds the first natural-language date expression among runs of adjacent plain words, removes the words it
     * used from [terms] and describes it. Explicit `date:`/`from:`/`to:` tokens win: the caller skips this then.
     */
    private fun extractNaturalDate(freeText: List<FreeTextToken>, terms: MutableList<String>): DateChip? {
        val runs = mutableListOf<MutableList<FreeTextToken>>()
        freeText.forEach { token ->
            val last = runs.lastOrNull()
            if (last != null && last.last().position == token.position - 1) last += token else runs += mutableListOf(token)
        }
        for (run in runs) {
            val (match, _) = naturalDates.extract(run.map { it.normalized }) ?: continue
            val used = run.subList(match.startToken, match.endTokenExclusive)
            used.map { it.termIndex }.sortedDescending().forEach(terms::removeAt)
            return DateChip(match.fromDate, match.toDateInclusive, match.label, used.joinToString(" ") { it.raw })
        }
        return null
    }


    /** Same key a stored tag gets: diacritic-free, lower-case, single spaces. */
    private fun normalizeTag(value: String): String = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT).replace(Whitespace, " ").trim()

    /** `>=4`, `>4`, `<=2`, `<2`, `=3` or a bare `3` as an inclusive 0..5 range; null when unparsable. */
    private fun parseRating(value: String): Pair<Int, Int>? {
        val match = RatingValue.matchEntire(value.trim()) ?: return null
        val stars = match.groupValues[2].toInt()
        if (stars > MaxRating) return null
        return when (match.groupValues[1]) {
            ">=" -> stars to MaxRating
            ">" -> (stars + 1) to MaxRating
            "<=" -> 0 to stars
            "<" -> 0 to (stars - 1)
            else -> stars to stars
        }
    }

    private fun parseFolder(value: String): String? =
        value.replace('\\', '/').split('/').map(String::trim).filter(String::isNotEmpty)
            .takeIf(List<String>::isNotEmpty)?.joinToString("/", postfix = "/")

    private fun parseKind(value: String) = when (SearchVocabulary.resolve(value)) {
        SearchConcept.Image -> MediaKind.Image
        SearchConcept.Video -> MediaKind.Video
        else -> null
    }

    private fun SearchConcept.asExactQuery(raw: String) = ParsedSearchQuery(
        original = raw,
        normalizedTerms = canonicalTerm?.let(::listOf).orEmpty(),
        typedWords = canonicalTerm?.let { canonical ->
            SearchTextNormalizer.normalize(raw).takeIf { it != canonical }?.let { mapOf(canonical to setOf(it)) }
        }.orEmpty(),
        kind = when (this) {
            SearchConcept.Image -> MediaKind.Image
            SearchConcept.Video -> MediaKind.Video
            else -> null
        },
    )

    private fun parseDateRange(value: String): Pair<Long, Long>? = try {
        when (value.length) {
            4 -> Year.parse(value).let { year ->
                year.atDay(1).startMillis() to year.plusYears(1).atDay(1).startMillis()
            }
            7 -> YearMonth.parse(value).let { month ->
                month.atDay(1).startMillis() to month.plusMonths(1).atDay(1).startMillis()
            }
            10 -> LocalDate.parse(value).let { date ->
                date.startMillis() to date.plusDays(1).startMillis()
            }
            else -> null
        }
    } catch (_: DateTimeParseException) { null }

    private fun parseDateStart(value: String): Long? = try {
        LocalDate.parse(value).startMillis()
    } catch (_: DateTimeParseException) { null }

    private fun LocalDate.startMillis() = atStartOfDay(zoneId).toInstant().toEpochMilli()

    private fun String.validOpaqueId() = takeIf { it.matches(OpaqueId) }

    private companion object {
        val Whitespace = Regex("\\s+")
        val QuotedFolder = Regex("(?i)(?<![\\p{L}\\p{N}])(in|en|dans|em|tag|etiqueta|etiquette|étiquette|etichetta|marca):\\\"([^\\\"]+)\\\"")
        val RatingValue = Regex("(>=|<=|>|<|=)?(\\d{1,2})")
        const val MaxRating = 5
        val QuotedText = Regex("(?<!:)\"([^\"]+)\"")
        const val SpacePlaceholder = '\u0001'
        val OpaqueId = Regex("[a-z0-9_-]{1,100}")
    }
}
