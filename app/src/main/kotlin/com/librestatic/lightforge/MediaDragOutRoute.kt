package com.librestatic.lightforge

import android.content.ContentResolver
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.designsystem.DragOutPayload
import com.librestatic.lightforge.core.designsystem.LocalMediaDragOutProvider
import com.librestatic.lightforge.core.designsystem.MediaDragOutProvider
import com.librestatic.lightforge.core.mediastore.LocalShareSanitizer
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.mediastore.MediaDragOut
import com.librestatic.lightforge.core.mediastore.PreparedShareAsset
import com.librestatic.lightforge.core.mediastore.ShareCandidate
import com.librestatic.lightforge.core.mediastore.ShareCoordinator
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lets every media tile below it be dragged out to other apps, following the same location rule as Share.
 * Kept out of ProductionGalleryApp, whose method is at the JVM size limit.
 */
@Composable
internal fun MediaDragOutScope(viewModel: GalleryViewModel, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val settings = viewModel.gallerySettings.collectAsState()
    val provider = remember(viewModel, context) {
        MediaDragOutResolver(
            context = context,
            targets = viewModel::dragOutTargets,
            withoutLocation = { settings.value.operations.shareWithoutLocationByDefault },
        )
    }
    CompositionLocalProvider(LocalMediaDragOutProvider provides provider, content = content)
}

/**
 * Turns a drag that armed on a tile into the clip to carry. With "share without location" on, it hands out
 * cache copies from [LocalShareSanitizer] (kept for [CopyTtlMillis] so a repeated drag does not re-encode);
 * otherwise the MediaStore URIs, as Share does. It never falls back to an original for a copy that failed.
 */
internal class MediaDragOutResolver(
    context: Context,
    private val targets: suspend (MediaKey, MediaKind, Boolean) -> List<MediaActionTarget>?,
    private val withoutLocation: () -> Boolean,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : MediaDragOutProvider {
    private val resolver: ContentResolver = context.contentResolver
    private val sanitizer = LocalShareSanitizer(context)
    private val share = ShareCoordinator(resolver)
    private val copies = object : LinkedHashMap<MediaKey, Pair<Long, PreparedShareAsset>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MediaKey, Pair<Long, PreparedShareAsset>>) =
            size > MaxCachedCopies
    }

    override suspend fun payload(key: MediaKey, kind: MediaKind, selected: Boolean): DragOutPayload? {
        val resolved = targets(key, kind, selected) ?: return null
        return withContext(Dispatchers.IO) {
            val candidates = MediaDragOut.eligible(resolved.map { ShareCandidate(it, null) })
            val assets = if (withoutLocation()) copiesWithoutLocation(candidates) else originals(candidates)
            MediaDragOut.plan(assets)?.let { DragOutPayload(MediaDragOut.clip(it), it.flags, it.assets.size) }
        }
    }

    private fun originals(candidates: List<ShareCandidate>): List<PreparedShareAsset> =
        share.originalAssets(candidates).map { it.copy(mimeType = resolver.getType(it.uri) ?: it.mimeType) }

    private suspend fun copiesWithoutLocation(candidates: List<ShareCandidate>): List<PreparedShareAsset> =
        candidates.take(MaxPreparedCopies).mapNotNull { candidate ->
            val now = nowMillis()
            synchronized(copies) { copies[candidate.target.key]?.takeIf { now - it.first < CopyTtlMillis }?.second }
                ?: try {
                    sanitizer.prepare(candidate).also { asset ->
                        synchronized(copies) { copies[candidate.target.key] = nowMillis() to asset }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
        }

    companion object {
        /** Copies prepared for one drag; the rest of a larger selection is not dragged rather than leaked with location. */
        const val MaxPreparedCopies = 24
        const val MaxCachedCopies = 48
        const val CopyTtlMillis = 5 * 60 * 1_000L
    }
}
