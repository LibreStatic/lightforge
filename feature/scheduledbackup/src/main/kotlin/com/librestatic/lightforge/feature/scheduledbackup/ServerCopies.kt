package com.librestatic.lightforge.feature.scheduledbackup

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One photo or video that a backup left on the server. */
data class ServerCopy(
    /** The name on the server, which is unique there. */
    val remoteName: String,
    /** The name the photo had on the phone. */
    val name: String,
    val mediaStoreId: Long,
    val generation: Long,
    val size: Long,
    val savedAt: Long,
    private val withLocation: Boolean = false,
    /** Date the file had on the phone; null for copies made before it was kept. */
    val modifiedSeconds: Long? = null,
) {
    val isVideo: Boolean
        get() = name.substringAfterLast('.', "").lowercase() in VideoExtensions

    /** Same photo in another version: edited later, or sent again with its location. */
    internal val identity: String
        get() = "$mediaStoreId/$name"

    internal val version: Long
        get() = generation * 2 + if (withLocation) 1 else 0

    companion object {
        private val VideoExtensions = setOf("mp4", "mov", "m4v", "3gp", "3g2", "mkv", "webm", "avi", "mts", "m2ts")
        private val Pattern = Regex("(LFL?)-(\\d{1,19})-(\\d{1,19})-(?:(\\d{8}T\\d{6}Z)-)?(.+)")
        private val DateInName = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'")

        /** In UTC, so it reads the same wherever the phone is; null when the date makes no sense. */
        internal fun dateInName(seconds: Long): String? =
            if (seconds !in 1..MaxSeconds) null else DateInName.format(Instant.ofEpochSecond(seconds).atOffset(ZoneOffset.UTC))

        private const val MaxSeconds = 253_402_300_799L // the last second of the year 9999

        /** Null for files that a backup did not put there. */
        fun of(remoteName: String, size: Long, savedAt: Long): ServerCopy? {
            val match = Pattern.matchEntire(remoteName) ?: return null
            val (prefix, id, generation, date, name) = match.destructured
            return ServerCopy(
                remoteName = remoteName,
                name = name,
                mediaStoreId = id.toLongOrNull() ?: return null,
                generation = generation.toLongOrNull() ?: return null,
                size = size,
                savedAt = savedAt,
                withLocation = prefix == "LFL",
                modifiedSeconds =
                    if (date.isEmpty()) null else runCatching { LocalDateTime.parse(date, DateInName).toEpochSecond(ZoneOffset.UTC) }.getOrNull(),
            )
        }
    }
}

/** Everything the server held at the end of one day. */
data class ServerCopyDay(val epochDay: Long, val savedAt: Long, val copies: List<ServerCopy>)

/**
 * One entry per day on which something was copied, newest first. Each one holds all the photos that
 * were on the server by then, in their latest version, so choosing a day brings that moment back.
 */
fun copyDays(copies: List<ServerCopy>, dayOf: (Long) -> Long): List<ServerCopyDay> {
    val latest = LinkedHashMap<String, ServerCopy>()
    return copies
        .sortedBy { it.savedAt }
        .groupBy { dayOf(it.savedAt) }
        .toSortedMap()
        .map { (day, added) ->
            added.forEach { copy ->
                val known = latest[copy.identity]
                if (known == null || copy.version >= known.version) latest[copy.identity] = copy
            }
            ServerCopyDay(day, added.last().savedAt, latest.values.sortedByDescending { it.mediaStoreId })
        }
        .reversed()
}
