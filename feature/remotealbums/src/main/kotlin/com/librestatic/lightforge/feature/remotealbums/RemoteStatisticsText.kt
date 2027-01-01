package com.librestatic.lightforge.feature.remotealbums

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.model.NaturalOrder
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// What the statistics say, apart from how they are drawn: names, colors, numbers and order.

internal enum class ByteUnit(val bytes: Long) { Kilo(1_000), Mega(1_000_000), Giga(1_000_000_000), Tera(1_000_000_000_000) }

internal data class ByteAmount(val value: Double, val unit: ByteUnit, val decimals: Int)

/** Never plain bytes, and never 0 for something that is not. */
internal fun byteAmount(bytes: Long): ByteAmount =
    when {
        bytes <= 0 -> ByteAmount(0.0, ByteUnit.Kilo, 0)
        bytes < 1_000 -> ByteAmount(1.0, ByteUnit.Kilo, 0)
        // Each limit is where the rounded number would reach 1,000 of the unit.
        bytes < 999_500 -> ByteAmount(bytes / 1e3, ByteUnit.Kilo, 0)
        bytes < 99_950_000 -> ByteAmount(bytes / 1e6, ByteUnit.Mega, 1)
        bytes < 999_500_000 -> ByteAmount(bytes / 1e6, ByteUnit.Mega, 0)
        bytes < 999_995_000_000 -> ByteAmount(bytes / 1e9, ByteUnit.Giga, 2)
        else -> ByteAmount(bytes / 1e12, ByteUnit.Tera, 2)
    }

/** The highest line of a graph: 1, 2 or 5 and zeros, so that it does not change with every measure. */
internal fun niceTop(highest: Long): Long {
    var step = 10_000L
    while (true) {
        for (times in longArrayOf(1, 2, 5)) if (step * times >= highest) return step * times
        step *= 10
    }
}

/** Every one of the last [count] days, the oldest first, also the ones with nothing. */
internal fun lastDays(days: List<RemoteDay>, today: LocalDate, count: Int, network: RemoteNetworkKind?): List<Pair<LocalDate, RemoteTraffic>> {
    val known = days.associateBy { it.day }
    return List(count) { index ->
        val day = today.minusDays((count - 1 - index).toLong())
        val found = known[day]
        day to ((if (network == null) found?.traffic else found?.networks?.get(network)) ?: RemoteTraffic())
    }
}

/** When what is shown began to be counted, or null when nothing was. */
internal fun RemoteHistory.sinceOf(network: RemoteNetworkKind?): Long? =
    if (network != null) since[network] else since.filterKeys { it in byNetwork }.values.minOrNull() ?: since.values.minOrNull()

/** The networks that were used, always in the same order. */
internal fun RemoteHistory.usedNetworks(): List<Pair<RemoteNetworkKind, RemoteTraffic>> =
    byNetwork.filterValues { it.total > 0 }.toList().sortedBy { it.first }

internal data class WorkFolder(val folder: RemotePath?, val work: List<RemoteWork>)

internal data class WorkAlbum(val connectionId: String, val albumId: String, val folders: List<WorkFolder>)

/** By album and folder in an order that does not depend on what is going on, so that the rows keep their place. */
internal fun groupWork(work: List<RemoteWork>, servers: List<RemoteProfile>, albums: List<RemoteAlbum>): List<WorkAlbum> {
    val serverPlace = servers.withIndex().associate { it.value.id to it.index }
    val albumPlace = albums.withIndex().associate { it.value.id to it.index }
    return work
        .groupBy { it.connectionId to it.albumId }
        .map { (of, all) ->
            WorkAlbum(
                of.first,
                of.second,
                all.groupBy { it.folder }
                    .map { (folder, rows) -> WorkFolder(folder, rows.sortedBy { it.activity }) }
                    .sortedWith(compareBy(nullsFirst(NaturalOrder)) { it.folder?.toString() }),
            )
        }
        .sortedWith(
            compareBy<WorkAlbum> { serverPlace[it.connectionId] ?: Int.MAX_VALUE }
                .thenBy { albumPlace[it.albumId] ?: Int.MAX_VALUE }
                .thenBy { it.connectionId }
                .thenBy { it.albumId },
        )
}

