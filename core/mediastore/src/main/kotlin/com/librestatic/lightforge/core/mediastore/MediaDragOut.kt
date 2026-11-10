package com.librestatic.lightforge.core.mediastore

import android.content.ClipData
import android.content.ClipDescription
import android.view.View

/** What a drag out of the app carries: the assets, bounded, with one URI and one real MIME type each. */
data class MediaDragPlan(val assets: List<PreparedShareAsset>, val flags: Int) {
    /** Distinct MIME types, in first-seen order, as the ClipDescription lists them. */
    val mimeTypes: List<String> get() = assets.map { it.mimeType.lowercase() }.distinct()
}

/** Pure rules for dragging media out to other apps; no gesture or Compose code. */
object MediaDragOut {
    /** The drop target may read the URIs after the drop, in any window. */
    const val Flags = View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ

    /** Private items never leave the app by drag; the rest is distinct by key and bounded like a share. */
    fun eligible(candidates: List<ShareCandidate>): List<ShareCandidate> =
        candidates.filterNot(ShareCandidate::isPrivate)
            .distinctBy { it.target.key }
            .take(ShareCoordinator.MaxShareItems)

    /** The plan for [assets], or null when nothing is left to drag. */
    fun plan(assets: List<PreparedShareAsset>): MediaDragPlan? {
        val bounded = assets.distinctBy(PreparedShareAsset::uri).take(ShareCoordinator.MaxShareItems)
        return if (bounded.isEmpty()) null else MediaDragPlan(bounded, Flags)
    }

    /** One clip item per asset; the description names every real MIME type instead of asking the provider. */
    @Suppress("DEPRECATION")
    fun clip(plan: MediaDragPlan): ClipData {
        val description = ClipDescription("Lightforge media", plan.mimeTypes.toTypedArray())
        val clip = ClipData(description, ClipData.Item(plan.assets.first().uri))
        plan.assets.drop(1).forEach { clip.addItem(ClipData.Item(it.uri)) }
        return clip
    }
}
