package com.librestatic.lightforge

import android.content.Context
import android.text.format.Formatter
import com.librestatic.lightforge.core.model.work.WorkFailure

private const val Megabyte = 1_000_000L

/** What went wrong with a job and what the person can do about it, in everyday words. */
internal fun workFailureText(context: Context, work: StoppedWork): String {
    work.message?.let { return it }
    val manyPhotos = work.kind == PendingWorkKind.Gif || work.kind == PendingWorkKind.Collage || work.kind == PendingWorkKind.MemoryVideo
    return when (work.failure) {
        WorkFailure.NoSpace -> work.missingBytes?.let { missing ->
            // Rounded up to whole megabytes, so freeing exactly that much is enough.
            val rounded = (missing + Megabyte - 1) / Megabyte * Megabyte
            context.getString(R.string.pending_work_no_space, Formatter.formatShortFileSize(context, rounded))
        } ?: context.getString(R.string.pending_work_no_space_unknown)
        WorkFailure.NoMemory -> context.getString(R.string.pending_work_no_memory)
        WorkFailure.SourceMissing ->
            context.getString(if (manyPhotos) R.string.pending_work_photo_missing else R.string.pending_work_original_missing)
        WorkFailure.SourceDamaged -> context.getString(R.string.pending_work_original_damaged)
        WorkFailure.NoAccess -> context.getString(R.string.pending_work_no_access)
        WorkFailure.KeepsCrashing -> context.getString(R.string.pending_work_keeps_crashing)
        WorkFailure.Unsupported -> context.getString(R.string.pending_work_unsupported)
        WorkFailure.Unknown -> context.getString(R.string.pending_work_unknown)
    }
}
