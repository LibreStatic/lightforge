package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.TimelineGrouping
import com.librestatic.lightforge.core.model.TimelineIndex
import java.time.LocalDate

/**
 * What the Photos timeline shows. The type chips are multi-select: the set of chosen kinds is shown
 * together, and an empty set (the All chip) shows everything. The app maps it onto the library filter settings.
 */
enum class PhotosFilter {
    All, Photos, Videos, Animated, Raw,

    /** A list of its own in place of the photos, so it is never chosen together with another kind. */
    Audio,
}

/** The chips of a place with photos and videos only. By name, so that a new kind is shown only where it is asked for. */
val PictureFilters: List<PhotosFilter> =
    listOf(PhotosFilter.All, PhotosFilter.Photos, PhotosFilter.Videos, PhotosFilter.Animated, PhotosFilter.Raw)

/** How the Photos timeline is grouped under headers. */
enum class PhotosGrouping { Day, Month, Year, None }

/** How the Photos timeline is ordered. The app maps it onto the library sort setting. */
enum class PhotosSort {
    Newest, Oldest, RecentlyModified, LeastRecentlyModified, Name, NameDescending, NameExact, NameExactDescending,
    Folder, FolderDescending, Largest, Smallest, Random;

    /** Whether the photos follow a date, so they can sit under date headings. */
    val dated: Boolean get() = this == Newest || this == Oldest || this == RecentlyModified || this == LeastRecentlyModified
}

/**
 * Item counts per timeline group (day, month or year) from the timeline's day histogram, so a
 * header can say how many items it holds before its rows are paged in, and the grid knows in which column a day
 * starts when the photos above it are not loaded.
 */
class TimelineGroupCounts(index: TimelineIndex) {
    private val byDay = HashMap<Long, DayRank>()
    private val byMonth = HashMap<Int, Int>()
    private val byYear = HashMap<Int, Int>()

    init {
        var month = Int.MIN_VALUE
        var before = 0
        index.days.forEach { bucket ->
            val date = LocalDate.ofEpochDay(bucket.epochDay)
            val bucketMonth = date.year * 12 + date.monthValue
            if (bucketMonth != month) {
                month = bucketMonth
                before = 0
            }
            byDay.merge(bucket.epochDay, DayRank(before, bucket.count)) { a, b -> DayRank(a.before, a.count + b.count) }
            before += bucket.count
            byMonth.merge(date.year * 12 + date.monthValue - 1, bucket.count, Int::plus)
            byYear.merge(date.year, bucket.count, Int::plus)
        }
    }

    /** Items in the group a header for [epochDay] at [granularity] stands for; null when unknown. */
    fun count(epochDay: Long, granularity: TimelineGrouping): Int? {
        val date = LocalDate.ofEpochDay(epochDay)
        return when (granularity) {
            TimelineGrouping.Day -> byDay[epochDay]?.count
            TimelineGrouping.Month -> byMonth[date.year * 12 + date.monthValue - 1]
            TimelineGrouping.Year -> byYear[date.year]
        }
    }

    /** Where [epochDay] sits among the items of its month, in the order they are shown; null when unknown. */
    fun rank(epochDay: Long): DayRank? = byDay[epochDay]
}
