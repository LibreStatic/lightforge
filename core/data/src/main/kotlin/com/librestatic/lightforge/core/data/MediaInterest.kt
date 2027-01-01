package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.InterestRow
import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.MediaKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

/** Everything the choice needs from an item once it has been scored. */
data class ScoredMedia(val key: MediaKey, val day: LocalDate, val score: Float, val clusterId: String?)

/**
 * Chooses the photos worth showing larger. Each item gets a score between 0 and 1 from what the analysis on this
 * phone already found: people, pets, places and events in it, how sharp it is, and whether it is a favorite.
 * Then every day features its best ones, spaced out and never two takes of the same shot.
 */
object MediaInterest {
    const val MediumScore = 0.55f
    const val LargeScore = 0.70f

    /** Tiles between two featured photos of the same day. */
    const val Spacing = 8

    /** One featured photo for this many of the day, at most. */
    private const val DayShare = 12
    private const val SmallestDay = 4

    private val Events = setOf(
        "wedding", "bride", "graduation", "christmas", "birthday", "cake", "party", "concert", "fireworks", "bonfire",
        "carnival", "circus", "event", "baby", "team", "sports", "rafting", "surfing", "skiing", "snowboarding", "ferris-wheel",
    )
    private val Places = setOf(
        "beach", "mountain", "lake", "river", "waterfall", "forest", "sunset", "sunrise", "sky", "skyline", "desert", "canyon",
        "cave", "jungle", "garden", "flower", "petal", "park", "castle", "bridge", "tower", "monument", "statue", "ruins",
        "iceberg", "snow", "rainbow", "aurora", "aquarium", "bird", "horse", "butterfly", "wildlife",
    )
    private val Paperwork = setOf("document", "screenshot", "paper", "receipt", "poster", "presentation", "comics", "menu", "barcode", "text")

    /** [averageDetail] is the library's mean sharpness, so the scale of the detector does not matter. */
    fun score(row: InterestRow, averageDetail: Float?): Float {
        if (row.width <= 0 || row.height <= 0 || row.isAnimated) return 0f
        val aspect = row.width.toFloat() / row.height
        if (aspect > MaxAspect || aspect < 1 / MaxAspect || row.screenshotLike()) return 0f
        val labels = parseLabels(row.labels)
        if (labels.any { (name, confidence) -> name in Paperwork && confidence >= 0.5f }) return 0f

        fun best(names: Set<String>) = labels.filterKeys { it in names }.values.maxOrNull()
        val faces = row.faceCount ?: 0
        val people = if (faces == 0) 0f else 0.30f + 0.20f * (row.faceQuality ?: 0f) +
            0.10f * ((faces - 1).coerceAtMost(3) / 3f) +
            0.10f * ((row.faceArea ?: 0L) / 1_000_000f / 0.12f).coerceAtMost(1f)
        val subject = maxOf(
            people,
            best(setOf("dog", "cat"))?.let { 0.35f + 0.25f * it } ?: 0f,
            best(Events)?.let { 0.30f + 0.25f * it } ?: 0f,
            best(Places)?.let { 0.22f + 0.25f * it } ?: 0f,
            best(setOf("food"))?.let { 0.12f + 0.20f * it } ?: 0f,
        )
        val detail = row.blurScore
        val sharpness = if (detail == null || averageDetail == null || averageDetail <= 0f) 0f
        else 0.20f * (2f * detail / (detail + averageDetail) - 1f)
        val taken = if (row.relativePath.orEmpty().startsWith("DCIM/", ignoreCase = true)) 0.08f else 0f
        val small = if (row.width.toLong() * row.height < SmallPixels) -0.15f else 0f
        val favorite = if (row.isFavorite) FavoriteScore else 0f
        return (subject + sharpness + taken + small + favorite).coerceIn(0f, 1f)
    }

    /** [items] in timeline order; days may be split only by the caller's paging, never by this function. */
    fun choose(items: List<ScoredMedia>): Map<MediaKey, FeaturedSize> {
        val result = LinkedHashMap<MediaKey, FeaturedSize>()
        var start = 0
        while (start < items.size) {
            var end = start + 1
            while (end < items.size && items[end].day == items[start].day) end++
            chooseDay(items.subList(start, end), result)
            start = end
        }
        return result
    }

    private fun chooseDay(day: List<ScoredMedia>, result: MutableMap<MediaKey, FeaturedSize>) {
        if (day.size < SmallestDay) return
        val limit = ceil(day.size / DayShare.toFloat()).toInt()
        val picked = ArrayList<Int>()
        for (index in day.indices.filter { day[it].score >= MediumScore }.sortedByDescending { day[it].score }) {
            if (picked.size == limit) break
            val item = day[index]
            val near = picked.any { kotlin.math.abs(it - index) < Spacing }
            val sameShot = item.clusterId != null && picked.any { day[it].clusterId == item.clusterId }
            if (near || sameShot) continue
            picked += index
            result[item.key] = if (item.score >= LargeScore) FeaturedSize.Large else FeaturedSize.Medium
        }
    }

    private fun parseLabels(text: String?): Map<String, Float> = text?.split(',').orEmpty().mapNotNull { pair ->
        val at = pair.lastIndexOf(':')
        if (at <= 0) null else pair.substring(at + 1).toFloatOrNull()?.let { pair.substring(0, at) to it }
    }.toMap()

    private fun InterestRow.screenshotLike() = isScreenshotOrScan(bucketDisplayName, relativePath, displayName)

    private const val MaxAspect = 2.4f
    private const val SmallPixels = 1_500_000L
    /** Enough on its own together with any recognised subject, not for a favorite the analysis knows nothing about. */
    private const val FavoriteScore = 0.35f
}

/** Reads the library in pages and returns the photos to show larger. */
suspend fun featuredMedia(database: GalleryDatabase, zone: ZoneId = ZoneId.systemDefault()): Map<MediaKey, FeaturedSize> {
    val dao = database.libraryDao()
    val average = dao.averageDetail()
    val scored = ArrayList<ScoredMedia>()
    while (true) {
        val page = dao.interestPage(FeaturedPage, scored.size)
        page.mapTo(scored) { row ->
            ScoredMedia(
                MediaKey(row.volumeName, row.mediaStoreId),
                Instant.ofEpochMilli(row.timelineSortMillis).atZone(zone).toLocalDate(),
                MediaInterest.score(row, average),
                row.clusterId,
            )
        }
        if (page.size < FeaturedPage) return MediaInterest.choose(scored)
    }
}

private const val FeaturedPage = 2_000
