package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.GeoEditBatch
import com.librestatic.lightforge.core.mediastore.GeoEditFailReason
import com.librestatic.lightforge.core.mediastore.GeoEditJournalEntry
import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.GeoEditInput
import com.librestatic.lightforge.core.model.GeoEditMode
import com.librestatic.lightforge.core.model.GeoEditOutcome
import com.librestatic.lightforge.core.model.GeoEditPlanner
import com.librestatic.lightforge.core.model.GeoEditSummary
import com.librestatic.lightforge.core.model.GeoEditTarget
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import java.io.Serializable

/** What the controller knows about one selected item. [location] is the position the library index holds, if any. */
internal data class GeoEditSource(
    val key: MediaKey,
    val kind: MediaKind,
    val mimeType: String,
    val displayName: String?,
    val location: GeoCoordinate?,
)

/** One item of a batch that is going to change, as persisted while consent is pending (survives process death). */
internal data class GeoEditPendingItem(
    val key: MediaKey,
    val kind: MediaKind,
    /** True when the file itself is written (needs write consent); false for index-only items (videos). */
    val writesFile: Boolean,
    /** The new position; both null removes the location. */
    val latitude: Double?,
    val longitude: Double?,
) : Serializable {
    val coordinate: GeoCoordinate? get() = if (latitude != null && longitude != null) GeoCoordinate(latitude, longitude) else null
}

/** An in-flight apply or undo. The journal batch with the same [batchId] holds the originals. */
internal data class GeoEditPending(
    val batchId: String,
    val undo: Boolean,
    val items: ArrayList<GeoEditPendingItem>,
    /** Items skipped at planning time because their format cannot carry a location. */
    val unsupportedAtPlan: Int = 0,
    /** Items a removal left alone because they had no location. */
    val notChangedAtPlan: Int = 0,
) : Serializable {
    val fileTargets: List<GeoEditPendingItem> get() = items.filter { it.writesFile }
}

internal data class GeoEditBuilt(
    val items: List<GeoEditPendingItem>,
    val journalEntries: List<GeoEditJournalEntry>,
    val unsupported: Int,
    val notChanged: Int,
)

internal enum class GeoEditOutcomeKind { Applied, Undone }

/** The result shown after a batch. [undoBatchId] is non-null while the journal still holds something to undo. */
internal data class GeoEditResult(
    val id: Long,
    val kind: GeoEditOutcomeKind,
    /** Files that received a location (or, after an undo, files put back). */
    val changed: Int,
    /** Files whose location was removed. */
    val removed: Int,
    /** Videos whose location is saved in the library only. */
    val indexOnly: Int,
    val unsupported: Int,
    val readOnly: Int,
    val ioError: Int,
    /** Items a cancelled batch never reached, or a removal found no location on. */
    val notChanged: Int,
    val undoBatchId: String?,
    /** Files left alone because their unredacted original could not be read (location access not granted). */
    val locationAccess: Int = 0,
)

internal data class GeoEditUndoPlan(
    val fileEntries: List<GeoEditJournalEntry>,
    val indexOnlyEntries: List<GeoEditJournalEntry>,
)

/** The decisions of a batch location edit that need no Android: planning, counting and undo planning. */
internal object GeoEditBatchLogic {
    fun plan(sources: List<GeoEditSource>, mode: GeoEditMode) =
        GeoEditPlanner.plan(sources.map { GeoEditInput(it.key, it.kind, it.mimeType, it.location != null) }, mode)

    /** The counts the confirmation dialog shows. */
    fun summary(sources: List<GeoEditSource>, mode: GeoEditMode): GeoEditSummary = GeoEditPlanner.summarize(plan(sources, mode))

