package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.libraryType
import android.content.ContentResolver
import android.content.Context
import android.content.res.Resources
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
import com.librestatic.lightforge.core.mediastore.MediaDragNotice
import com.librestatic.lightforge.core.mediastore.MediaDragOut
import com.librestatic.lightforge.core.mediastore.MediaDragOutPreparer
import com.librestatic.lightforge.core.mediastore.ShareCandidate
import com.librestatic.lightforge.core.mediastore.ShareCoordinator
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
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
            onNotice = { notice -> dragOutNoticeMessage(context.resources, notice)?.let(viewModel::reportDragOutNotice) },
        )
    }
    CompositionLocalProvider(LocalMediaDragOutProvider provides provider, content = content)
}

/** The Toast text for what a drag left out; null when it left nothing out. */
internal fun dragOutNoticeMessage(resources: Resources, notice: MediaDragNotice): String? {
    val lines = listOfNotNull(
        notice.cappedAt?.let { resources.getQuantityString(R.plurals.media_drag_out_capped, it, it) },
        notice.failed.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.media_drag_out_failed, it, it) },
        notice.privateLeftOut.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.media_drag_out_private, it, it) },
    )
    return lines.joinToString(" ").ifEmpty { null }
}

/**
 * Turns a drag that armed on a tile into the clip to carry, following the same location rule as Share (see
 * [MediaDragOutPreparer]); whatever the drag leaves out is reported through [onNotice].
 */
internal class MediaDragOutResolver(
    context: Context,
    private val targets: suspend (MediaKey, MediaKind, Boolean) -> List<MediaActionTarget>?,
    private val withoutLocation: () -> Boolean,
    private val onNotice: (MediaDragNotice) -> Unit,
) : MediaDragOutProvider {
    private val resolver: ContentResolver = context.contentResolver
    private val sanitizer = LocalShareSanitizer(context)
    private val share = ShareCoordinator(resolver)
    private val preparer = MediaDragOutPreparer(
        originals = { candidates ->
            share.originalAssets(candidates).map { it.copy(mimeType = resolver.libraryType(it.uri) ?: it.mimeType) }
        },
        prepareCopy = sanitizer::prepare,
    )

    override suspend fun payload(key: MediaKey, kind: MediaKind, selected: Boolean): DragOutPayload? {
        val resolved = targets(key, kind, selected) ?: return null
        val result = withContext(Dispatchers.IO) {
            preparer.prepare(resolved.map { ShareCandidate(it, null) }, withoutLocation())
        }
        if (!result.notice.isEmpty) onNotice(result.notice)
        return result.plan?.let { DragOutPayload(MediaDragOut.clip(it), it.flags, it.assets.size) }
    }
}
