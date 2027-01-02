package com.librestatic.lightforge.feature.collections

/** What a segment of the storage chart counts; the order is the order of the bar and the legend. */
enum class StorageKind { Photos, Videos, Screenshots, Raw, Documents, Trash }

data class StorageSegmentUi(val kind: StorageKind, val bytes: Long, val count: Long)

data class StorageFolderUi(
    val volumeName: String,
    val relativePath: String?,
    val bucketId: Long?,
    val name: String?,
    val bytes: Long,
    val count: Long,
) {
    /** Only a MediaStore bucket can be opened as an album; without one the row is information only. */
    val openable: Boolean get() = bucketId != null
}

/** Library size by type and the biggest folders. Empty segments hide the card. */
data class StorageBreakdownUi(
    val segments: List<StorageSegmentUi> = emptyList(),
    val folders: List<StorageFolderUi> = emptyList(),
    /** Whole device, from StorageStatsManager; null when the platform did not answer. */
    val deviceTotalBytes: Long? = null,
    val deviceUsedBytes: Long? = null,
) {
    val libraryBytes: Long get() = segments.sumOf { it.bytes }
}

/** Whole-number percentages of [bytes] that add up to exactly 100 (largest remainder); all 0 for no bytes. */
fun storagePercents(bytes: List<Long>): List<Int> {
    val total = bytes.sumOf { it.coerceAtLeast(0) }
    if (total <= 0L) return bytes.map { 0 }
    val floors = bytes.map { (it.coerceAtLeast(0) * 100 / total).toInt() }.toMutableList()
    val remainders = bytes.map { it.coerceAtLeast(0) * 100 % total }
    val order = bytes.indices.sortedWith(compareByDescending<Int> { remainders[it] }.thenBy { it })
    repeat(100 - floors.sum()) { floors[order[it]]++ }
    return floors
}

/**
 * Bar widths: proportional to the bytes, but a non-empty segment never gets thinner than
 * [minShare] of the bar so a tiny category stays visible. Empty segments get 0 (not drawn).
 */
fun storageBarWeights(bytes: List<Long>, minShare: Float = 0.02f): List<Float> {
    val total = bytes.sumOf { it.coerceAtLeast(0) }
    if (total <= 0L) return bytes.map { 0f }
    val shares = bytes.map { it.coerceAtLeast(0).toFloat() / total }
    val small = shares.indices.filter { shares[it] > 0f && shares[it] < minShare }
    if (small.isEmpty()) return shares
    // The padding the tiny segments gain is taken from the others in proportion to their size.
    val others = shares.indices.filter { shares[it] >= minShare }
    val otherTotal = others.sumOf { shares[it].toDouble() }.toFloat()
    val remaining = 1f - small.size * minShare
    return shares.indices.map {
        when (it) {
            in small -> minShare
            in others -> shares[it] / otherTotal * remaining
            else -> 0f
        }
    }
}

/** Share of the biggest folder, 0..1, for the proportional bars of the folder list. */
fun storageFolderFractions(bytes: List<Long>): List<Float> {
    val max = bytes.maxOrNull()?.takeIf { it > 0 } ?: return bytes.map { 0f }
    return bytes.map { (it.coerceAtLeast(0).toFloat() / max) }
}
