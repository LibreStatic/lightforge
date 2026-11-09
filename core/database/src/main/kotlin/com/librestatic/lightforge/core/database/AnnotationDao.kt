package com.librestatic.lightforge.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.flow.Flow

/** Largest id list bound into one statement; SQLite allows 999 variables on older versions. */
private const val IdChunk = 500

/** User tags, star rating and description of media items. Batch methods group keys by volume and chunk the ids. */
@Dao
interface AnnotationDao {
    @Query("SELECT * FROM media_tags WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId ORDER BY tag")
    fun observeTags(volumeName: String, mediaStoreId: Long): Flow<List<MediaTagEntity>>

    @Query("SELECT * FROM media_annotations WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    fun observeAnnotation(volumeName: String, mediaStoreId: Long): Flow<MediaAnnotationEntity?>

    @Query("SELECT * FROM media_tags WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId ORDER BY tag")
    suspend fun tagsOf(volumeName: String, mediaStoreId: Long): List<MediaTagEntity>

    @Query("SELECT * FROM media_annotations WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun annotationOf(volumeName: String, mediaStoreId: Long): MediaAnnotationEntity?

    @Query("SELECT * FROM media_tags WHERE volumeName=:volumeName AND mediaStoreId IN (:ids)")
    suspend fun tagsOfIds(volumeName: String, ids: List<Long>): List<MediaTagEntity>

    @Query("SELECT * FROM media_annotations WHERE volumeName=:volumeName AND mediaStoreId IN (:ids)")
    suspend fun annotationsOfIds(volumeName: String, ids: List<Long>): List<MediaAnnotationEntity>

    /** The tags of every item of [keys] (chunked), for a batch snapshot or the union shown in the batch sheet. */
    suspend fun tagsOfKeys(keys: Collection<MediaKey>): List<MediaTagEntity> =
        keys.groupBy { it.volumeName }.flatMap { (volume, group) ->
            group.map { it.mediaStoreId }.chunked(IdChunk).flatMap { tagsOfIds(volume, it) }
        }

    /** The annotation rows of [keys] (chunked); items without a row have no rating and no description. */
    suspend fun annotationsOfKeys(keys: Collection<MediaKey>): List<MediaAnnotationEntity> =
        keys.groupBy { it.volumeName }.flatMap { (volume, group) ->
            group.map { it.mediaStoreId }.chunked(IdChunk).flatMap { annotationsOfIds(volume, it) }
        }

    @Upsert
    suspend fun upsertAnnotation(annotation: MediaAnnotationEntity)

    @Query("DELETE FROM media_annotations WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun clearAnnotation(volumeName: String, mediaStoreId: Long): Int

    /** Stores [rating] (clamped to 0..5) and [description]; an item with neither keeps no row. */
    @Transaction
    suspend fun setAnnotation(key: MediaKey, rating: Int, description: String, nowMillis: Long) {
        val clamped = rating.coerceIn(0, MediaAnnotationEntity.MaxRating)
        val text = description.trim()
        if (clamped == 0 && text.isEmpty()) {
            clearAnnotation(key.volumeName, key.mediaStoreId)
        } else if (annotationExists(key.volumeName, key.mediaStoreId) || mediaExists(key.volumeName, key.mediaStoreId)) {
            upsertAnnotation(MediaAnnotationEntity(key.volumeName, key.mediaStoreId, clamped, text, nowMillis))
        }
    }

    /** Adds [displayTags] (normalized to their key) to every item of [keys] that exists; already present tags stay. */
    @Transaction
    suspend fun addTags(keys: Collection<MediaKey>, displayTags: Collection<String>) {
        val tags = displayTags.map { it.trim() to normalizeMediaTag(it) }.filter { it.second.isNotEmpty() }
            .distinctBy { it.second }
        if (tags.isEmpty()) return
        keys.groupBy { it.volumeName }.forEach { (volume, group) ->
            group.map { it.mediaStoreId }.chunked(IdChunk).forEach { ids ->
                tags.forEach { (display, tag) -> insertTag(volume, ids, tag, display) }
            }
        }
    }

    /** Removes [tags] (display or normalized form) from every item of [keys]. */
    @Transaction
    suspend fun removeTags(keys: Collection<MediaKey>, tags: Collection<String>) {
        val normalized = tags.map(::normalizeMediaTag).filter(String::isNotEmpty).distinct()
        if (normalized.isEmpty()) return
        keys.groupBy { it.volumeName }.forEach { (volume, group) ->
            group.map { it.mediaStoreId }.chunked(IdChunk).forEach { ids -> deleteTags(volume, ids, normalized) }
        }
    }

    /** Sets the rating of every item of [keys], keeping their descriptions; 0 clears the rating. */
    @Transaction
    suspend fun setRating(keys: Collection<MediaKey>, rating: Int, nowMillis: Long) {
        val clamped = rating.coerceIn(0, MediaAnnotationEntity.MaxRating)
        keys.groupBy { it.volumeName }.forEach { (volume, group) ->
            group.map { it.mediaStoreId }.chunked(IdChunk).forEach { ids ->
                if (clamped > 0) insertEmptyAnnotations(volume, ids, nowMillis)
                updateRating(volume, ids, clamped, nowMillis)
                deleteEmptyAnnotations(volume, ids)
            }
        }
    }

    /** Copies tags and annotation from [from] to [to] (a copy or move of the file); existing target tags stay. */
    @Transaction
    suspend fun copyAnnotations(from: MediaKey, to: MediaKey) {
        val tags = tagsOf(from.volumeName, from.mediaStoreId)
        if (tags.isNotEmpty()) addTags(listOf(to), tags.map { it.displayTag ?: it.tag })
        annotationOf(from.volumeName, from.mediaStoreId)?.let {
            setAnnotation(to, it.rating, it.description, it.updatedAtMillis)
        }
    }

    /** Every tag in use on visible media with its item count, most used first, for autocomplete. */
    @Query(
        """SELECT t.tag AS tag, MIN(t.displayTag) AS displayTag, COUNT(*) AS itemCount FROM media_tags t
            JOIN media_items m ON m.volumeName=t.volumeName AND m.mediaStoreId=t.mediaStoreId
            WHERE m.isAccessible=1 AND m.isTrashed=0
            GROUP BY t.tag ORDER BY itemCount DESC, t.tag ASC""",
    )
    fun observeTagCounts(): Flow<List<TagCountRow>>

    /** The ids among [ids] carrying all [tags] (normalized keys; [tagCount] is their number), for `tag:`. */
    @Query(
        """SELECT mediaStoreId FROM media_items WHERE volumeName=:volumeName AND isAccessible=1 AND isTrashed=0
            AND mediaStoreId IN (:ids)
            AND (SELECT COUNT(DISTINCT t.tag) FROM media_tags t WHERE t.volumeName=media_items.volumeName
                AND t.mediaStoreId=media_items.mediaStoreId AND t.tag IN (:tags))=:tagCount""",
    )
    suspend fun idsWithAllTags(volumeName: String, ids: List<Long>, tags: List<String>, tagCount: Int): List<Long>

    /** The ids among [ids] whose rating (0 when unrated) lies in [minRating]..[maxRating], for `rating:`. */
    @Query(
        """SELECT mediaStoreId FROM media_items WHERE volumeName=:volumeName AND isAccessible=1 AND isTrashed=0
            AND mediaStoreId IN (:ids)
            AND COALESCE((SELECT a.rating FROM media_annotations a WHERE a.volumeName=media_items.volumeName
                AND a.mediaStoreId=media_items.mediaStoreId),0) BETWEEN :minRating AND :maxRating""",
    )
    suspend fun idsWithRating(volumeName: String, ids: List<Long>, minRating: Int, maxRating: Int): List<Long>

    @Query("SELECT EXISTS(SELECT 1 FROM media_items WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId)")
    suspend fun mediaExists(volumeName: String, mediaStoreId: Long): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM media_annotations WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId)")
    suspend fun annotationExists(volumeName: String, mediaStoreId: Long): Boolean

    @Query(
        """INSERT OR IGNORE INTO media_tags(volumeName, mediaStoreId, tag, displayTag)
            SELECT volumeName, mediaStoreId, :tag, :displayTag FROM media_items
            WHERE volumeName=:volumeName AND mediaStoreId IN (:ids)""",
    )
    suspend fun insertTag(volumeName: String, ids: List<Long>, tag: String, displayTag: String)

    @Query("DELETE FROM media_tags WHERE volumeName=:volumeName AND mediaStoreId IN (:ids) AND tag IN (:tags)")
    suspend fun deleteTags(volumeName: String, ids: List<Long>, tags: List<String>): Int

    @Query(
        """INSERT OR IGNORE INTO media_annotations(volumeName, mediaStoreId, rating, description, updatedAtMillis, searchText)
            SELECT volumeName, mediaStoreId, 0, '', :nowMillis, '' FROM media_items
            WHERE volumeName=:volumeName AND mediaStoreId IN (:ids)""",
    )
    suspend fun insertEmptyAnnotations(volumeName: String, ids: List<Long>, nowMillis: Long)

    @Query(
        """UPDATE media_annotations SET rating=:rating, updatedAtMillis=:nowMillis
            WHERE volumeName=:volumeName AND mediaStoreId IN (:ids)""",
    )
    suspend fun updateRating(volumeName: String, ids: List<Long>, rating: Int, nowMillis: Long): Int

    @Query("DELETE FROM media_annotations WHERE volumeName=:volumeName AND mediaStoreId IN (:ids) AND rating=0 AND description=''")
    suspend fun deleteEmptyAnnotations(volumeName: String, ids: List<Long>): Int
}