    /** Plans [mode] over [sources]: what changes, what is unsupported, what is already as requested. */
    fun build(sources: List<GeoEditSource>, mode: GeoEditMode): GeoEditBuilt {
        val coordinate = (mode as? GeoEditMode.Set)?.coordinate
        val items = ArrayList<GeoEditPendingItem>()
        val entries = ArrayList<GeoEditJournalEntry>()
        var unsupported = 0
        var notChanged = 0
        plan(sources, mode).forEachIndexed { index, item ->
            val source = sources[index]
            when {
                item.target is GeoEditTarget.Skip -> unsupported++
                item.outcome == GeoEditOutcome.NotChanged -> notChanged++
                else -> {
                    items += GeoEditPendingItem(
                        source.key, source.kind, item.target == GeoEditTarget.Exif, coordinate?.latitude, coordinate?.longitude,
                    )
                    entries += GeoEditJournalEntry(source.key, source.kind, snapshot = null, previousLocation = source.location, newLocation = coordinate)
                }
            }
        }
        return GeoEditBuilt(items, entries, unsupported, notChanged)
    }

    fun undoPlan(batch: GeoEditBatch): GeoEditUndoPlan {
        val (files, index) = batch.entries.partition { it.snapshot != null }
        return GeoEditUndoPlan(files, index.filter { it.kind == MediaKind.Video })
    }

    /** Entries still worth undoing: files that were written plus index-only items that were applied. */
    fun appliedEntries(batch: GeoEditBatch, indexOnlyApplied: Boolean): List<GeoEditJournalEntry> =
        batch.entries.filter { it.snapshot != null || (indexOnlyApplied && it.kind == MediaKind.Video) }

    /**
     * Counts what happened to [pending]. [written] is what the journal says reached disk; [failures] holds the
     * reason of each file that failed this session.
     */
    fun summarizeApply(
        outcomeId: Long,
        pending: GeoEditPending,
        written: Set<MediaKey>,
        failures: Map<MediaKey, GeoEditFailReason>,
        indexOnlyApplied: Boolean,
        cancelled: Boolean,
        undoBatchId: String?,
    ): GeoEditResult {
        val files = pending.fileTargets
        var readOnly = 0
        var ioError = 0
        var locationAccess = 0
        var unsupported = pending.unsupportedAtPlan
        var notChanged = pending.notChangedAtPlan
        files.filter { it.key !in written }.forEach { item ->
            when (failures[item.key]) {
                GeoEditFailReason.ReadOnly -> readOnly++
                GeoEditFailReason.UnsupportedFormat -> unsupported++
                GeoEditFailReason.IoError -> ioError++
                GeoEditFailReason.LocationAccess -> locationAccess++
                // Never attempted: a cancelled batch did not reach it, otherwise the system did not grant it.
                null -> if (cancelled) notChanged++ else ioError++
            }
        }
        val indexItems = pending.items.count { !it.writesFile }
        val writtenFiles = files.filter { it.key in written }
        return GeoEditResult(
            id = outcomeId,
            kind = GeoEditOutcomeKind.Applied,
            changed = writtenFiles.count { it.coordinate != null },
            removed = writtenFiles.count { it.coordinate == null },
            indexOnly = if (indexOnlyApplied) indexItems else 0,
            unsupported = unsupported,
            readOnly = readOnly,
            ioError = ioError,
            locationAccess = locationAccess,
            notChanged = notChanged + if (!indexOnlyApplied) indexItems else 0,
            undoBatchId = undoBatchId,
        )
    }

    fun summarizeUndo(
        outcomeId: Long,
        restored: Int,
        failures: Collection<GeoEditFailReason>,
        notChanged: Int,
        undoBatchId: String?,
    ) = GeoEditResult(
        id = outcomeId,
        kind = GeoEditOutcomeKind.Undone,
        changed = restored,
        removed = 0,
        indexOnly = 0,
        unsupported = failures.count { it == GeoEditFailReason.UnsupportedFormat },
        readOnly = failures.count { it == GeoEditFailReason.ReadOnly },
        ioError = failures.count { it == GeoEditFailReason.IoError },
        locationAccess = failures.count { it == GeoEditFailReason.LocationAccess },
        notChanged = notChanged,
        undoBatchId = undoBatchId,
    )
}
