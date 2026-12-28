package com.librestatic.lightforge.core.data

import androidx.room.withTransaction
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MomentCoverEntity
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentMemberEntity
import com.librestatic.lightforge.core.model.MediaKey

/** A photo the memory editor can show. [special] ones are screenshots or documents. */
data class MomentEditSource(val media: MediaItemEntity, val special: Boolean) {
    val key: MediaKey get() = MediaKey(media.volumeName, media.mediaStoreId)
}

/** A memory as it was when its editor opened. Photos that cannot be shown now are not listed. */
data class MomentEditDraft(val moment: MomentEntity, val sources: List<MomentEditSource>, val cover: MediaKey?)

/**
 * Everything the person changed, saved at once.
 *
 * @property seen The photos the editor listed when it opened: only these can be removed.
 * @property order Photos to keep and to add, in order.
 */
data class MomentEditRequest(
    val momentId: String,
    val title: String,
    val seen: List<MediaKey>,
    val order: List<MediaKey>,
    val cover: MediaKey,
    val includeSpecialMedia: Boolean,
)

enum class MomentEditResult { Saved, Unavailable }

/** Opens and saves the editor of an existing memory. Original photos are never touched. */
class MomentEditRepository(
    private val database: GalleryDatabase,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.momentDao()

    suspend fun open(momentId: String): MomentEditDraft? = database.withTransaction {
        database.memoryExclusionDao().captureCurrentPersonMatches()
        val moment = dao.moment(momentId)?.takeUnless { it.state == "DISMISSED" } ?: return@withTransaction null
        val sources = dao.allMembers(momentId).mapNotNull { source(MediaKey(it.volumeName, it.mediaStoreId)) }
        val cover = dao.cover(momentId)?.let { MediaKey(it.volumeName, it.mediaStoreId) }
        MomentEditDraft(moment, sources, cover?.takeIf { key -> sources.any { it.key == key } })
    }

    /** The photos among [keys] that a memory can use now, in the same order. */
    suspend fun sources(keys: List<MediaKey>): List<MomentEditSource> = database.withTransaction {
        database.memoryExclusionDao().captureCurrentPersonMatches()
        keys.distinct().mapNotNull { source(it) }
    }

    /**
     * Saves the whole edit or nothing. Photos of the memory that the editor did not list (in the
     * trash, or hidden from memories) keep their place, so they come back when they are available.
     */
    suspend fun save(request: MomentEditRequest): MomentEditResult {
        val order = request.order.toList()
        require(order.isNotEmpty() && order.distinct().size == order.size) { "A memory needs unique photos" }
        require(request.title.trim().length <= MaxTitleLength) { "Memory title is too long" }
        return database.withTransaction {
            database.memoryExclusionDao().captureCurrentPersonMatches()
            val moment = dao.moment(request.momentId)?.takeUnless { it.state == "DISMISSED" }
                ?: return@withTransaction MomentEditResult.Unavailable
            val current = dao.allMembers(moment.momentId)
            val byKey = current.associateBy { MediaKey(it.volumeName, it.mediaStoreId) }
            val media = order.map { key ->
                source(key) ?: return@withTransaction MomentEditResult.Unavailable
            }
            // Documents stay in the memory without being shown; other screenshots leave it, as when creating one.
            val kept = media.filter { request.includeSpecialMedia || !it.special || isDocument(it.key) }
            val shown = kept.filter { request.includeSpecialMedia || !it.special }
            if (shown.none { it.key == request.cover }) return@withTransaction MomentEditResult.Unavailable
            if (order.any { it !in byKey } && kept.size > ManualMomentRepository.MaxPhotos)
                return@withTransaction MomentEditResult.Unavailable
            val keptKeys = kept.mapTo(HashSet()) { it.key }
            val seen = request.seen.toSet()
            val members = kept.mapTo(ArrayList(current.size)) { photo ->
                byKey[photo.key] ?: MomentMemberEntity(moment.momentId, 0, photo.media.volumeName, photo.media.mediaStoreId,
                    photo.media.generationModified, "MANUAL", 1f)
            }
            current.forEachIndexed { index, member ->
                val key = MediaKey(member.volumeName, member.mediaStoreId)
                if (key !in keptKeys && key !in seen && key !in order) members.add(index.coerceAtMost(members.size), member)
            }
            val now = nowMillis()
            val title = request.title.trim()
            val sameMembers = members.map { it.volumeName to it.mediaStoreId }.toSet() ==
                current.map { it.volumeName to it.mediaStoreId }.toSet()
            dao.upsertMoment(moment.copy(
                state = "SAVED",
                title = title.ifEmpty { null },
                titleMode = when (title) {
                    "" -> "AUTO"
                    moment.title -> moment.titleMode
                    else -> "USER"
                },
                startMillis = if (sameMembers) moment.startMillis else shown.minOf { it.media.timelineSortMillis },
                endMillis = if (sameMembers) moment.endMillis else shown.maxOf { it.media.timelineSortMillis },
                includeSpecialMedia = request.includeSpecialMedia,
                isUserEdited = true,
                updatedAtMillis = now,
            ))
            dao.deleteMembers(moment.momentId)
            dao.insertMembers(members.mapIndexed { index, member -> member.copy(ordinal = index) })
            dao.upsertCover(MomentCoverEntity(moment.momentId, request.cover.volumeName, request.cover.mediaStoreId, true))
            MomentEditResult.Saved
        }
    }

    private suspend fun source(key: MediaKey): MomentEditSource? =
        dao.manualSource(key.volumeName, key.mediaStoreId)?.let { media ->
            MomentEditSource(media, media.isScreenshotLike() || isDocument(key))
        }

    private suspend fun isDocument(key: MediaKey): Boolean = dao.isConfirmedDocument(key.volumeName, key.mediaStoreId)

    companion object {
        const val MaxTitleLength = 120
    }
}
