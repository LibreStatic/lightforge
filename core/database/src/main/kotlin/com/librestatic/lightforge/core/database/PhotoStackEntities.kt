package com.librestatic.lightforge.core.database

import androidx.paging.PagingSource
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "photo_stacks", indices = [Index(value = ["burstKey"])])
data class PhotoStackEntity(
    @PrimaryKey val stackId: String,
    val title: String?,
    val coverVolumeName: String,
    val coverMediaStoreId: Long,
    val revision: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    /** [PhotoStackOriginUser] for stacks the user made or edited, [PhotoStackOriginBurst] while an untouched camera burst. */
    @ColumnInfo(defaultValue = "'user'") val origin: String = PhotoStackOriginUser,
    /** Detector key of the burst this stack was created from; kept after the user takes the stack over. */
    val burstKey: String? = null,
)

const val PhotoStackOriginUser = "user"
const val PhotoStackOriginBurst = "burst"

/** A media row that might belong to a camera burst, with its current stack state. */
data class BurstCandidateRow(
    val volumeName: String,
    val mediaStoreId: Long,
    val displayName: String?,
    val relativePath: String?,
    val dateTakenMillis: Long?,
    val stackId: String?,
    val excluded: Boolean,
)

@Entity(
    tableName = "photo_stack_members",
    primaryKeys = ["volumeName", "mediaStoreId"],
    indices = [Index(value = ["stackId", "ordinal"])],
    foreignKeys =
        [
            ForeignKey(
                entity = PhotoStackEntity::class,
                parentColumns = ["stackId"],
                childColumns = ["stackId"],
                onDelete = ForeignKey.CASCADE,
            ),
            ForeignKey(
                entity = MediaItemEntity::class,
                parentColumns = ["volumeName", "mediaStoreId"],
                childColumns = ["volumeName", "mediaStoreId"],
                onDelete = ForeignKey.CASCADE,
            ),
        ],
)
data class PhotoStackMemberEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val stackId: String,
    val ordinal: Int,
)

