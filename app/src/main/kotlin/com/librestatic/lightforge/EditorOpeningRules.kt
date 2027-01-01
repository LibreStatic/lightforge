package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaStoreRecord
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia

/** Whether a video that was tapped to be edited can be, and as what. */
internal sealed interface VideoToEdit {
    /** [media] is the file as it is now, which can be ahead of how it was listed. */
    data class Ready(val media: TimelineMedia, val generationAdded: Long) : VideoToEdit

    /**
     * [reason] is for the log. [canRetry] when waiting a moment may be enough. [noLength] when what is missing is
     * how long the video is.
     */
    data class Refused(val reason: String, val canRetry: Boolean, val noLength: Boolean = false) : VideoToEdit
}

/**
 * The editor opens whatever can be played: a list that lags behind the file (a rescan, a sync still running, a
 * recording whose length arrives later) is no reason to refuse. A stored recipe is looked up by the generation of
 * [actual], so one made for other content of the file is never applied. [durationMillis] is the length the file
 * itself reports when MediaStore does not have it yet: null when the file could not be read, 0 when it was read and
 * says none. [lengthFailedBefore] when the last try at this video already failed to get it.
 */
internal fun videoToEdit(
    listed: TimelineMedia,
    actual: MediaStoreRecord?,
    durationMillis: Long?,
    lengthFailedBefore: Boolean = false,
): VideoToEdit = when {
    actual == null || actual.key != listed.key -> VideoToEdit.Refused("MediaStore has no such file", canRetry = true)
    actual.kind != MediaKind.Video -> VideoToEdit.Refused("the file is no longer a video", canRetry = false)
    actual.isTrashed -> VideoToEdit.Refused("the file is in the trash", canRetry = false)
    durationMillis == null ->
        VideoToEdit.Refused("the file's length cannot be read", canRetry = !lengthFailedBefore, noLength = true)
    durationMillis <= 0 ->
        VideoToEdit.Refused("no length in MediaStore nor in the file", canRetry = false, noLength = true)
    else -> VideoToEdit.Ready(
        listed.copy(
            generationModified = actual.generationModified,
            durationMillis = durationMillis,
            width = actual.width.takeIf { it > 0 } ?: listed.width,
            height = actual.height.takeIf { it > 0 } ?: listed.height,
        ),
        actual.generationAdded,
    )
}

/** A restored draft belongs to exactly the file it was made for: any difference refuses it. */
internal fun videoIsAsListed(
    listed: TimelineMedia,
    rowAccessible: Boolean,
    rowIsVideo: Boolean,
    rowTrashed: Boolean,
    rowGenerationModified: Long,
    rowGenerationAdded: Long,
    actual: MediaStoreRecord,
    durationMillis: Long,
    expectedDurationMillis: Long,
): Boolean = rowAccessible && rowIsVideo && !rowTrashed && !actual.isTrashed && actual.kind == MediaKind.Video &&
    actual.key == listed.key && rowGenerationModified == listed.generationModified &&
    rowGenerationModified == actual.generationModified && rowGenerationAdded == actual.generationAdded &&
    expectedDurationMillis > 0 && durationMillis == expectedDurationMillis

/** What to do when the photo in the editor turns out not to be readable. */
internal enum class UnreadablePhoto {
    /** Nothing to lose: go back to the viewer and say so. */
    Leave,
    /** There are edits, so the editor stays and keeps them. */
    KeepEdits,
    /** The picture already on screen stays; only the new rendering failed. */
    Stay,
}

internal fun unreadablePhoto(hasPreview: Boolean, hasEdits: Boolean): UnreadablePhoto = when {
    hasEdits -> UnreadablePhoto.KeepEdits
    hasPreview -> UnreadablePhoto.Stay
    else -> UnreadablePhoto.Leave
}

/** Trying again helps only when the phone ran short of memory: a missing or damaged file stays that way. */
internal fun photoRetryCanHelp(failure: Throwable): Boolean = failure is OutOfMemoryError

/** The editor could not be opened. [retry] is the item to try again with, when that can help. */
internal data class EditorRefused(val video: Boolean, val retry: TimelineMedia?, val noLength: Boolean = false)
