package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaStoreCheckpointEntity
import com.librestatic.lightforge.core.model.MediaKey
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the index from recording "this item is in the trash" for the items whose move to trash can
 * still be undone. Their rows stay as they were, so an undo shows them again without a write, a
 * query or a reload; the grids hide them meanwhile. Everything else is written as usual.
 *
 * Whoever holds a key must [release] it and then re-read the row, or the index keeps showing an item
 * that is in the trash.
 */
class HeldTrashIndexStore(
    private val delegate: IncrementalMediaIndexStore,
) : IncrementalMediaIndexStore by delegate {
    private val held: MutableSet<MediaKey> = ConcurrentHashMap.newKeySet()

    fun hold(keys: Collection<MediaKey>) {
        held.addAll(keys)
    }

    fun release(keys: Collection<MediaKey>) {
        held.removeAll(keys.toSet())
    }

    private fun MediaItemEntity.isHeldTrash() = isTrashed && MediaKey(volumeName, mediaStoreId) in held

    override suspend fun commitMediaPage(items: List<MediaItemEntity>, checkpoint: MediaStoreCheckpointEntity) =
        delegate.commitMediaPage(items.withoutHeldTrash(), checkpoint)

    // A full scan hides the rows it does not see, so a held row must still be reported as seen.
    override suspend fun reconcileMediaPage(items: List<MediaItemEntity>, checkpoint: MediaStoreCheckpointEntity) =
        delegate.reconcileMediaPage(
            if (held.isEmpty()) items else items.map { if (it.isHeldTrash()) it.copy(isTrashed = false) else it },
            checkpoint,
        )

    override suspend fun upsertHintedMedia(items: List<MediaItemEntity>) {
        val written = items.withoutHeldTrash()
        if (written.isNotEmpty()) delegate.upsertHintedMedia(written)
    }

    private fun List<MediaItemEntity>.withoutHeldTrash() =
        if (held.isEmpty()) this else filterNot { it.isHeldTrash() }
}