/** The path below its album, or empty when it is the folder of the album itself. */
internal fun RemotePath.below(album: RemoteAlbum?): String {
    val inside = if (album != null && album.path.contains(this)) segments.drop(album.path.segments.size) else segments
    return inside.joinToString(" / ")
}

/** Numbers, sizes and days as the language of the app writes them. */
internal class StatisticsFormat(private val locale: Locale) {
    private val whole = NumberFormat.getIntegerInstance(locale)
    private val percent = NumberFormat.getPercentInstance(locale)
    private val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    private val dayAndMonth = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale)
    private val fullDay = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    private val weekday = DateTimeFormatter.ofPattern("ccc", locale)
    private val measures =
        List(3) { decimals ->
            val number = android.icu.text.NumberFormat.getInstance(locale)
            number.minimumFractionDigits = decimals
            number.maximumFractionDigits = decimals
            MeasureFormat.getInstance(android.icu.util.ULocale.forLocale(locale), MeasureFormat.FormatWidth.SHORT, number)
        }

    fun size(bytes: Long): String {
        val amount = byteAmount(bytes)
        val unit =
            when (amount.unit) {
                ByteUnit.Kilo -> MeasureUnit.KILOBYTE
                ByteUnit.Mega -> MeasureUnit.MEGABYTE
                ByteUnit.Giga -> MeasureUnit.GIGABYTE
                ByteUnit.Tera -> MeasureUnit.TERABYTE
            }
        return measures[amount.decimals].format(Measure(amount.value, unit))
    }

    fun number(value: Int): String = whole.format(value)

    fun share(part: Long, of: Long): String {
        val share = if (of > 0) part.toDouble() / of else 0.0
        return if (share > 0 && share < 0.01) "<" + percent.format(0.01) else percent.format(share)
    }

    fun date(millis: Long): String = date.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

    fun shortDay(day: LocalDate): String = dayAndMonth.format(day)

    fun fullDay(day: LocalDate): String = fullDay.format(day)

    fun weekday(day: LocalDate): String = weekday.format(day)
}

@Composable
internal fun rememberStatisticsFormat(): StatisticsFormat {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { StatisticsFormat(locale) }
}

@Composable
internal fun speedText(format: StatisticsFormat, bytes: Long) = stringResource(R.string.remote_statistics_speed, format.size(bytes))

/** For the row that opens the statistics: how much, and since when. */
@Composable
internal fun statisticsSummary(history: RemoteHistory?): String? {
    if (history == null) return null
    val since = history.sinceOf(null)
    val total = history.traffic.total
    if (total == 0L || since == null) return stringResource(R.string.remote_statistics_empty)
    val format = rememberStatisticsFormat()
    return stringResource(R.string.remote_statistics_summary, format.size(total), format.date(since))
}

internal val RemoteNetworkKind.label: Int
    get() =
        when (this) {
            RemoteNetworkKind.Wifi -> R.string.remote_albums_wifi
            RemoteNetworkKind.Mobile -> R.string.remote_albums_mobile
            RemoteNetworkKind.Roaming -> R.string.remote_net_roaming
            RemoteNetworkKind.Ethernet -> R.string.remote_statistics_ethernet
            RemoteNetworkKind.Other -> R.string.remote_statistics_other_network
        }

internal val RemoteActivity.nowLabel: Int
    get() =
        when (this) {
            RemoteActivity.Folders -> R.string.remote_statistics_now_folders
            RemoteActivity.Thumbnails -> R.string.remote_statistics_now_thumbnails
            RemoteActivity.Details -> R.string.remote_statistics_now_details
            RemoteActivity.Photos -> R.string.remote_statistics_now_photos
            RemoteActivity.Videos -> R.string.remote_statistics_now_videos
            RemoteActivity.VideoStarts -> R.string.remote_statistics_now_video_starts
            RemoteActivity.Downloads -> R.string.remote_statistics_now_downloads
            RemoteActivity.Changes -> R.string.remote_statistics_now_changes
            RemoteActivity.Search -> R.string.remote_statistics_now_search
            RemoteActivity.Backups -> R.string.remote_statistics_now_backups
            RemoteActivity.Other -> R.string.remote_statistics_now_other
        }

