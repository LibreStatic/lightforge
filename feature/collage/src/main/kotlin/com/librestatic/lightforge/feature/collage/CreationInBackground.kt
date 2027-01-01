package com.librestatic.lightforge.feature.collage

import android.net.Uri
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.Flow

/** Everything needed to make a creation again from its photos, if the app is closed before it is saved. */
sealed interface CreationOrder {
    val sessionId: String
}

data class CreationGifOrder(
    override val sessionId: String,
    val request: CreationGifRequest,
    val order: List<Int>,
) : CreationOrder

data class CreationCollageOrder(
    override val sessionId: String,
    val sources: List<CreationCollageSource>,
    val layout: CreationCollageLayout,
) : CreationOrder

/** How an export ended: saved at [uri], cancelled by the person, or neither when it was cut short or failed. */
data class CreationExportEnd(val uri: Uri?, val cancelled: Boolean)

/** An export that is running now. [percent] is null while its progress is unknown. */
class CreationExport(
    val order: CreationOrder,
    val percent: Flow<Int?>,
    /** Waits until it ends. */
    val end: suspend () -> CreationExportEnd,
    /** Lets go of the draft after it ended, when no screen is left to do it. */
    val close: suspend () -> Unit,
)

/** Keeps exports going after their screen is left. */
interface CreationExportHost {
    fun started(export: CreationExport)

    /** True when the export of this draft goes on without its screen; false when it has already ended. */
    fun leave(sessionId: String): Boolean
}

/** Null where leaving the screen has to end the export. */
val LocalCreationExportHost = staticCompositionLocalOf<CreationExportHost?> { null }

/** Makes a GIF that was cut short, going on from the frames and the publication the first attempt left behind. */
suspend fun CreationGifExporter.makeAgain(order: CreationGifOrder): Uri {
    val saved = reconcile(order.sessionId)
    if (saved.status == CreationGifPublicationStatus.Incomplete) {
        val resolution = inspectResolution(entryOf(order.sessionId))
        if (!resolution.canComplete || !completePublication(resolution)) {
            saved.receipt?.takeIf { it.destination == null }?.let { removeUnrecorded(it) }
            check(discardIncompletePublication(order.sessionId))
        }
    }
    val uri = export(order.sessionId, order.request, order.order)
    reconcile(order.sessionId).receipt?.let { retirePublication(it) }
    return uri
}

/** Makes a collage that was cut short, going on from the picture and the publication the first attempt left behind. */
suspend fun CreationCollageExporter.makeAgain(order: CreationCollageOrder): Uri {
    val saved = reconcile(order.sessionId)
    if (saved.status == CreationCollagePublicationStatus.Incomplete) {
        val resolution = inspectResolution(entryOf(order.sessionId))
        if (!resolution.canComplete || !completePublication(resolution)) {
            saved.receipt?.takeIf { it.destination == null }?.let { removeUnrecorded(it) }
            check(discardIncompletePublication(order.sessionId))
        }
    }
    val now = reconcile(order.sessionId)
    val published = now.resultUri.takeIf { now.status == CreationCollagePublicationStatus.Published }
    val uri = if (published != null) Uri.parse(published) else {
        val prepared = prepare(order.sources, order.sessionId)
        var finished = false
        try {
            publish(order.sessionId, render(prepared, order.layout)).also { finished = true }
        } finally {
            if (finished) prepared.close() else prepared.keep()
        }
    }
    forgetWork(order.sessionId)
    reconcile(order.sessionId).receipt?.let { retirePublication(it) }
    return uri
}

/** Removes what a GIF that will not be finished left hidden in the library. */
suspend fun CreationGifExporter.discardUnfinished(sessionId: String) {
    val saved = reconcile(sessionId)
    if (saved.status != CreationGifPublicationStatus.Incomplete) return
    saved.receipt?.takeIf { it.destination == null }?.let { removeUnrecorded(it) }
    discardIncompletePublication(sessionId)
}

/** Removes what a collage that will not be finished left hidden in the library. */
suspend fun CreationCollageExporter.discardUnfinished(sessionId: String) {
    val saved = reconcile(sessionId)
    if (saved.status != CreationCollagePublicationStatus.Incomplete) return
    saved.receipt?.takeIf { it.destination == null }?.let { removeUnrecorded(it) }
    discardIncompletePublication(sessionId)
}
