package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind

/**
 * Whether a raw MediaStore record still needs its file opened: an image whose animation can only be told
 * from its header (GIF is decided by MIME type alone) or that MediaProvider left without a capture date (see
 * [needsCaptureDate]), or a video MediaProvider left without duration or
 * size (FLV and other containers its retriever cannot parse). The one rule shared by the probes, the
 * indexer that flags rows as pending and the background pass that resolves them.
 */
fun MediaStoreRecord.needsFileProbe(): Boolean =
    needsFileProbe(kind, mimeType, durationMillis, width, height, dateTakenMillis)

fun needsFileProbe(
    kind: MediaKind, mimeType: String?, durationMillis: Long, width: Int, height: Int, dateTakenMillis: Long?,
): Boolean =
    when (kind) {
        // No dimensions: the file may not be what its name says (see [MislabelledFileProbe]).
        MediaKind.Image -> width <= 0 || height <= 0 || AnimatedImageSniffer.needsHeader(mimeType) ||
            needsCaptureDate(kind, mimeType, dateTakenMillis)
        MediaKind.Video -> durationMillis <= 0 || width <= 0 || height <= 0
    }

/** What opening a file found. Values the probe could not find keep the input value. */
data class ProbedDetails(
    val durationMillis: Long,
    val width: Int,
    val height: Int,
    val isAnimated: Boolean,
    /** When the photo was taken; null when neither MediaStore nor the file says. */
    val dateTakenMillis: Long? = null,
    /** The file could not be read, so the values say nothing about it. */
    val unreadable: Boolean = false,
    /** The photo was read and has no capture date. */
    val hasNoCaptureDate: Boolean = false,
    /** What the file turned out to be when its name said otherwise; null when the name was right. */
    val actualKind: MediaKind? = null,
    val actualMimeType: String? = null,
)

/** Opens one file to fill the details MediaStore lacks. A [SecurityException] means access was lost. */
fun interface MediaFileProbe {
    fun probe(
        key: MediaKey,
        kind: MediaKind,
        mimeType: String?,
        dateModifiedSeconds: Long,
        durationMillis: Long,
        width: Int,
        height: Int,
        /** The capture date the library already has; null makes the probe look for it in the file. */
        dateTakenMillis: Long?,
    ): ProbedDetails
}

class MediaFileProber(resolver: ContentResolver) : MediaFileProbe {
    private val videoProbe = UnindexedVideoProbe(resolver)
    private val animatedProbe = AnimatedImageProbe(resolver)
    private val captureDateProbe = CaptureDateProbe(resolver)
    private val mislabelledProbe = MislabelledFileProbe(resolver)

    override fun probe(
        key: MediaKey,
        kind: MediaKind,
        mimeType: String?,
        dateModifiedSeconds: Long,
        durationMillis: Long,
        width: Int,
        height: Int,
        dateTakenMillis: Long?,
    ): ProbedDetails {
        val raw = MediaStoreRecord(
            key, kind, mimeType, null, 0, width, height, durationMillis, 0, dateTakenMillis, 0, dateModifiedSeconds,
            0, 0, null, null, null, isFavorite = false, isTrashed = false,
        )
        var unreadable = false
        val onUnreadable = { unreadable = true }
        val video = videoProbe.complete(raw, onUnreadable)
        val typed = if (unreadable) video else mislabelledProbe.complete(video, onUnreadable)
        val done = captureDateProbe.complete(animatedProbe.complete(typed, onUnreadable), onUnreadable)
        return ProbedDetails(
            done.durationMillis, done.width, done.height, done.isAnimated, done.dateTakenMillis, unreadable,
            hasNoCaptureDate = !unreadable && done.dateTakenMillis == null &&
                needsCaptureDate(done.kind, done.mimeType, dateTakenMillis),
            actualKind = done.kind.takeIf { it != kind },
            actualMimeType = done.mimeType.takeIf { done.kind != kind },
        )
    }
}