internal val RemoteActivity.kindLabel: Int
    get() =
        when (this) {
            RemoteActivity.Folders -> R.string.remote_statistics_kind_folders
            RemoteActivity.Thumbnails -> R.string.remote_statistics_kind_thumbnails
            RemoteActivity.Details -> R.string.remote_statistics_kind_details
            RemoteActivity.Photos -> R.string.remote_statistics_kind_photos
            RemoteActivity.Videos -> R.string.remote_statistics_kind_videos
            RemoteActivity.VideoStarts -> R.string.remote_statistics_kind_video_starts
            RemoteActivity.Downloads -> R.string.remote_statistics_kind_downloads
            RemoteActivity.Changes -> R.string.remote_statistics_kind_changes
            RemoteActivity.Search -> R.string.remote_statistics_kind_search
            RemoteActivity.Backups -> R.string.remote_statistics_kind_backups
            RemoteActivity.Other -> R.string.remote_statistics_kind_other
        }

internal val RemoteActivity.icon: ImageVector
    get() =
        when (this) {
            RemoteActivity.Folders -> GalleryIcons.Folder
            RemoteActivity.Thumbnails -> GalleryIcons.GridView
            RemoteActivity.Details -> GalleryIcons.Info
            RemoteActivity.Photos -> GalleryIcons.Photo
            RemoteActivity.Videos -> GalleryIcons.Play
            RemoteActivity.VideoStarts -> GalleryIcons.Video
            RemoteActivity.Downloads -> GalleryIcons.Download
            RemoteActivity.Changes -> GalleryIcons.DriveFileMove
            RemoteActivity.Search -> GalleryIcons.Search
            RemoteActivity.Backups -> GalleryIcons.Archive
            RemoteActivity.Other -> GalleryIcons.Link
        }

internal val RemoteWaiting.label: Int
    get() =
        when (this) {
            RemoteWaiting.NetworkNotAllowed -> R.string.remote_statistics_wait_network
            RemoteWaiting.NoSpace -> R.string.remote_statistics_wait_space
            RemoteWaiting.LimitReached -> R.string.remote_statistics_wait_limit
            RemoteWaiting.PersonFirst -> R.string.remote_statistics_wait_person
            RemoteWaiting.NotAnswering -> R.string.remote_statistics_wait_server
        }

/** The order in the bar and in the list. Neighbors were checked for people who see colors differently. */
internal val ActivityOrder =
    listOf(
        RemoteActivity.Thumbnails,
        RemoteActivity.Photos,
        RemoteActivity.Videos,
        RemoteActivity.VideoStarts,
        RemoteActivity.Downloads,
        RemoteActivity.Changes,
        RemoteActivity.Backups,
        RemoteActivity.Folders,
        RemoteActivity.Details,
        RemoteActivity.Search,
        RemoteActivity.Other,
    )

/** One set for light surfaces and one for dark ones; the small kinds share a neutral. Never the only thing that tells them apart. */
@Composable
internal fun activityColor(activity: RemoteActivity): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return when (activity) {
        RemoteActivity.Thumbnails -> if (dark) Color(0xFF338CED) else Color(0xFF257DE0)
        RemoteActivity.Photos -> if (dark) Color(0xFFE76624) else Color(0xFFF47230)
        RemoteActivity.Videos -> if (dark) Color(0xFF00A888) else Color(0xFF00B894)
        RemoteActivity.VideoStarts -> if (dark) Color(0xFFD28E05) else Color(0xFFF2A600)
        RemoteActivity.Downloads -> if (dark) Color(0xFFE24D8B) else Color(0xFFEE7FAC)
        RemoteActivity.Changes -> if (dark) Color(0xFF0AAC23) else Color(0xFF008A17)
        RemoteActivity.Backups -> if (dark) Color(0xFF9887EF) else Color(0xFF6A4CE2)
        RemoteActivity.Folders, RemoteActivity.Details, RemoteActivity.Search, RemoteActivity.Other -> MaterialTheme.colorScheme.outline
    }
}