/** Explicit separation is independent of replaceable similarity analysis. */
@Entity(
    tableName = "photo_stack_exclusions",
    primaryKeys = ["volumeName", "mediaStoreId"],
    foreignKeys =
        [
            ForeignKey(
                entity = MediaItemEntity::class,
                parentColumns = ["volumeName", "mediaStoreId"],
                childColumns = ["volumeName", "mediaStoreId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class PhotoStackExclusionEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val separatedAtMillis: Long,
)

data class PhotoStackPhoto(
    @Embedded val media: MediaItemEntity,
    val detailScore: Float?,
    val similarity: Float?,
)

/** One visible photo of a stack for the viewer; a query projection, not a table. */
data class ViewerStackRow(
    @Embedded val media: MediaItemEntity,
    val viewerStackId: String,
    val viewerStackCover: Boolean,
)

data class PhotoStackSummary(
    @Embedded val stack: PhotoStackEntity,
    val totalCount: Long,
    val availableCount: Long,
    val displayCoverVolumeName: String?,
    val displayCoverMediaStoreId: Long?,
    val displayCoverGeneration: Long?,
)

data class PhotoStackSuggestion(
    val clusterId: String,
    val algorithmVersion: String,
    val memberCount: Long,
    val recommendedVolumeName: String,
    val recommendedMediaStoreId: Long,
)

internal const val StackSuggestionFrom =
    """ FROM similarity_memberships sm
JOIN media_items m ON m.volumeName=sm.volumeName AND m.mediaStoreId=sm.mediaStoreId
JOIN similarity_features f ON f.volumeName=m.volumeName AND f.mediaStoreId=m.mediaStoreId AND f.generationModified=m.generationModified
WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType=1
AND NOT EXISTS(SELECT 1 FROM photo_stack_members p WHERE p.volumeName=m.volumeName AND p.mediaStoreId=m.mediaStoreId)
AND NOT EXISTS(SELECT 1 FROM photo_stack_exclusions x WHERE x.volumeName=m.volumeName AND x.mediaStoreId=m.mediaStoreId)
AND NOT EXISTS(SELECT 1 FROM similarity_exclusions x WHERE x.volumeName=m.volumeName AND x.mediaStoreId=m.mediaStoreId) """

@Dao
interface PhotoStackDao {
    @Query(
        """WITH ranked AS (
        SELECT p.stackId,m.volumeName,m.mediaStoreId,m.generationModified,
            COUNT(*) OVER(PARTITION BY p.stackId) AS availableCount,
            ROW_NUMBER() OVER(PARTITION BY p.stackId ORDER BY
                (m.volumeName=s.coverVolumeName AND m.mediaStoreId=s.coverMediaStoreId) DESC,p.ordinal,m.volumeName,m.mediaStoreId) AS keepRank
        FROM photo_stack_members p JOIN photo_stacks s ON s.stackId=p.stackId
        JOIN media_items m ON m.volumeName=p.volumeName AND m.mediaStoreId=p.mediaStoreId
        WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType=1)
        SELECT s.*, (SELECT COUNT(*) FROM photo_stack_members p WHERE p.stackId=s.stackId) AS totalCount,
            coalesce(r.availableCount,0) AS availableCount, r.volumeName AS displayCoverVolumeName,
            r.mediaStoreId AS displayCoverMediaStoreId, r.generationModified AS displayCoverGeneration
        FROM photo_stacks s LEFT JOIN ranked r ON r.stackId=s.stackId AND r.keepRank=1
        ORDER BY s.updatedAtMillis DESC,s.stackId"""
    )
    fun pages(): PagingSource<Int, PhotoStackSummary>

    @Query(
        """WITH ranked AS (
        SELECT sm.clusterId,f.algorithmVersion,m.volumeName AS recommendedVolumeName,m.mediaStoreId AS recommendedMediaStoreId,
            COUNT(*) OVER(PARTITION BY sm.clusterId,f.algorithmVersion) AS memberCount,
            ROW_NUMBER() OVER(PARTITION BY sm.clusterId,f.algorithmVersion ORDER BY m.isFavorite DESC,
                f.blurScore DESC,(CAST(m.width AS INTEGER)*m.height) DESC,sm.bestScore DESC,m.volumeName,m.mediaStoreId) AS keepRank
        """ +
            StackSuggestionFrom +
            """ )
        SELECT clusterId,algorithmVersion,memberCount,recommendedVolumeName,recommendedMediaStoreId
        FROM ranked WHERE keepRank=1 AND memberCount BETWEEN 2 AND 500 ORDER BY clusterId,algorithmVersion"""
    )
    fun suggestions(): PagingSource<Int, PhotoStackSuggestion>

    @Query(
        "SELECT m.*,f.blurScore AS detailScore,sm.bestScore AS similarity " +
            StackSuggestionFrom +
            " AND sm.clusterId=:clusterId AND f.algorithmVersion=:algorithmVersion ORDER BY m.volumeName,m.mediaStoreId LIMIT 501"
    )
    suspend fun suggestionMembers(
        clusterId: String,
        algorithmVersion: String,
    ): List<PhotoStackPhoto>

    @Query("SELECT * FROM photo_stacks WHERE stackId=:id")
    fun observe(id: String): Flow<PhotoStackEntity?>

    /** Cheap name prefilter (no file access): Pixel/Motorola/Xiaomi `BURST` names and Samsung `YYYYMMDD_HHMMSS_nnn` and OpenCineCam `OCC_<uuid>_nn`. */
    @Query(
        """SELECT m.volumeName,m.mediaStoreId,m.displayName,m.relativePath,m.dateTakenMillis,
        (SELECT p.stackId FROM photo_stack_members p WHERE p.volumeName=m.volumeName AND p.mediaStoreId=m.mediaStoreId) AS stackId,
        EXISTS(SELECT 1 FROM photo_stack_exclusions x WHERE x.volumeName=m.volumeName AND x.mediaStoreId=m.mediaStoreId) AS excluded
        FROM media_items m
        WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType=1 AND (m.displayName LIKE '%burst%'
            OR m.displayName GLOB '[0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9]_[0-9][0-9][0-9].*'
            OR m.displayName GLOB 'OCC_????????-????-????-????-????????????_[0-9][0-9]*')
        ORDER BY m.volumeName,m.relativePath,m.displayName,m.mediaStoreId"""
    )
    suspend fun burstCandidates(): List<BurstCandidateRow>

    @Query("SELECT * FROM photo_stacks WHERE burstKey=:key ORDER BY origin='burst' DESC LIMIT 1")
    suspend fun burstStack(key: String): PhotoStackEntity?

    @Query("SELECT COALESCE(MAX(ordinal),-1) FROM photo_stack_members WHERE stackId=:id")
    suspend fun maxOrdinal(id: String): Int

    @Query("SELECT COUNT(*) FROM photo_stack_members WHERE stackId=:id")
    suspend fun memberCount(id: String): Int

    /** Members go with it (cascade); deliberately leaves photo_stack_exclusions alone. */
    @Query("DELETE FROM photo_stacks WHERE origin='burst'") suspend fun dissolveBursts()

    @Query("SELECT * FROM photo_stacks WHERE stackId=:id")
    suspend fun get(id: String): PhotoStackEntity?

    @Query("SELECT COUNT(*) FROM photo_stacks") fun count(): Flow<Long>

    @Insert suspend fun insert(stack: PhotoStackEntity)

    @Update suspend fun update(stack: PhotoStackEntity)

    @Insert suspend fun insertMembers(members: List<PhotoStackMemberEntity>)

    @Query(
        "SELECT * FROM photo_stack_members WHERE stackId=:id ORDER BY ordinal,volumeName,mediaStoreId LIMIT 501"
    )
    suspend fun rawMembers(id: String): List<PhotoStackMemberEntity>

    @Query("SELECT * FROM photo_stack_members")
    fun observeMembers(): Flow<List<PhotoStackMemberEntity>>

    @Query("SELECT * FROM photo_stack_members WHERE volumeName=:volume AND mediaStoreId=:id")
    suspend fun membership(volume: String, id: Long): PhotoStackMemberEntity?

    @Query("DELETE FROM photo_stack_members WHERE volumeName=:volume AND mediaStoreId=:id")
    suspend fun removeMember(volume: String, id: Long)

    @Query("DELETE FROM photo_stacks WHERE stackId=:id") suspend fun dissolve(id: String)

    @Upsert suspend fun exclude(exclusion: PhotoStackExclusionEntity)

    @Query("DELETE FROM photo_stack_exclusions WHERE volumeName=:volume AND mediaStoreId=:id")
    suspend fun allowSuggestion(volume: String, id: Long)

    @RawQuery suspend fun viewerStackRows(query: SupportSQLiteQuery): List<ViewerStackRow>

    @Query(
        "SELECT m.* FROM photo_stack_exclusions e JOIN media_items m ON m.volumeName=e.volumeName AND m.mediaStoreId=e.mediaStoreId WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType=1 ORDER BY e.separatedAtMillis DESC,m.volumeName,m.mediaStoreId"
    )
    fun separated(): PagingSource<Int, MediaItemEntity>

    @Query(
        """SELECT m.*, f.blurScore AS detailScore,
        CASE WHEN f.mediaStoreId IS NOT NULL THEN sm.bestScore ELSE NULL END AS similarity
        FROM photo_stack_members p JOIN media_items m ON m.volumeName=p.volumeName AND m.mediaStoreId=p.mediaStoreId
        LEFT JOIN similarity_features f ON f.volumeName=m.volumeName AND f.mediaStoreId=m.mediaStoreId AND f.generationModified=m.generationModified
        LEFT JOIN similarity_memberships sm ON sm.volumeName=f.volumeName AND sm.mediaStoreId=f.mediaStoreId
        WHERE p.stackId=:id AND m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType=1
        ORDER BY p.ordinal,m.volumeName,m.mediaStoreId LIMIT 500"""
    )
    fun members(id: String): Flow<List<PhotoStackPhoto>>
}
