package com.librestatic.lightforge.core.search

import java.text.Normalizer

/**
 * Why a search result matched. [Kind] is open to new sources (tag, description and rating are reserved for the
 * metadata search): adding a value only needs a position in [priority] and a label in the UI.
 */
data class SearchMatchReason(
    val kind: Kind,
    /** Text around the match (OCR text), when the source has one. */
    val snippet: String? = null,
    /** Character ranges of [snippet] that matched the query, in snippet coordinates. */
    val highlights: List<IntRange> = emptyList(),
) {
    /** Declared in display priority: the first reason of a hit is the one the tile shows. */
    enum class Kind { Person, Place, Date, Qr, Tag, Description, Rating, Ocr, Name, Album, Folder, Semantic }

    /**
     * The snippet trimmed so its first match starts within [lead] characters, with an ellipsis in front, for
     * places that only show a line or two. Highlights are shifted to the new text.
     */
    fun windowed(lead: Int = 12): SearchMatchReason {
        val text = snippet ?: return this
        val first = highlights.firstOrNull()?.first ?: return this
        if (first <= lead) return this
        var cut = first - lead
        while (cut < first && text[cut].isLetterOrDigit() && text[cut - 1].isLetterOrDigit()) cut++
        val shift = cut - 1
        return copy(snippet = "…" + text.substring(cut), highlights = highlights.filter { it.first >= cut }.map { it.first - shift..it.last - shift })
    }

    companion object {
        /** Reasons of the same [Kind] collapse into one (the first snippet wins); the result follows [Kind] order. */
        fun merge(vararg groups: List<SearchMatchReason>): List<SearchMatchReason> =
            groups.asSequence().flatten()
                .groupBy { it.kind }
                .map { (_, same) -> same.firstOrNull { it.snippet != null } ?: same.first() }
                .sortedBy { it.kind.ordinal }

        /**
         * Maps the AppSearch properties that matched to reasons. [snippetFor] returns the snippet of an OCR match.
         * `normalizedText` is a catch-all copy of the other fields and says nothing on its own.
         */
        fun fromProperties(
            properties: Collection<String>,
            terms: List<String>,
            snippetFor: (String) -> String? = { null },
        ): List<SearchMatchReason> = properties.mapNotNull { property ->
            when (property) {
                MediaSearchSchema.Property.OcrText -> {
                    val snippet = snippetFor(property)?.takeIf(String::isNotBlank)
                    SearchMatchReason(Kind.Ocr, snippet, snippet?.let { highlightRanges(it, terms) }.orEmpty())
                }
                MediaSearchSchema.Property.DisplayName -> SearchMatchReason(Kind.Name)
                MediaSearchSchema.Property.BucketName -> SearchMatchReason(Kind.Album)
                MediaSearchSchema.Property.PersonIds -> SearchMatchReason(Kind.Person)
                MediaSearchSchema.Property.CanonicalLabels -> SearchMatchReason(Kind.Tag)
                else -> null
            }
        }.let { merge(it) }

        /**
         * Ranges of [text] where a [terms] entry (already normalized: lowercase, no accents) starts a word, found
         * without regard to case or accents. Folding keeps the length, so ranges index the original text.
         */
        fun highlightRanges(text: String, terms: List<String>): List<IntRange> {
            val folded = fold(text)
            val found = mutableListOf<IntRange>()
            terms.map(::fold).filter(String::isNotEmpty).distinct().forEach { term ->
                var from = 0
                while (true) {
                    val at = folded.indexOf(term, from)
                    if (at < 0) break
                    val wordStart = at == 0 || !folded[at - 1].isLetterOrDigit()
                    if (wordStart) {
                        var end = at + term.length
                        while (end < folded.length && folded[end].isLetterOrDigit()) end++
                        found += at until end
                    }
                    from = at + 1
                }
            }
            return found.sortedBy { it.first }.fold(mutableListOf()) { merged, range ->
                val last = merged.lastOrNull()
                if (last != null && range.first <= last.last + 1) {
                    merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
                } else merged += range
                merged
            }
        }

        private fun fold(text: String): String = buildString(text.length) {
            text.forEach { char ->
                val base = Normalizer.normalize(char.toString(), Normalizer.Form.NFD).first()
                append(base.lowercaseChar())
            }
        }
    }
}

/** The reason shown on the tile, or null when the source recorded none. */
val List<SearchMatchReason>.primary: SearchMatchReason? get() = firstOrNull()
