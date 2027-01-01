package com.librestatic.lightforge.core.search

/**
 * The file names a typed search may mean. A photo with exactly that name, with or without its extension and in any
 * case, comes first; then the names that start with it; then every other result in the order it already had.
 */
class FileNameQuery(
    /** The search as typed. */
    raw: String,
    /** The same search without its filters, when it has some ("beach" for "beach 2023"). */
    withoutFilters: String = "",
    /** False when the search has no words of its own ("videos"): then only the whole name counts. */
    private val prefixes: Boolean = true,
    /** Only names where the typed text ends a word: "dog_park.jpg" but not "dogma.jpg" for "dog". */
    private val wholeWords: Boolean = false,
) {
    enum class Match { Exact, Prefix, None }

    val typed: String = raw.trim().removeSurrounding("\"").trim()
    private val typedNormalized = SearchTextNormalizer.normalize(typed)
    private val texts = listOf(typedNormalized, SearchTextNormalizer.normalize(withoutFilters))
        .filter(String::isNotEmpty).distinct()

    /** The texts a name is compared with, to find candidates in the library. */
    val candidates: List<String> = listOf(typed, withoutFilters.trim()).filter(String::isNotEmpty).distinct()
    val searchesPrefixes: Boolean get() = prefixes

    /** True when [name] is the whole search as typed, whatever filters the words were also read as. */
    private fun isTyped(name: String?): Boolean = name != null && typed.isNotEmpty() && isSame(name, typedNormalized, typed)

    fun match(name: String?): Match {
        if (name == null) return Match.None
        if (isTyped(name) || texts.any { isSame(name, it, null) }) return Match.Exact
        if (!prefixes) return Match.None
        val normalized = SearchTextNormalizer.normalize(name)
        val starts = texts.any { text ->
            normalized.startsWith(text) && (!wholeWords || normalized.getOrNull(text.length)?.isLetter() != true)
        }
        return if (starts) Match.Prefix else Match.None
    }

    private fun isSame(name: String, normalized: String, literal: String?): Boolean {
        val stem = name.substringBeforeLast('.', name)
        if (literal != null && (name.equals(literal, ignoreCase = true) || stem.equals(literal, ignoreCase = true))) return true
        return normalized.isNotEmpty() &&
            (SearchTextNormalizer.normalize(name) == normalized || SearchTextNormalizer.normalize(stem) == normalized)
    }
}

/**
 * These hits with the file names [query] asks for on top. [named] are hits found by name in the library: the index
 * hands out its results in pages, so the photo with the exact name may not be among the first ones.
 */
fun List<MediaSearchHit>.putFileNamesFirst(query: FileNameQuery, named: List<MediaSearchHit> = emptyList()): List<MediaSearchHit> {
    val namedByKey = named.associateBy { it.key }
    val known = mapTo(HashSet()) { it.key }
    val all = map { hit ->
        namedByKey[hit.key]?.let { hit.copy(reasons = SearchMatchReason.merge(hit.reasons, it.reasons)) } ?: hit
    } + named.filter { it.key !in known }
    // Sorting is stable: hits of the same kind keep their order.
    return all.sortedBy { query.match(it.displayName).ordinal }
}