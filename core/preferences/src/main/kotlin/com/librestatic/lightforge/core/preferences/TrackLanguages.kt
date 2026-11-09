package com.librestatic.lightforge.core.preferences

import java.util.Locale

/**
 * Language preferences for a video's audio and subtitle tracks. A preference is a language tag
 * ("en", "pt-BR") or [None]; for audio [None] means "whatever the file marks as default", for
 * subtitles it means "off".
 */
object TrackLanguages {
    const val None = ""

    /** Languages offered by the settings pickers, most common first; other values are still honoured. */
    val Offered: List<String> = listOf(
        "en", "es", "fr", "pt", "it", "de", "nl", "sv", "da", "no", "fi", "pl", "cs", "el", "tr", "ru", "uk",
        "ar", "he", "hi", "th", "vi", "id", "ja", "ko", "zh",
    )

    private val iso3ToIso2: Map<String, String> by lazy {
        val map = HashMap<String, String>()
        Locale.getISOLanguages().forEach { two ->
            runCatching { Locale.forLanguageTag(two).isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { map[it] = two }
        }
        // Bibliographic ISO 639-2/B codes that container formats still use.
        mapOf(
            "fre" to "fr", "ger" to "de", "dut" to "nl", "chi" to "zh", "cze" to "cs", "gre" to "el",
            "ice" to "is", "mac" to "mk", "may" to "ms", "per" to "fa", "rum" to "ro", "slo" to "sk",
            "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "geo" to "ka", "wel" to "cy",
        ).forEach { (three, two) -> map[three] = two }
        map
    }

    /** The two-letter primary language of [tag] ("eng", "en-US" and "EN" all give "en"), or null when unknown. */
    fun primaryLanguage(tag: String?): String? {
        val raw = tag?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-')?.substringBefore('-') ?: return null
        if (raw.isEmpty() || raw == "und" || raw == "zxx" || raw == "mis" || raw == "mul") return null
        return iso3ToIso2[raw] ?: raw.takeIf { it.length == 2 }
    }

    /** Whether a track tagged [trackLanguage] satisfies [preferred]; a region in [preferred] must match too. */
    fun matches(preferred: String, trackLanguage: String?): Boolean {
        if (preferred == None) return false
        val wanted = primaryLanguage(preferred) ?: return false
        if (primaryLanguage(trackLanguage) != wanted) return false
        val wantedRegion = region(preferred) ?: return true
        val trackRegion = region(trackLanguage) ?: return true
        return wantedRegion == trackRegion
    }

    /**
     * The index in [trackLanguages] to use for [preferred], or null when nothing matches. A region-exact
     * match wins over a language-only one; among equals the first track wins.
     */
    fun bestMatch(preferred: String, trackLanguages: List<String?>): Int? {
        val candidates = trackLanguages.indices.filter { matches(preferred, trackLanguages[it]) }
        if (candidates.isEmpty()) return null
        val wantedRegion = region(preferred) ?: return candidates.first()
        return candidates.firstOrNull { region(trackLanguages[it]) == wantedRegion } ?: candidates.first()
    }

    /** Keeps the value stored for a preference sane: blank or unrecognised becomes [None]. */
    fun sanitize(tag: String?): String {
        val language = primaryLanguage(tag) ?: return None
        val region = region(tag)
        return if (region == null) language else "$language-$region"
    }

    private fun region(tag: String?): String? {
        val parts = tag?.trim()?.replace('_', '-')?.split('-').orEmpty()
        return parts.drop(1).firstOrNull { it.length == 2 && it.all(Char::isLetter) }?.uppercase(Locale.ROOT)
    }

    /** Name of [tag] in [locale]'s language ("Español"), or the tag itself when the platform has no name. */
    fun displayName(tag: String, locale: Locale): String {
        val parsed = Locale.forLanguageTag(sanitize(tag).ifEmpty { return tag })
        val name = parsed.getDisplayName(locale)
        return name.takeIf { it.isNotBlank() && it != parsed.toLanguageTag() }
            ?.replaceFirstChar { it.titlecase(locale) } ?: tag
    }
}
