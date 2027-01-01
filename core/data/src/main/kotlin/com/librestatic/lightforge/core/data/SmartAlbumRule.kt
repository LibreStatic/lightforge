package com.librestatic.lightforge.core.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

enum class SmartMediaKind { Photos, Video, Raw, Screenshot, Selfie }

/**
 * All non-null criteria combine with AND. Persisted civil-year boundaries never drift with device
 * timezone.
 */
data class SmartAlbumRule(
    val topic: String? = null,
    val personClusterId: String? = null,
    val personAlgorithmVersion: String? = null,
    val year: Int? = null,
    val zoneId: String = ZoneId.systemDefault().id,
    val favoritesOnly: Boolean = false,
    val mediaKind: SmartMediaKind = SmartMediaKind.Photos,
    val minDurationMillis: Long? = null,
    /** Live current civil month in [zoneId]; resolved when the query is built. */
    val thisMonth: Boolean = false,
) {
    init {
        require(topic == null || (topic.isNotBlank() && topic.length <= 128))
        require((personClusterId == null) == (personAlgorithmVersion == null))
        require(
            personClusterId == null ||
                (personClusterId.isNotBlank() && personClusterId.length <= 200)
        )
        require(
            personAlgorithmVersion == null ||
                (personAlgorithmVersion.isNotBlank() && personAlgorithmVersion.length <= 200)
        )
        require(year == null || year in 1..9998)
        require(minDurationMillis == null || mediaKind == SmartMediaKind.Video)
        require(minDurationMillis == null || minDurationMillis in 1..MaxDurationMillis)
        require(!thisMonth || year == null)
        require(mediaKind != SmartMediaKind.Video || (topic == null && personClusterId == null))
        ZoneId.of(zoneId)
    }

    fun normalized() = copy(topic = topic?.trim()?.lowercase(Locale.ROOT))

    fun bounds(now: Instant = Instant.now()): Pair<Long?, Long?> {
        val zone = ZoneId.of(zoneId)
        return when {
            thisMonth -> {
                val start = now.atZone(zone).toLocalDate().withDayOfMonth(1)
                start.atStartOfDay(zone).toInstant().toEpochMilli() to
                    start.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
            }
            year == null -> null to null
            else ->
                LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli() to
                    LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
    }

    companion object {
        const val MaxDurationMillis = 86_400_000L

        fun normalizeName(name: String): String =
            name.trim().replace(Regex("\\s+"), " ").also {
                require(it.isNotBlank() && it.length <= 80)
            }
    }
}
