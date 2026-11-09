package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.DateEditBatch
import com.librestatic.lightforge.core.mediastore.DateEditJournalEntry
import com.librestatic.lightforge.core.mediastore.DateEditSkipReason
import com.librestatic.lightforge.core.mediastore.DateEditTarget
import com.librestatic.lightforge.core.mediastore.ExifDateWriter
import com.librestatic.lightforge.core.model.DateEditInput
import com.librestatic.lightforge.core.model.DateEditMode
import com.librestatic.lightforge.core.model.DateEditPlanner
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.photos.DateEditItemNote
import com.librestatic.lightforge.feature.photos.DateEditSheetItem
import java.io.Serializable
import java.time.ZoneId

/** A library override of an item's capture time that existed before an edit. */
internal data class DateEditOverride(val sortMillis: Long, val takenMillis: Long?)

/** What the controller knows about one selected item. [originalMillis] already honours an existing override. */
internal data class DateEditSource(
    val key: MediaKey,
    val kind: MediaKind,
    val mimeType: String,
    val displayName: String?,
    val originalMillis: Long,
    val previousOverride: DateEditOverride?,
)

/** One item of a batch that is going to change, as persisted while consent is pending (survives process death). */
internal data class DateEditPendingItem(
    val key: MediaKey,
    val kind: MediaKind,
    /** True when the file itself is written (needs write consent); false for index-only items. */
    val writesFile: Boolean,
    val newMillis: Long,
) : Serializable

/** An in-flight apply or undo. The journal batch with the same [batchId] holds the originals. */
internal data class DateEditPending(
    val batchId: String,
    val undo: Boolean,
    val items: ArrayList<DateEditPendingItem>,
    /** Items skipped at planning time because their format cannot carry a date. */
    val unsupportedAtPlan: Int = 0,
) : Serializable {
    val fileTargets: List<DateEditPendingItem> get() = items.filter { it.writesFile }
}

internal data class DateEditBuilt(
    val items: List<DateEditPendingItem>,
    val journalEntries: List<DateEditJournalEntry>,
    val unsupported: Int,
)

internal enum class DateEditOutcomeKind { Applied, Undone }

/** The result shown after a batch. [undoBatchId] is non-null while the journal still holds something to undo. */
internal data class DateEditOutcome(
    val id: Long,
    val kind: DateEditOutcomeKind,
    val changed: Int,
    val indexOnly: Int,
    val unsupported: Int,
    val readOnly: Int,
    val ioError: Int,
    /** Items a cancelled batch never reached. */
    val notChanged: Int,
    val undoBatchId: String?,
    /** Files left alone because their unredacted original could not be read (location access not granted). */
    val locationAccess: Int = 0,
) {
    val skipped: Int get() = unsupported + readOnly + ioError + locationAccess
}

internal data class DateEditUndoPlan(
    val fileEntries: List<DateEditJournalEntry>,
    val indexOnlyEntries: List<DateEditJournalEntry>,
)

/** The decisions of a batch date edit that need no Android: grouping, planning, counting and undo planning. */
internal object DateEditBatchLogic {
    fun targetOf(source: DateEditSource): DateEditTarget = ExifDateWriter.classify(source.mimeType, source.kind)

    fun sheetItems(sources: List<DateEditSource>): List<DateEditSheetItem> = sources.map { source ->
        DateEditSheetItem(
            key = source.key,
            title = source.displayName ?: source.key.mediaStoreId.toString(),
            originalMillis = source.originalMillis,
            note = when (targetOf(source)) {
                DateEditTarget.Exif -> DateEditItemNote.Normal
                DateEditTarget.IndexOnly -> DateEditItemNote.IndexOnly
                is DateEditTarget.Skip -> DateEditItemNote.WillSkip
            },
        )
    }

    /**
     * Plans [mode] over the items that can change (formats that cannot carry a date are left out, like
     * the sheet's preview) and groups them. Throws [IllegalArgumentException] for an invalid resulting date.
     */
    fun build(sources: List<DateEditSource>, mode: DateEditMode, zone: ZoneId): DateEditBuilt {
        val editable = sources.filter { targetOf(it) !is DateEditTarget.Skip }
        val changes = DateEditPlanner.plan(editable.map { DateEditInput(it.key, it.originalMillis) }, mode, zone)
            .associateBy { it.key }
        val items = ArrayList<DateEditPendingItem>()
        val entries = ArrayList<DateEditJournalEntry>()
        editable.forEach { source ->
            val change = changes.getValue(source.key)
            items += DateEditPendingItem(source.key, source.kind, targetOf(source) == DateEditTarget.Exif, change.newMillis)
            entries += DateEditJournalEntry(
                key = source.key,
                kind = source.kind,
                snapshot = null,
                previousTimelineSortMillis = source.previousOverride?.sortMillis,
                previousDateTakenMillis = source.previousOverride?.takenMillis,
                newMillis = change.newMillis,
            )
        }
        return DateEditBuilt(items, entries, unsupported = sources.size - editable.size)
    }

    fun undoPlan(batch: DateEditBatch): DateEditUndoPlan {
        val (files, index) = batch.entries.partition { it.snapshot != null }
        return DateEditUndoPlan(files, index.filter { it.kind == MediaKind.Video })
    }

    /** Entries still worth undoing: files that were written plus index-only items that were applied. */
    fun appliedEntries(batch: DateEditBatch, indexOnlyApplied: Boolean): List<DateEditJournalEntry> =
        batch.entries.filter { it.snapshot != null || (indexOnlyApplied && it.kind == MediaKind.Video) }

    /**
     * Counts what happened to the files of [pending] (the apply side of a batch). [written] is what the
     * journal says reached disk; [failures] holds the reason of each file that failed this session.
     */
    fun summarizeApply(
        outcomeId: Long,
        pending: DateEditPending,
        written: Set<MediaKey>,
        failures: Map<MediaKey, DateEditSkipReason>,
        indexOnlyApplied: Boolean,
        cancelled: Boolean,
        undoBatchId: String?,
    ): DateEditOutcome {
        val files = pending.fileTargets
        val failed = files.filter { it.key !in written }
        var readOnly = 0
        var ioError = 0
        var locationAccess = 0
        var unsupported = pending.unsupportedAtPlan
        var notChanged = 0
        failed.forEach { item ->
            when (failures[item.key]) {
                DateEditSkipReason.ReadOnly -> readOnly++
                DateEditSkipReason.UnsupportedFormat -> unsupported++
                DateEditSkipReason.IoError -> ioError++
                DateEditSkipReason.LocationAccess -> locationAccess++
                // Never attempted: a cancelled batch did not reach it, otherwise the system did not grant it.
                null -> if (cancelled) notChanged++ else ioError++
            }
        }
        val indexItems = pending.items.count { !it.writesFile }
        return DateEditOutcome(
            id = outcomeId,
            kind = DateEditOutcomeKind.Applied,
            changed = files.count { it.key in written },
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
        failures: Collection<DateEditSkipReason>,
        notChanged: Int,
        undoBatchId: String?,
    ) = DateEditOutcome(
        id = outcomeId,
        kind = DateEditOutcomeKind.Undone,
        changed = restored,
        indexOnly = 0,
        unsupported = failures.count { it == DateEditSkipReason.UnsupportedFormat },
        readOnly = failures.count { it == DateEditSkipReason.ReadOnly },
        ioError = failures.count { it == DateEditSkipReason.IoError },
        locationAccess = failures.count { it == DateEditSkipReason.LocationAccess },
        notChanged = notChanged,
        undoBatchId = undoBatchId,
    )
}
