package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.model.MediaKey

/** What the detector needs from an indexed photo; no pixels, no file access. */
data class BurstCandidate(
    val key: MediaKey,
    val displayName: String?,
    val relativePath: String?,
    val dateTakenMillis: Long?,
    /** Shared id the camera wrote into the file (Apple BurstUUID), when the probe pass found one. */
    val burstId: String? = null,
)

/** One camera burst: [members] are in shooting order and [cover] is one of them. */
data class BurstGroup(val groupKey: String, val members: List<BurstCandidate>, val cover: BurstCandidate)

/**
 * Finds the exact burst a photo belongs to from its file name (Pixel, Motorola, Xiaomi, Samsung, OpenCineCam and generic
 * `_BURSTnnn` names) or a camera-written burst id. A group is never smaller than two photos and never
 * larger than [MaxBurstSize], so it can always be saved as a stack.
 */
object BurstDetector {
    const val MaxBurstSize = 500
    private const val SamsungMaxSpanMillis = 10_000L

    private val pixel = Regex("""^\d{5}IMG_\d{5}_BURST(\d+)(_COVER)?$""", RegexOption.IGNORE_CASE)
    private val bareBurst = Regex("""^BURST(\d{8,})(?:_(\d+))?(_COVER)?$""", RegexOption.IGNORE_CASE)
    private val suffixBurst = Regex("""^(.+?)_?BURST(\d{1,4})(_COVER)?$""", RegexOption.IGNORE_CASE)
    private val samsung = Regex("""^(\d{8}_\d{6})_(\d{3})$""")

    /** OpenCineCam: one id per burst, then the number of the shot. */
    private val openCineCam = Regex(
        """^OCC_([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})_(\d{2,4})$""", RegexOption.IGNORE_CASE,
    )

    private class Parsed(val candidate: BurstCandidate, val key: String, val order: Long, val isCover: Boolean)

    /** True when the name alone could belong to a burst; used to skip everything else cheaply. */
    fun mightBeBurst(displayName: String?): Boolean {
        val stem = stem(displayName ?: return false)
        return stem.contains("burst", ignoreCase = true) || samsung.matches(stem) || openCineCam.matches(stem)
    }

    fun detect(candidates: List<BurstCandidate>): List<BurstGroup> {
        val byKey = LinkedHashMap<String, MutableList<Parsed>>()
        for (candidate in candidates) {
            val parsed = parse(candidate) ?: continue
            byKey.getOrPut(parsed.key) { mutableListOf() } += parsed
        }
        val groups = ArrayList<BurstGroup>()
        for ((key, parsedMembers) in byKey) {
            // A single shot saved as both RAW and JPEG shares its number, and is not a burst.
            if (key.startsWith("occ|") && parsedMembers.distinctBy { it.order }.size < 2) continue
            val ordered = parsedMembers.sortedWith(compareBy({ it.order }, { it.candidate.displayName }, { it.candidate.key.mediaStoreId }))
            val runs = if (key.startsWith("samsung|")) samsungRuns(ordered) else listOf(ordered)
            for (run in runs) {
                run.chunked(MaxBurstSize).forEachIndexed { index, chunk ->
                    if (chunk.size < 2) return@forEachIndexed
                    val groupKey = if (index == 0) key else "$key#$index"
                    val cover = (chunk.firstOrNull { it.isCover } ?: chunk.first()).candidate
                    groups += BurstGroup(groupKey, chunk.map { it.candidate }, cover)
                }
            }
        }
        return groups
    }

    private fun parse(candidate: BurstCandidate): Parsed? {
        val folder = "${candidate.key.volumeName}|${candidate.relativePath.orEmpty()}"
        candidate.burstId?.takeIf { it.isNotBlank() }?.let {
            return Parsed(candidate, "id|${candidate.key.volumeName}|$it", candidate.dateTakenMillis ?: 0L, false)
        }
        val name = stem(candidate.displayName ?: return null)
        pixel.matchEntire(name)?.let {
            return Parsed(candidate, "pixel|$folder|${it.groupValues[1]}", orderOf(name), it.groupValues[2].isNotEmpty())
        }
        bareBurst.matchEntire(name)?.let {
            val order = it.groupValues[2].toLongOrNull() ?: 0L
            return Parsed(candidate, "burst|$folder|${it.groupValues[1]}", order, it.groupValues[3].isNotEmpty())
        }
        suffixBurst.matchEntire(name)?.let {
            val order = it.groupValues[2].toLong()
            return Parsed(candidate, "burst|$folder|${it.groupValues[1]}", order, it.groupValues[3].isNotEmpty())
        }
        openCineCam.matchEntire(name)?.let {
            return Parsed(candidate, "occ|$folder|${it.groupValues[1].lowercase()}", it.groupValues[2].toLong(), false)
        }
        samsung.matchEntire(name)?.let {
            return Parsed(candidate, "samsung|$folder|${it.groupValues[1]}", it.groupValues[2].toLong(), false)
        }
        return null
    }

    /** Samsung names carry no burst marker, so only consecutive numbers shot within seconds count. */
    private fun samsungRuns(ordered: List<Parsed>): List<List<Parsed>> {
        val runs = ArrayList<List<Parsed>>()
        var current = ArrayList<Parsed>()
        for (item in ordered) {
            val last = current.lastOrNull()
            val contiguous = last == null || item.order == last.order + 1
            val first = current.firstOrNull()?.candidate?.dateTakenMillis
            val taken = item.candidate.dateTakenMillis
            val near = first == null || taken == null || kotlin.math.abs(taken - first) <= SamsungMaxSpanMillis
            if (!(contiguous && near) && current.isNotEmpty()) {
                runs += current
                current = ArrayList()
            }
            current += item
        }
        if (current.isNotEmpty()) runs += current
        return runs
    }

    private fun orderOf(name: String): Long = pixel.matchEntire(name)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    private fun stem(displayName: String): String = displayName.substringBeforeLast('.', displayName)
}
