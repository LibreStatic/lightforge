package com.librestatic.lightforge.feature.semanticsearch

/**
 * How alike a photo and the searched words must be to count as a match.
 *
 * A text and a photo score well above zero even when they have nothing in common, and each model has its own
 * range, so one low limit for all let nearly every photo through. The numbers come from running the shipped
 * packages over photos with known content (docs/evidence/own-sync-offline-packs has the reference scores):
 * unrelated photos average 0.29 on tinyclip-balanced and 0.16 on tinyclip-quality, while true matches start
 * near 0.31 and 0.19. A longer query scores lower for everything, so it gets a lower limit. The distance to the
 * best photo then drops the tail when something in the library clearly matches.
 */
internal object SemanticCutoff {
    private data class Limits(val oneWord: Float, val phrase: Float, val belowBest: Float)

    private val byModel = mapOf(
        "tinyclip-balanced" to Limits(oneWord = 0.31f, phrase = 0.29f, belowBest = 0.06f),
        "tinyclip-quality" to Limits(oneWord = 0.19f, phrase = 0.17f, belowBest = 0.08f),
    )

    /** A model without measured limits keeps the old permissive one. */
    private val unknownModel = Limits(oneWord = 0.16f, phrase = 0.16f, belowBest = 0.10f)

    /** The lowest score that still matches, given the [best] one found; above [best] when nothing matches. */
    fun minimum(modelId: String, query: String, best: Float): Float {
        val limits = byModel[modelId] ?: unknownModel
        val words = query.split(Whitespace).count { word -> word.any(Char::isLetterOrDigit) }
        val floor = if (words > 1) limits.phrase else limits.oneWord
        return maxOf(floor, best - limits.belowBest)
    }

    /** Keeps the matches of [scored], best first. */
    fun <T> matches(modelId: String, query: String, scored: List<Pair<T, Float>>): List<Pair<T, Float>> {
        val ranked = scored.sortedByDescending { it.second }
        val best = ranked.firstOrNull()?.second ?: return emptyList()
        val minimum = minimum(modelId, query, best)
        return ranked.takeWhile { it.second >= minimum }
    }

    private val Whitespace = Regex("\\s+")
}
