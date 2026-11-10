package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.CancellationException

/** What a drag left out, so the app can say so instead of dropping items silently. */
data class MediaDragNotice(
    /** The most copies one drag prepares, set only when the drag had more items than that. */
    val cappedAt: Int? = null,
    /** Copies that could not be prepared and were skipped (never replaced by the original). */
    val failed: Int = 0,
    /** Private items left out of the drag. */
    val privateLeftOut: Int = 0,
) {
    val isEmpty: Boolean get() = cappedAt == null && failed == 0 && privateLeftOut == 0
}

class MediaDragOutResult(val plan: MediaDragPlan?, val notice: MediaDragNotice)

/**
 * Prepares the assets of one drag. With [withoutLocation] it hands out cache copies from [prepareCopy] (at most
 * [maxPrepared] per drag, reused for [CopyTtlMillis]); otherwise the MediaStore URIs from [originals]. A copy that
 * fails is skipped and counted, never swapped for its original, because that would leak the location.
 */
class MediaDragOutPreparer(
    private val originals: (List<ShareCandidate>) -> List<PreparedShareAsset>,
    private val prepareCopy: suspend (ShareCandidate) -> PreparedShareAsset,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val maxPrepared: Int = MaxPreparedCopies,
) {
    private val copies = object : LinkedHashMap<MediaKey, Pair<Long, PreparedShareAsset>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MediaKey, Pair<Long, PreparedShareAsset>>) =
            size > MaxCachedCopies
    }

    suspend fun prepare(candidates: List<ShareCandidate>, withoutLocation: Boolean): MediaDragOutResult {
        val privateLeftOut = candidates.count(ShareCandidate::isPrivate)
        val eligible = MediaDragOut.eligible(candidates)
        if (!withoutLocation) {
            return MediaDragOutResult(MediaDragOut.plan(originals(eligible)), MediaDragNotice(privateLeftOut = privateLeftOut))
        }
        val chosen = eligible.take(maxPrepared)
        var failed = 0
        val assets = chosen.mapNotNull { candidate ->
            val key = candidate.target.key
            val now = nowMillis()
            synchronized(copies) { copies[key]?.takeIf { now - it.first < CopyTtlMillis }?.second }
                ?: try {
                    prepareCopy(candidate).also { asset -> synchronized(copies) { copies[key] = nowMillis() to asset } }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed++
                    null
                }
        }
        val notice = MediaDragNotice(
            cappedAt = maxPrepared.takeIf { eligible.size > maxPrepared },
            failed = failed,
            privateLeftOut = privateLeftOut,
        )
        return MediaDragOutResult(MediaDragOut.plan(assets), notice)
    }

    companion object {
        const val MaxPreparedCopies = 24
        const val MaxCachedCopies = 48
        const val CopyTtlMillis = 5 * 60 * 1_000L
    }
}


