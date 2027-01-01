package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.data.SmartAlbumRule
import com.librestatic.lightforge.core.data.SmartMediaKind
import com.librestatic.lightforge.core.database.SmartAlbumPersonOption

internal enum class SmartTemplateIcon {
    Screenshots,
    Videos,
    Raw,
    Person,
    Favorites,
}

/**
 * A one-tap starting rule for the smart albums empty state. [nameArg] is the only dynamic part of
 * the localized album name (a person's name) and is already truncated to fit.
 */
internal data class SmartAlbumTemplate(
    val id: String,
    val nameRes: Int,
    val summaryRes: Int,
    val icon: SmartTemplateIcon,
    val rule: SmartAlbumRule,
    val nameArg: String? = null,
)

internal const val SmartTemplateMaxPersonName = 40
internal const val SmartAlbumMaxNameLength = 80

/** Truncates to at most [maxLength] UTF-16 code units without splitting a surrogate pair. */
internal fun truncateUtf16(value: String, maxLength: Int): String {
    if (value.length <= maxLength) return value
    var end = maxLength.coerceAtLeast(0)
    if (
        end > 0 &&
            end < value.length &&
            value[end - 1].isHighSurrogate() &&
            value[end].isLowSurrogate()
    ) end--
    return value.substring(0, end)
}

internal fun smartAlbumTemplates(topPerson: SmartAlbumPersonOption?): List<SmartAlbumTemplate> {
    val personName =
        topPerson?.displayName?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }
    return listOf(
        SmartAlbumTemplate(
            "screenshots-this-month",
            R.string.smart_template_screenshots,
            R.string.smart_template_screenshots_summary,
            SmartTemplateIcon.Screenshots,
            SmartAlbumRule(mediaKind = SmartMediaKind.Screenshot, thisMonth = true),
        ),
        SmartAlbumTemplate(
            "videos-over-minute",
            R.string.smart_template_videos,
            R.string.smart_template_videos_summary,
            SmartTemplateIcon.Videos,
            SmartAlbumRule(mediaKind = SmartMediaKind.Video, minDurationMillis = 60_000L),
        ),
        SmartAlbumTemplate(
            "raw-photos",
            R.string.smart_template_raw,
            R.string.smart_template_raw_summary,
            SmartTemplateIcon.Raw,
            SmartAlbumRule(mediaKind = SmartMediaKind.Raw),
        ),
        if (topPerson != null && personName != null)
            SmartAlbumTemplate(
                "person-${topPerson.clusterId}",
                R.string.smart_template_person,
                R.string.smart_template_person_summary,
                SmartTemplateIcon.Person,
                SmartAlbumRule(
                    personClusterId = topPerson.clusterId,
                    personAlgorithmVersion = topPerson.algorithmVersion,
                ),
                nameArg =
                    truncateUtf16(personName, SmartTemplateMaxPersonName).trim(),
            )
        else
            SmartAlbumTemplate(
                "favorites",
                R.string.smart_template_favorites,
                R.string.smart_template_favorites_summary,
                SmartTemplateIcon.Favorites,
                SmartAlbumRule(favoritesOnly = true),
            ),
    )
}
