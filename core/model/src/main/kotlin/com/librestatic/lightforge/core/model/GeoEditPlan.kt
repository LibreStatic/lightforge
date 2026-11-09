package com.librestatic.lightforge.core.model

/** What a batch location edit does to every item. */
sealed interface GeoEditMode {
    data class Set(val coordinate: GeoCoordinate) : GeoEditMode

    data object Remove : GeoEditMode
}

data class GeoEditInput(val key: MediaKey, val kind: MediaKind, val mimeType: String, val hasLocation: Boolean)

enum class GeoEditSkipReason { UnsupportedFormat }

/** Where a location edit is stored for one item. */
sealed interface GeoEditTarget {
    /** Embedded in the file's EXIF and the library index. */
    data object Exif : GeoEditTarget

    /** Only the library index changes; the file is never opened (videos). */
    data object IndexOnly : GeoEditTarget

    data class Skip(val reason: GeoEditSkipReason) : GeoEditTarget
}

enum class GeoEditOutcome {
    /** The item had no location and gets one. */
    Added,

    /** The item already had a location that is replaced. */
    Overwritten,

    /** The item's location is removed. */
    Removed,

    /** Removing a location from an item that has none. */
    NotChanged,
}

data class GeoEditItemPlan(val key: MediaKey, val target: GeoEditTarget, val outcome: GeoEditOutcome)

data class GeoEditSummary(
    val exifCount: Int,
    val indexOnlyCount: Int,
    val skippedCount: Int,
    /** Editable items that already have a location a Set replaces. */
    val overwrittenCount: Int,
    /** Editable items whose location a Remove clears. */
    val removedCount: Int,
    /** Editable items a Remove leaves alone because they have no location. */
    val notChangedCount: Int,
)

object GeoEditPlanner {
    /** Formats the EXIF writer can both read and write; everything else (HEIC, AVIF, GIF, RAW...) is skipped. */
    private val exifMimeTypes = setOf("image/jpeg", "image/png", "image/webp")

    fun classify(mimeType: String, kind: MediaKind): GeoEditTarget = when {
        kind == MediaKind.Video -> GeoEditTarget.IndexOnly
        mimeType.trim().lowercase() in exifMimeTypes -> GeoEditTarget.Exif
        else -> GeoEditTarget.Skip(GeoEditSkipReason.UnsupportedFormat)
    }

    /** One plan per input, in input order. */
    fun plan(inputs: List<GeoEditInput>, mode: GeoEditMode): List<GeoEditItemPlan> = inputs.map { input ->
        val outcome = when (mode) {
            is GeoEditMode.Set -> if (input.hasLocation) GeoEditOutcome.Overwritten else GeoEditOutcome.Added
            GeoEditMode.Remove -> if (input.hasLocation) GeoEditOutcome.Removed else GeoEditOutcome.NotChanged
        }
        GeoEditItemPlan(input.key, classify(input.mimeType, input.kind), outcome)
    }

    fun summarize(plan: List<GeoEditItemPlan>): GeoEditSummary {
        val editable = plan.filter { it.target !is GeoEditTarget.Skip }
        return GeoEditSummary(
            exifCount = plan.count { it.target == GeoEditTarget.Exif },
            indexOnlyCount = plan.count { it.target == GeoEditTarget.IndexOnly },
            skippedCount = plan.size - editable.size,
            overwrittenCount = editable.count { it.outcome == GeoEditOutcome.Overwritten },
            removedCount = editable.count { it.outcome == GeoEditOutcome.Removed },
            notChangedCount = editable.count { it.outcome == GeoEditOutcome.NotChanged },
        )
    }
}
