package com.librestatic.lightforge.core.data

import androidx.room.withTransaction
import com.librestatic.lightforge.core.database.*
import com.librestatic.lightforge.core.model.MediaKey
import java.util.UUID

/**
 * Turns camera bursts found by [BurstDetector] into saved stacks. Works only on indexed rows (a cheap name
 * prefilter in SQL), never opens files. Idempotent: photos already stacked or separated are left alone, so
 * user stacks and separations always win and a burst is never split by a later run.
 */
internal class BurstStackIndexer(
    private val database: GalleryDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.photoStackDao()

    /** Creates or extends burst stacks when [enabled]; otherwise removes only untouched burst stacks. */
    suspend fun sync(enabled: Boolean) {
        database.withTransaction {
            if (!enabled) {
                dao.dissolveBursts()
                return@withTransaction
            }
            val rows = dao.burstCandidates()
            if (rows.isEmpty()) return@withTransaction
            val byKey = rows.associateBy { MediaKey(it.volumeName, it.mediaStoreId) }
            val groups =
                BurstDetector.detect(
                    rows.map {
                        BurstCandidate(
                            MediaKey(it.volumeName, it.mediaStoreId),
                            it.displayName,
                            it.relativePath,
                            it.dateTakenMillis,
                        )
                    }
                )
            for (group in groups) {
                val free = group.members.filter { m -> byKey.getValue(m.key).let { it.stackId == null && !it.excluded } }
                if (free.isEmpty()) continue
                val existing = dao.burstStack(group.groupKey)
                // A stack the user took over keeps its burst key, so the rest of that burst is never regrouped.
                if (existing != null) { if (existing.origin == PhotoStackOriginBurst) addLateArrivals(existing, free) }
                else if (free.size >= 2) create(group, free)
            }
        }
    }

    private suspend fun create(group: BurstGroup, free: List<BurstCandidate>) {
        val members = free.take(GalleryPhotoStackRepository.MaxMembers)
        val cover = if (members.any { it.key == group.cover.key }) group.cover else members.first()
        val time = now()
        val id = UUID.randomUUID().toString()
        dao.insert(
            PhotoStackEntity(
                id, null, cover.key.volumeName, cover.key.mediaStoreId, UUID.randomUUID().toString(),
                time, time, PhotoStackOriginBurst, group.groupKey,
            )
        )
        dao.insertMembers(members.mapIndexed { i, m -> PhotoStackMemberEntity(m.key.volumeName, m.key.mediaStoreId, id, i) })
    }

    private suspend fun addLateArrivals(stack: PhotoStackEntity, free: List<BurstCandidate>) {
        val room = GalleryPhotoStackRepository.MaxMembers - dao.memberCount(stack.stackId)
        val added = free.take(room.coerceAtLeast(0))
        if (added.isEmpty()) return
        val start = dao.maxOrdinal(stack.stackId) + 1
        dao.insertMembers(added.mapIndexed { i, m -> PhotoStackMemberEntity(m.key.volumeName, m.key.mediaStoreId, stack.stackId, start + i) })
        dao.update(stack.copy(revision = UUID.randomUUID().toString(), updatedAtMillis = now()))
    }
}
