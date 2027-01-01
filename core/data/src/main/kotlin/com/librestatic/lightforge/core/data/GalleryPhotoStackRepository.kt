package com.librestatic.lightforge.core.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.room.withTransaction
import com.librestatic.lightforge.core.database.*
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Explicit user stacks survive replaceable similarity features and cluster IDs. */
data class PhotoStackPreview
internal constructor(val suggestion: PhotoStackSuggestion, val photos: List<PhotoStackPhoto>)

/** A stack as it was before a change, so the change can be undone. */
data class PhotoStackSnapshot
internal constructor(internal val stack: PhotoStackEntity, internal val members: List<PhotoStackMemberEntity>) {
    val revision: String get() = stack.revision
}

class PhotoStackChanged : IllegalStateException("PhotoStackChanged")

class GalleryPhotoStackRepository(
    private val database: GalleryDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.photoStackDao()

    /** The stack of every photo that is in one. */
    fun stackOfPhotos(): kotlinx.coroutines.flow.Flow<Map<MediaKey, String>> = dao.observeMembers().map { members ->
        members.associate { MediaKey(it.volumeName, it.mediaStoreId) to it.stackId }
    }

    fun saved() =
        Pager(
                PagingConfig(20, initialLoadSize = 40, enablePlaceholders = false, maxSize = 120),
                pagingSourceFactory = dao::pages,
            )
            .flow

    fun suggestions() =
        Pager(
                PagingConfig(20, initialLoadSize = 40, enablePlaceholders = false, maxSize = 120),
                pagingSourceFactory = dao::suggestions,
            )
            .flow

    fun separated() =
        Pager(
                PagingConfig(40, initialLoadSize = 60, enablePlaceholders = false, maxSize = 200),
                pagingSourceFactory = dao::separated,
            )
            .flow

    fun count() = dao.count()

    fun observe(id: String) = dao.observe(id)

    fun members(id: String) = dao.members(id)

    /** The photos of [id] that can be shown now, in the stack's order. */
    fun photos(id: String): Flow<List<TimelineMedia>> = dao.members(id).map { rows -> rows.map { it.media.toTimelineMedia() } }

    /** The photo that opens the stack: its cover, or the first photo when the cover is not available. */
    suspend fun openingPhoto(id: String): TimelineMedia? {
        val stack = dao.get(id) ?: return null
        val photos = photos(id).first()
        return photos.firstOrNull { it.key == MediaKey(stack.coverVolumeName, stack.coverMediaStoreId) } ?: photos.firstOrNull()
    }

    suspend fun snapshot(id: String): PhotoStackSnapshot? =
        database.withTransaction { dao.get(id)?.let { PhotoStackSnapshot(it, dao.rawMembers(id)) } }

    /**
     * Whether moving [keys] to the trash leaves a stack with other photos to show. Then the index has to know at
     * once: the grid shows a stack as one item and only the index can pick the photo that stands for the rest.
     */
    suspend fun leavesPartOfAStack(keys: Set<MediaKey>): Boolean = database.withTransaction {
        keys.mapNotNullTo(HashSet()) { dao.membership(it.volumeName, it.mediaStoreId)?.stackId }
            .any { id -> dao.rawMembers(id).any { MediaKey(it.volumeName, it.mediaStoreId) !in keys && it.isShown() } }
    }

    private suspend fun PhotoStackMemberEntity.isShown() = database.documentDao().get(volumeName, mediaStoreId) != null

    /**
     * Puts a changed or removed stack back as it was, with the photos that are still free to join it. Those in the
     * trash or on a drive that is not connected stay in it too: they are part of the stack when they come back.
     */
    suspend fun restore(snapshot: PhotoStackSnapshot) =
        database.withTransaction {
            val id = snapshot.stack.stackId
            val members = snapshot.members.filter { member ->
                database.libraryDao().media(member.volumeName, member.mediaStoreId) != null &&
                    dao.membership(member.volumeName, member.mediaStoreId).let { it == null || it.stackId == id }
            }
            if (members.size < 2) throw PhotoStackChanged()
            val cover = members.firstOrNull {
                it.volumeName == snapshot.stack.coverVolumeName && it.mediaStoreId == snapshot.stack.coverMediaStoreId
            } ?: members.first()
            // Its members go with it.
            dao.dissolve(id)
            dao.insert(
                snapshot.stack.copy(
                    coverVolumeName = cover.volumeName,
                    coverMediaStoreId = cover.mediaStoreId,
                    revision = UUID.randomUUID().toString(),
                    updatedAtMillis = now(),
                )
            )
            dao.insertMembers(members)
            members.forEach { dao.allowSuggestion(it.volumeName, it.mediaStoreId) }
        }

    suspend fun preview(suggestion: PhotoStackSuggestion): PhotoStackPreview =
        database.withTransaction {
            val photos = dao.suggestionMembers(suggestion.clusterId, suggestion.algorithmVersion)
            if (photos.size !in 2..MaxMembers) throw PhotoStackChanged()
            PhotoStackPreview(suggestion, photos)
        }

    suspend fun save(preview: PhotoStackPreview, cover: MediaKey): String =
        database.withTransaction {
            val current =
                dao.suggestionMembers(
                    preview.suggestion.clusterId,
                    preview.suggestion.algorithmVersion,
                )
            fun signature(photos: List<PhotoStackPhoto>) =
                photos.map { it.key() to it.media.generationModified }
            if (signature(current) != signature(preview.photos)) throw PhotoStackChanged()
            create(current.map { it.key() }, cover)
        }

    suspend fun create(
        keys: List<MediaKey>,
        cover: MediaKey = keys.first(),
        title: String? = null,
    ): String =
        database.withTransaction {
            require(
                keys.size in 2..MaxMembers && keys.distinct().size == keys.size && cover in keys
            )
            for (key in keys) {
                checkNotNull(database.documentDao().get(key.volumeName, key.mediaStoreId)) {
                    "StackPhotoUnavailable"
                }
                check(dao.membership(key.volumeName, key.mediaStoreId) == null) {
                    "PhotoAlreadyStacked"
                }
            }
            val time = now()
            val id = UUID.randomUUID().toString()
            dao.insert(
                PhotoStackEntity(
                    id,
                    normalizeTitle(title),
                    cover.volumeName,
                    cover.mediaStoreId,
                    UUID.randomUUID().toString(),
                    time,
                    time,
                )
            )
            dao.insertMembers(
                keys.mapIndexed { index, key ->
                    PhotoStackMemberEntity(key.volumeName, key.mediaStoreId, id, index)
                }
            )
            id
        }

    /**
     * Groups camera bursts into stacks ([enabled]) or removes the untouched ones; one transaction, no file
     * access. Stacks the user edited keep their photos and are never touched.
     */
    suspend fun syncBursts(enabled: Boolean) = BurstStackIndexer(database, now).sync(enabled)

    suspend fun setCover(id: String, revision: String, key: MediaKey) =
        database.withTransaction {
            val stack = current(id, revision)
            check(dao.membership(key.volumeName, key.mediaStoreId)?.stackId == id)
            checkNotNull(database.documentDao().get(key.volumeName, key.mediaStoreId))
            dao.update(
                stack.copy(
                    coverVolumeName = key.volumeName,
                    coverMediaStoreId = key.mediaStoreId,
                    revision = UUID.randomUUID().toString(),
                    updatedAtMillis = now(),
                    origin = PhotoStackOriginUser,
                )
            )
        }

    suspend fun rename(id: String, revision: String, title: String?) =
        database.withTransaction {
            dao.update(
                current(id, revision)
                    .copy(
                        title = normalizeTitle(title),
                        revision = UUID.randomUUID().toString(),
                        updatedAtMillis = now(),
                        origin = PhotoStackOriginUser,
                    )
            )
        }

    /** Separating changes only references, never files, favorites, archives or album membership. */
    suspend fun separate(id: String, revision: String, key: MediaKey): Boolean =
        database.withTransaction {
            val stack = current(id, revision)
            check(dao.membership(key.volumeName, key.mediaStoreId)?.stackId == id)
            dao.exclude(PhotoStackExclusionEntity(key.volumeName, key.mediaStoreId, now()))
            dao.removeMember(key.volumeName, key.mediaStoreId)
            val remaining = dao.rawMembers(id)
            if (remaining.size < 2) {
                dao.dissolve(id)
                false
            } else {
                val cover =
                    remaining.firstOrNull {
                        it.volumeName == stack.coverVolumeName &&
                            it.mediaStoreId == stack.coverMediaStoreId
                    } ?: remaining.first()
                dao.update(
                    stack.copy(
                        coverVolumeName = cover.volumeName,
                        coverMediaStoreId = cover.mediaStoreId,
                        revision = UUID.randomUUID().toString(),
                        updatedAtMillis = now(),
                        origin = PhotoStackOriginUser,
                    )
                )
                true
            }
        }

    suspend fun dissolve(id: String, revision: String) =
        database.withTransaction {
            current(id, revision)
            dao.rawMembers(id).forEach {
                dao.exclude(PhotoStackExclusionEntity(it.volumeName, it.mediaStoreId, now()))
            }
            dao.dissolve(id)
        }

    suspend fun allowSuggestion(key: MediaKey) =
        database.withTransaction { dao.allowSuggestion(key.volumeName, key.mediaStoreId) }

    private suspend fun current(id: String, revision: String): PhotoStackEntity {
        val stack = dao.get(id)
        if (stack == null || stack.revision != revision) throw PhotoStackChanged()
        return stack
    }

    companion object {
        const val MaxMembers = 500

        fun normalizeTitle(title: String?): String? {
            val normalized = title?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }
            require(normalized == null || normalized.length <= 80)
            return normalized
        }
    }
}

fun PhotoStackPhoto.key() = MediaKey(media.volumeName, media.mediaStoreId)
