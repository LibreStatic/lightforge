package com.librestatic.lightforge.feature.photos

import androidx.paging.compose.LazyPagingItems
import androidx.paging.LoadState
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.ZoneId

/** What the handle of a long list says: where in the list it is, by what the list is in order of. */
class GridScrollLabels internal constructor(private val dates: (Long) -> String, private val sizes: (Long) -> String) {
    fun date(epochMillis: Long): String? = if (epochMillis > 0) dates(epochMillis) else null

    fun size(bytes: Long): String = sizes(bytes)

    fun name(name: String): String = scrollLabelOf(name)
}

@Composable
fun rememberGridScrollLabels(): GridScrollLabels {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(context, locale) {
        val zone = ZoneId.systemDefault()
        GridScrollLabels(
            dates = { millis ->
                val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()
                formatScrubberMonth(day, locale) { DateFormat.getBestDateTimePattern(locale, it) }
            },
            sizes = { Formatter.formatShortFileSize(context, it) },
        )
    }
}

/** The number a name begins with, or its first two letters. */
internal fun scrollLabelOf(name: String): String {
    val start = name.trimStart()
    if (start.isEmpty()) return ""
    if (start[0].isDigit()) return start.takeWhile { it.isDigit() }.take(6)
    // Not half of an emoji or of a letter that takes two places.
    val end = start.offsetByCodePoints(0, minOf(2, start.codePointCount(0, start.length)))
    return start.substring(0, end).trimEnd().replaceFirstChar { it.titlecase() }
}

/** Whether the list has all its places, with or without what goes in them: only then can the handle go to any of them. */
fun LazyPagingItems<*>.hasEveryPlace(): Boolean {
    val whole = loadState.append.endOfPaginationReached && loadState.prepend.endOfPaginationReached
    return loadState.refresh is LoadState.NotLoading && (whole || itemSnapshotList.run { placeholdersBefore + placeholdersAfter > 0 })
}
