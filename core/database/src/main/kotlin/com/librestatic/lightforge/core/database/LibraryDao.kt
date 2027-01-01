package com.librestatic.lightforge.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @RawQuery(observedEntities = [MediaItemEntity::class, ArchivedMediaEntity::class,
        PhotoStackEntity::class, PhotoStackMemberEntity::class])
    fun rawStackTimelinePagingSource(query: SupportSQLiteQuery): androidx.paging.PagingSource<Int, StackTimelineRow>

    @RawQuery
    suspend fun stackTimelinePage(query: SupportSQLiteQuery): List<StackTimelineRow>

    @RawQuery
    suspend fun stackTimelineSelection(query: SupportSQLiteQuery): List<MediaItemEntity>

    @RawQuery(observedEntities = [MediaItemEntity::class, ArchivedMediaEntity::class])
    fun rawTimelinePagingSource(query: SupportSQLiteQuery): androidx.paging.PagingSource<Int, MediaItemEntity>

    /** The photos of one album or folder by position, so that a grid can jump to any of them. */
    @RawQuery(observedEntities = [MediaItemEntity::class, ArchivedMediaEntity::class, VirtualAlbumMediaEntity::class])
    fun rawAlbumPagingSource(query: SupportSQLiteQuery): androidx.paging.PagingSource<Int, MediaItemEntity>

    /** The days of the photos that [rawAlbumPagingSource] shows. */
    @RawQuery(observedEntities = [MediaItemEntity::class, ArchivedMediaEntity::class, VirtualAlbumMediaEntity::class])
    fun albumDayCounts(query: SupportSQLiteQuery): Flow<List<TimelineDayCountRow>>

    @RawQuery
    suspend fun albumRows(query: SupportSQLiteQuery): List<MediaItemEntity>

    @Query(
        "SELECT * FROM media_items WHERE isAccessible=1 AND isTrashed=0 AND isFavorite=1 " +
            "ORDER BY volumeName, mediaStoreId",
    )
    suspend fun favoriteMediaForBackup(): List<MediaItemEntity>

    /** Every live item, for scheduled own-server backup; the engine filters by scope and ledger. */
    @Query("SELECT * FROM media_items WHERE isAccessible=1 AND isTrashed=0")
    suspend fun scheduledBackupCandidates(): List<MediaItemEntity>

    /** Folders offered as the scope of scheduled backup. */
    @Query(
        "SELECT bucketId, MAX(bucketDisplayName) AS name, COUNT(*) AS itemCount FROM media_items " +
            "WHERE bucketId IS NOT NULL AND isAccessible=1 AND isTrashed=0 " +
            "GROUP BY bucketId ORDER BY LOWER(MAX(bucketDisplayName))",
    )
    suspend fun scheduledBackupAlbums(): List<BackupAlbumRow>

    @Query(
        "SELECT * FROM media_items WHERE isAccessible=1 AND isTrashed=0 " +
            "AND displayName IS :displayName AND mimeType IS :mimeType AND sizeBytes=:sizeBytes LIMIT 3",
    )
    suspend fun mediaByBackupFingerprint(
        displayName: String?,
        mimeType: String?,
        sizeBytes: Long,
    ): List<MediaItemEntity>

    @Upsert
    suspend fun upsertVideoPlaybackPosition(position: VideoPlaybackPositionEntity)

    @Query(
        "SELECT * FROM video_playback_positions WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId",
    )
    suspend fun videoPlaybackPosition(volumeName: String, mediaStoreId: Long): VideoPlaybackPositionEntity?

    @Query(
        "DELETE FROM video_playback_positions WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId",
    )
    suspend fun deleteVideoPlaybackPosition(volumeName: String, mediaStoreId: Long): Int

    @Query(
        "SELECT " +
            "(SELECT COUNT(DISTINCT l.volumeName || ':' || l.mediaStoreId) FROM media_labels l " +
            "JOIN media_items m ON m.volumeName=l.volumeName AND m.mediaStoreId=l.mediaStoreId " +
            "WHERE l.canonicalLabel='dog' AND m.isAccessible=1 AND m.isTrashed=0 AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel='dog')) AS dogCount, " +
            "(SELECT COUNT(DISTINCT l.volumeName || ':' || l.mediaStoreId) FROM media_labels l " +
            "JOIN media_items m ON m.volumeName=l.volumeName AND m.mediaStoreId=l.mediaStoreId " +
            "WHERE l.canonicalLabel='cat' AND m.isAccessible=1 AND m.isTrashed=0 AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel='cat')) AS catCount, " +
            "(SELECT l.volumeName FROM media_labels l " +
            "JOIN media_items m ON m.volumeName=l.volumeName AND m.mediaStoreId=l.mediaStoreId " +
            "WHERE l.canonicalLabel='dog' AND m.isAccessible=1 AND m.isTrashed=0 AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel='dog') " +
            "ORDER BY EXISTS (SELECT 1 FROM media_labels o WHERE o.volumeName=l.volumeName " +
            "AND o.mediaStoreId=l.mediaStoreId AND o.canonicalLabel='cat'), m.timelineSortMillis DESC LIMIT 1) AS dogCoverVolumeName, " +
            "(SELECT l.mediaStoreId FROM media_labels l " +
            "JOIN media_items m ON m.volumeName=l.volumeName AND m.mediaStoreId=l.mediaStoreId " +
            "WHERE l.canonicalLabel='dog' AND m.isAccessible=1 AND m.isTrashed=0 AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel='dog') " +
            "ORDER BY EXISTS (SELECT 1 FROM media_labels o WHERE o.volumeName=l.volumeName " +
            "AND o.mediaStoreId=l.mediaStoreId AND o.canonicalLabel='cat'), m.timelineSortMillis DESC LIMIT 1) AS dogCoverMediaStoreId, " +
            "(SELECT l.volumeName FROM media_labels l " +
            "JOIN media_items m ON m.volumeName=l.volumeName AND m.mediaStoreId=l.mediaStoreId " +
            "WHERE l.canonicalLabel='cat' AND m.isAccessible=1 AND m.isTrashed=0 AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel='cat') " +
            "ORDER BY EXISTS (SELECT 1 FROM media_labels o WHERE o.volumeName=l.volumeName " +
            "AND o.mediaStoreId=l.mediaStoreId AND o.canonicalLabel='dog'), m.timelineSortMillis DESC LIMIT 1) AS catCoverVolumeName, " +
            "(SELECT l.mediaStoreId FROM media_labels l " +
            "JOIN media_items m ON m.volumeName=l.volumeName AND m.mediaStoreId=l.mediaStoreId " +
            "WHERE l.canonicalLabel='cat' AND m.isAccessible=1 AND m.isTrashed=0 AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel='cat') " +
            "ORDER BY EXISTS (SELECT 1 FROM media_labels o WHERE o.volumeName=l.volumeName " +
            "AND o.mediaStoreId=l.mediaStoreId AND o.canonicalLabel='dog'), m.timelineSortMillis DESC LIMIT 1) AS catCoverMediaStoreId",
    )
    fun petCollectionSummaryFlow(): Flow<PetCollectionSummaryRow>

    /** The photos of servers with each kind of pet, and the newest one of them. */
    @Query(
        "SELECT l.canonicalLabel, COUNT(*) AS photos, s.itemId AS newestId, MAX(s.timelineSortMillis) AS newestSortMillis " +
            "FROM media_labels l JOIN server_items s ON s.itemId=l.mediaStoreId " +
            "WHERE l.volumeName='$ServerItemsVolume' AND l.canonicalLabel IN ('dog','cat') AND s.missingSinceMillis IS NULL AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions x WHERE x.canonicalLabel=l.canonicalLabel) GROUP BY l.canonicalLabel",
    )
    fun serverPetsFlow(): Flow<List<ServerPetsRow>>

    @Query(
        "SELECT m.* FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 AND EXISTS " +
            "(SELECT 1 FROM media_labels l WHERE l.volumeName=m.volumeName AND l.mediaStoreId=m.mediaStoreId " +
            "AND l.canonicalLabel=:canonicalLabel) AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel=:canonicalLabel) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit OFFSET :offset",
    )
    suspend fun labeledMedia(canonicalLabel: String, limit: Int, offset: Int): List<MediaItemEntity>

    /** [labeledMedia] continued after the given row, so items that left the list meanwhile do not shift the pages. */
    @Query(
        "SELECT m.* FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 AND EXISTS " +
            "(SELECT 1 FROM media_labels l WHERE l.volumeName=m.volumeName AND l.mediaStoreId=m.mediaStoreId " +
            "AND l.canonicalLabel=:canonicalLabel) AND NOT EXISTS " +
            "(SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel=:canonicalLabel) " +
            "AND (m.timelineSortMillis<:afterSort OR (m.timelineSortMillis=:afterSort AND (m.mediaStoreId<:afterId " +
            "OR (m.mediaStoreId=:afterId AND m.volumeName<:afterVolume)))) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun labeledMediaAfter(
        canonicalLabel: String, afterSort: Long, afterId: Long, afterVolume: String, limit: Int,
    ): List<MediaItemEntity>

    /** [labeledMediaAfter] for the photos of servers. */
    @Query(
        "SELECT m.* FROM ($ServerItemsAsMedia) m WHERE m.mediaStoreId IN " +
            "(SELECT l.mediaStoreId FROM media_labels l WHERE l.volumeName='$ServerItemsVolume' AND l.canonicalLabel=:canonicalLabel) " +
            "AND NOT EXISTS (SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel=:canonicalLabel) " +
            "AND (m.timelineSortMillis<:afterSort OR (m.timelineSortMillis=:afterSort AND (m.mediaStoreId<:afterId " +
            "OR (m.mediaStoreId=:afterId AND m.volumeName<:afterVolume)))) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC LIMIT :limit",
    )
    suspend fun labeledServerMediaAfter(
        canonicalLabel: String, afterSort: Long, afterId: Long, afterVolume: String, limit: Int,
    ): List<MediaItemEntity>

    /**
     * The ids among [ids] whose current version was already looked at by the label recogniser without finding
     * [canonicalLabel]. Empty while the person has turned that label off, because then nothing is recorded for it.
     */
    @Query(
        """SELECT r.mediaStoreId FROM media_label_runs r
            JOIN media_items m ON m.volumeName=r.volumeName AND m.mediaStoreId=r.mediaStoreId
                AND m.generationModified=r.generationModified
            WHERE r.volumeName=:volumeName AND r.mediaStoreId IN (:ids)
            AND NOT EXISTS (SELECT 1 FROM media_labels l WHERE l.volumeName=r.volumeName
                AND l.mediaStoreId=r.mediaStoreId AND l.canonicalLabel=:canonicalLabel)
            AND NOT EXISTS (SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel=:canonicalLabel)""",
    )
    suspend fun idsAnalysedWithoutLabel(volumeName: String, ids: List<Long>, canonicalLabel: String): List<Long>

    @Query(
        "SELECT m.* FROM media_items m WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0 " +
            "AND NOT EXISTS (SELECT 1 FROM face_detection_runs r WHERE r.volumeName=m.volumeName " +
            "AND r.mediaStoreId=m.mediaStoreId AND r.generationModified=m.generationModified " +
            "AND r.modelVersion=:modelVersion) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun pendingFaceDetectionCandidates(modelVersion: String, limit: Int): List<MediaItemEntity>

    /** Every visible library item (photos and videos), regardless of the Photos filter. */
    @Query("SELECT COUNT(*) FROM media_items WHERE isAccessible=1 AND isTrashed=0")
    fun observeLibraryItemCount(): kotlinx.coroutines.flow.Flow<Long>

    /** Photos the analysis pipelines work on; same eligibility as the pending-candidate queries. */
    @Query("SELECT COUNT(*) FROM media_items WHERE mediaType=1 AND isAccessible=1 AND isTrashed=0")
    fun observeAnalysisEligiblePhotoCount(): kotlinx.coroutines.flow.Flow<Long>

    @Query(
        "SELECT COUNT(*) FROM media_items m JOIN face_detection_runs r ON r.volumeName=m.volumeName " +
            "AND r.mediaStoreId=m.mediaStoreId AND r.generationModified=m.generationModified " +
            "AND r.modelVersion=:modelVersion WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0",
    )
    fun observeFaceDetectionProcessedCount(modelVersion: String): kotlinx.coroutines.flow.Flow<Long>

    @Query("SELECT completedAtMillis FROM face_detection_runs WHERE modelVersion=:modelVersion AND completedAtMillis>=:sinceMillis")
    suspend fun faceDetectionCompletionTimes(modelVersion: String, sinceMillis: Long): List<Long>

    @Query("DELETE FROM detected_faces WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun deleteDetectedFaces(volumeName: String, mediaStoreId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFaceDetectionRun(run: FaceDetectionRunEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDetectedFaces(faces: List<DetectedFaceEntity>)

    @Transaction
    suspend fun replaceFaceDetection(run: FaceDetectionRunEntity, faces: List<DetectedFaceEntity>) {
        deleteDetectedFaces(run.volumeName, run.mediaStoreId)
        upsertFaceDetectionRun(run)
        if (faces.isNotEmpty()) upsertDetectedFaces(faces)
    }

    @Query("SELECT * FROM detected_faces WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId ORDER BY faceOrdinal")
    suspend fun detectedFaces(volumeName: String, mediaStoreId: Long): List<DetectedFaceEntity>

    @Query("SELECT COUNT(*) FROM detected_faces")
    suspend fun detectedFaceCount(): Long

    @Query("DELETE FROM face_detection_runs")
    suspend fun purgeFaceDetections(): Int

    @Query(
        "SELECT m.* FROM media_items m " +
            "WHERE m.isAccessible=1 AND m.isTrashed=0 AND EXISTS " +
            "(SELECT 1 FROM detected_faces f WHERE f.volumeName=m.volumeName AND f.mediaStoreId=m.mediaStoreId " +
            "AND NOT EXISTS (SELECT 1 FROM face_embeddings e WHERE e.volumeName=f.volumeName " +
            "AND e.mediaStoreId=f.mediaStoreId AND e.faceOrdinal=f.faceOrdinal " +
            "AND e.detectionModelVersion=f.modelVersion AND e.embeddingModelVersion=:embeddingModelVersion)) " +
            "ORDER BY m.volumeName ASC, m.mediaStoreId ASC LIMIT :limit",
    )
    suspend fun pendingFaceEmbeddingMedia(
        embeddingModelVersion: String,
        limit: Int,
    ): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFaceEmbeddings(embeddings: List<FaceEmbeddingEntity>)

    @Query("SELECT * FROM face_embeddings WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId ORDER BY faceOrdinal")
    suspend fun faceEmbeddings(volumeName: String, mediaStoreId: Long): List<FaceEmbeddingEntity>

    @Query("SELECT COUNT(*) FROM face_embeddings")
    suspend fun faceEmbeddingCount(): Long

    @Query("SELECT COALESCE(SUM(length(quantizedVector)), 0) FROM face_embeddings")
    suspend fun faceEmbeddingPayloadBytes(): Long

    @Query("DELETE FROM face_embeddings")
    suspend fun purgeFaceEmbeddings(): Int

    @RawQuery
    suspend fun rawSelectionPage(query: SupportSQLiteQuery): List<MediaItemEntity>

    @RawQuery
    suspend fun rawSelectionCount(query: SupportSQLiteQuery): Long

    /** The ids among [ids] (one volume) that the library shows: accessible and not in the trash. */
    @Query(
        "SELECT mediaStoreId FROM media_items WHERE volumeName=:volumeName AND isAccessible=1 AND isTrashed=0 " +
            "AND mediaStoreId IN (:ids)",
    )
    suspend fun accessibleIdsAmong(volumeName: String, ids: List<Long>): List<Long>

    @Query(
        "SELECT m.*, o.rawText AS ocrText, o.modelVersion AS ocrModelVersion, " +
            "GROUP_CONCAT(l.canonicalLabel) AS canonicalLabelsCsv, " +
            "MAX(l.modelVersion) AS labelModelVersion FROM media_items m " +
            "LEFT JOIN media_ocr o ON o.volumeName=m.volumeName AND o.mediaStoreId=m.mediaStoreId " +
            "LEFT JOIN media_labels l ON l.volumeName=m.volumeName AND l.mediaStoreId=m.mediaStoreId " +
            "AND NOT EXISTS (SELECT 1 FROM label_suppressions s " +
            "WHERE s.canonicalLabel=l.canonicalLabel) " +
            "WHERE m.isAccessible=1 AND m.isTrashed=0 AND " +
            "(:afterVolume IS NULL OR m.volumeName>:afterVolume OR " +
            "(m.volumeName=:afterVolume AND m.mediaStoreId>:afterId)) " +
            "GROUP BY m.volumeName, m.mediaStoreId " +
            "ORDER BY m.volumeName ASC, m.mediaStoreId ASC LIMIT :limit",
    )
    suspend fun searchRebuildPage(
        afterVolume: String?,
        afterId: Long,
        limit: Int,
    ): List<SearchRebuildRow>

    @Query(
        "SELECT m.*, o.rawText AS ocrText, o.modelVersion AS ocrModelVersion, " +
            "GROUP_CONCAT(l.canonicalLabel) AS canonicalLabelsCsv, MAX(l.modelVersion) AS labelModelVersion " +
            "FROM media_items m LEFT JOIN media_ocr o ON o.volumeName=m.volumeName AND o.mediaStoreId=m.mediaStoreId " +
            "LEFT JOIN media_labels l ON l.volumeName=m.volumeName AND l.mediaStoreId=m.mediaStoreId " +
            "AND NOT EXISTS (SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel=l.canonicalLabel) " +
            "WHERE m.volumeName=:volumeName AND m.mediaStoreId=:mediaStoreId AND m.isAccessible=1 AND m.isTrashed=0 " +
            "GROUP BY m.volumeName,m.mediaStoreId",
    )
    suspend fun searchRebuildRow(volumeName: String, mediaStoreId: Long): SearchRebuildRow?

    /** The documents of [ids] (one volume) that are eligible for search; absent ids have none. */
    @Query(
        "SELECT m.*, o.rawText AS ocrText, o.modelVersion AS ocrModelVersion, " +
            "GROUP_CONCAT(l.canonicalLabel) AS canonicalLabelsCsv, MAX(l.modelVersion) AS labelModelVersion " +
            "FROM media_items m LEFT JOIN media_ocr o ON o.volumeName=m.volumeName AND o.mediaStoreId=m.mediaStoreId " +
            "LEFT JOIN media_labels l ON l.volumeName=m.volumeName AND l.mediaStoreId=m.mediaStoreId " +
            "AND NOT EXISTS (SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel=l.canonicalLabel) " +
            "WHERE m.volumeName=:volumeName AND m.mediaStoreId IN (:ids) AND m.isAccessible=1 AND m.isTrashed=0 " +
            "GROUP BY m.volumeName,m.mediaStoreId",
    )
    suspend fun searchRebuildRows(volumeName: String, ids: List<Long>): List<SearchRebuildRow>

    @Query("SELECT COUNT(*) FROM media_items WHERE isAccessible=1 AND isTrashed=0")
    suspend fun searchEligibleCount(): Int

    @Query("SELECT COALESCE(MAX(seq),0) FROM search_index_journal")
    suspend fun searchJournalMaxSeq(): Long

    @Query("SELECT COUNT(*) FROM search_index_journal")
    fun observeSearchJournalCount(): kotlinx.coroutines.flow.Flow<Int>

    @Query(
        "SELECT DISTINCT volumeName, mediaStoreId FROM search_index_journal WHERE seq<=:throughSeq " +
            "ORDER BY volumeName ASC, mediaStoreId ASC LIMIT :limit",
    )
    suspend fun searchJournalKeys(throughSeq: Long, limit: Int): List<SearchJournalKey>

    @Query(
        "DELETE FROM search_index_journal WHERE seq<=:throughSeq AND volumeName=:volumeName " +
            "AND mediaStoreId IN (:ids)",
    )
    suspend fun deleteSearchJournal(throughSeq: Long, volumeName: String, ids: List<Long>)

    @Query("DELETE FROM search_index_journal WHERE seq<=:throughSeq")
    suspend fun clearSearchJournal(throughSeq: Long)

    /** Newest first, in the order of the default timeline. */
    @Query(InterestQuery)
    suspend fun interestPage(limit: Int, offset: Int): List<InterestRow>

    @Query("SELECT AVG(blurScore) FROM similarity_features")
    suspend fun averageDetail(): Float?

    @Query(
        "SELECT m.* FROM media_items m WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0 " +
            "AND NOT EXISTS (SELECT 1 FROM media_label_runs r WHERE r.volumeName=m.volumeName " +
            "AND r.mediaStoreId=m.mediaStoreId AND r.generationModified=m.generationModified " +
            "AND r.modelVersion=:modelVersion) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun pendingLabelCandidates(modelVersion: String, limit: Int): List<MediaItemEntity>

    @Query(
        "SELECT COUNT(*) FROM media_items m JOIN media_label_runs r ON r.volumeName=m.volumeName " +
            "AND r.mediaStoreId=m.mediaStoreId AND r.generationModified=m.generationModified " +
            "AND r.modelVersion=:modelVersion WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0",
    )
    fun observeLabelProcessedCount(modelVersion: String): kotlinx.coroutines.flow.Flow<Long>

    @Query("SELECT completedAtMillis FROM media_label_runs WHERE modelVersion=:modelVersion AND completedAtMillis>=:sinceMillis")
    suspend fun labelCompletionTimes(modelVersion: String, sinceMillis: Long): List<Long>

    @Query(
        "SELECT m.* FROM media_items m WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0 " +
            "AND NOT EXISTS (SELECT 1 FROM media_ocr o WHERE o.volumeName=m.volumeName " +
            "AND o.mediaStoreId=m.mediaStoreId AND o.generationModified=m.generationModified " +
            "AND o.modelVersion=:modelVersion) ORDER BY CASE WHEN " +
            "LOWER(COALESCE(m.bucketDisplayName,'')) LIKE '%screenshot%' OR " +
            "LOWER(COALESCE(m.relativePath,'')) LIKE '%screenshot%' OR " +
            "LOWER(COALESCE(m.displayName,'')) LIKE '%scan%' THEN 0 ELSE 1 END, " +
            "m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun pendingOcrCandidates(modelVersion: String, limit: Int): List<MediaItemEntity>

    @Query(
        "SELECT m.* FROM media_items m WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0 " +
            "AND NOT EXISTS (SELECT 1 FROM media_qr_runs r WHERE r.volumeName=m.volumeName " +
            "AND r.mediaStoreId=m.mediaStoreId AND r.generationModified=m.generationModified " +
            "AND r.modelVersion=:modelVersion) ORDER BY CASE WHEN " +
            "LOWER(COALESCE(m.bucketDisplayName,'')) LIKE '%screenshot%' OR " +
            "LOWER(COALESCE(m.relativePath,'')) LIKE '%screenshot%' THEN 0 ELSE 1 END, " +
            "m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun pendingQrCandidates(modelVersion: String, limit: Int): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQrRun(run: MediaQrRunEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQrCodes(codes: List<MediaQrCodeEntity>)

    @Query("DELETE FROM media_qr_codes WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun deleteQrCodes(volumeName: String, mediaStoreId: Long)

    /** Replaces the codes of one item and records the run, so an item without codes is not retried. */
    @Transaction
    suspend fun replaceQrResult(run: MediaQrRunEntity, codes: List<MediaQrCodeEntity>) {
        deleteQrCodes(run.volumeName, run.mediaStoreId)
        if (codes.isNotEmpty()) upsertQrCodes(codes)
        upsertQrRun(run)
    }

    @Query("SELECT * FROM media_qr_codes WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId ORDER BY codeIndex")
    fun observeQrCodes(volumeName: String, mediaStoreId: Long): Flow<List<MediaQrCodeEntity>>

    /**
     * True once the background scan has covered the item's current generation with [modelVersion], so an
     * empty [observeQrCodes] means "no codes" rather than "not scanned yet".
     */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM media_qr_runs r JOIN media_items m ON m.volumeName=r.volumeName AND " +
            "m.mediaStoreId=r.mediaStoreId AND m.generationModified=r.generationModified " +
            "WHERE r.volumeName=:volumeName AND r.mediaStoreId=:mediaStoreId AND r.modelVersion=:modelVersion) OR " +
            // What was found in an older file of a server is taken away when the file changes.
            "(:volumeName='$ServerItemsVolume' AND EXISTS(SELECT 1 FROM media_qr_runs r WHERE r.volumeName=:volumeName " +
            "AND r.mediaStoreId=:mediaStoreId AND r.modelVersion=:modelVersion))",
    )
    fun observeQrScanned(volumeName: String, mediaStoreId: Long, modelVersion: String): Flow<Boolean>

    @Query("SELECT * FROM media_qr_codes WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId ORDER BY codeIndex")
    suspend fun qrCodes(volumeName: String, mediaStoreId: Long): List<MediaQrCodeEntity>

    /** Distinct media that currently have a code, for the `has:qr` search and the QR collection. */
    @Query("SELECT DISTINCT volumeName, mediaStoreId FROM media_qr_codes")
    fun observeMediaIdsWithQr(): Flow<List<SearchJournalKey>>

    /** Visible, non-archived media with a stored QR code: the count and the grid of the Photos with QR codes collection. */
    @Query(
        """SELECT (SELECT COUNT(*) FROM media_items m WHERE m.isAccessible = 1 AND m.isTrashed = 0
            AND NOT EXISTS (SELECT 1 FROM archived_media a WHERE a.volumeName = m.volumeName AND a.mediaStoreId = m.mediaStoreId)
            AND EXISTS (SELECT 1 FROM media_qr_codes q WHERE q.volumeName = m.volumeName AND q.mediaStoreId = m.mediaStoreId))
            + (SELECT COUNT(*) FROM server_items WHERE $ServerItemWithQr)""",
    )
    fun observeQrPhotoCount(): Flow<Long>

    /** The photos of servers in that collection, after the given row. */
    @Query(
        "SELECT $ServerItemAsMediaColumns FROM server_items WHERE $ServerItemWithQr " +
            "AND (timelineSortMillis<:afterSort OR (timelineSortMillis=:afterSort AND (itemId<:afterId " +
            "OR (itemId=:afterId AND '$ServerItemsVolume'<:afterVolume)))) " +
            "ORDER BY timelineSortMillis DESC, itemId DESC LIMIT :limit",
    )
    suspend fun serverMediaWithQrAfter(afterSort: Long, afterId: Long, afterVolume: String, limit: Int): List<MediaItemEntity>

    @Query("DELETE FROM media_qr_codes")
    suspend fun purgeQrCodes(): Int

    @Query("DELETE FROM media_qr_runs")
    suspend fun purgeQrRuns(): Int

    @Transaction
    suspend fun purgeQr() {
        purgeQrCodes()
        purgeQrRuns()
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLabelRun(run: MediaLabelRunEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLabels(labels: List<MediaLabelEntity>)

    @Query("DELETE FROM media_labels WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun deleteLabels(volumeName: String, mediaStoreId: Long)

    @Transaction
    suspend fun replaceLabelResult(run: MediaLabelRunEntity, labels: List<MediaLabelEntity>) {
        deleteLabels(run.volumeName, run.mediaStoreId)
        if (labels.isNotEmpty()) upsertLabels(labels)
        upsertLabelRun(run)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOcr(result: MediaOcrEntity)

    @Query("SELECT * FROM media_labels WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId ORDER BY confidence DESC")
    suspend fun labels(volumeName: String, mediaStoreId: Long): List<MediaLabelEntity>

    @Query("SELECT * FROM media_ocr WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun ocr(volumeName: String, mediaStoreId: Long): MediaOcrEntity?

    @Query("SELECT canonicalLabel FROM label_suppressions")
    suspend fun suppressedLabels(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun suppressLabel(suppression: LabelSuppressionEntity)

    @Query("DELETE FROM label_suppressions WHERE canonicalLabel=:canonicalLabel")
    suspend fun unsuppressLabel(canonicalLabel: String): Int

    @Query("DELETE FROM media_label_runs")
    suspend fun purgeLabelRuns(): Int

    /** True while a visible photo waits for its labels to be made again (see [LabelRecheckSuffix]). */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM media_label_runs r JOIN media_items m ON m.volumeName=r.volumeName " +
            "AND m.mediaStoreId=r.mediaStoreId WHERE r.modelVersion LIKE '%' || :suffix " +
            "AND m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0)",
    )
    suspend fun hasLabelRechecks(suffix: String = LabelRecheckSuffix): Boolean

    @Query("DELETE FROM media_labels")
    suspend fun purgeLabels(): Int

    @Query("DELETE FROM media_ocr")
    suspend fun purgeOcr(): Int

    @Query(
        "SELECT m.* FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.sizeBytes>0 " +
            "AND NOT EXISTS (SELECT 1 FROM duplicate_hashes h WHERE h.volumeName=m.volumeName " +
            "AND h.mediaStoreId=m.mediaStoreId AND h.generationModified=m.generationModified " +
            "AND h.sizeBytes=m.sizeBytes AND h.hashVersion=:hashVersion) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun pendingDuplicateSampleCandidates(hashVersion: String, limit: Int): List<MediaItemEntity>

    @Query(
        "SELECT m.* FROM media_items m JOIN duplicate_hashes h ON h.volumeName=m.volumeName " +
            "AND h.mediaStoreId=m.mediaStoreId WHERE m.isAccessible=1 AND m.isTrashed=0 " +
            "AND h.hashVersion=:hashVersion AND h.generationModified=m.generationModified " +
            "AND h.sizeBytes=m.sizeBytes AND h.sha256 IS NULL AND EXISTS (SELECT 1 " +
            "FROM duplicate_hashes h2 JOIN media_items m2 ON m2.volumeName=h2.volumeName " +
            "AND m2.mediaStoreId=h2.mediaStoreId WHERE h2.hashVersion=:hashVersion " +
            "AND h2.sizeBytes=h.sizeBytes AND h2.sampleSha256=h.sampleSha256 " +
            "AND h2.generationModified=m2.generationModified AND m2.sizeBytes=h2.sizeBytes " +
            "AND m2.isAccessible=1 AND m2.isTrashed=0 AND " +
            "(h2.volumeName!=h.volumeName OR h2.mediaStoreId!=h.mediaStoreId)) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun pendingDuplicateFullCandidates(hashVersion: String, limit: Int): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDuplicateHash(hash: DuplicateHashEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDuplicateHashes(hashes: List<DuplicateHashEntity>)

    @Query(
        "UPDATE duplicate_hashes SET sha256=:sha256, updatedAtMillis=:updatedAtMillis " +
            "WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId " +
            "AND generationModified=:generationModified AND hashVersion=:hashVersion",
    )
    suspend fun setDuplicateFullHash(
        volumeName: String,
        mediaStoreId: Long,
        generationModified: Long,
        hashVersion: String,
        sha256: String,
        updatedAtMillis: Long,
    ): Int

    @Query("SELECT * FROM duplicate_hashes WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun duplicateHash(volumeName: String, mediaStoreId: Long): DuplicateHashEntity?

    @Query(
        """WITH ranked AS (
            SELECT (CAST(h.sizeBytes AS TEXT) || ':' || h.sha256) AS groupId,
                h.sha256 AS sha256, h.sizeBytes AS sizeBytes,
                COUNT(*) OVER (PARTITION BY h.sizeBytes, h.sha256) AS memberCount,
                h.sizeBytes * (COUNT(*) OVER (PARTITION BY h.sizeBytes, h.sha256) - 1) AS recoverableBytes,
                m.volumeName AS recommendedVolumeName,
                m.mediaStoreId AS recommendedMediaStoreId,
                ROW_NUMBER() OVER (PARTITION BY h.sizeBytes, h.sha256 ORDER BY
                    m.isFavorite DESC,
                    CASE
                        WHEN LOWER(COALESCE(m.relativePath,'')) LIKE 'dcim/%' THEN 0
                        WHEN LOWER(COALESCE(m.relativePath,'')) LIKE 'pictures/%'
                            AND LOWER(m.relativePath) NOT LIKE '%screenshot%' THEN 1
                        WHEN LOWER(COALESCE(m.relativePath,'')) LIKE 'download/%'
                            OR LOWER(COALESCE(m.relativePath,'')) LIKE '%whatsapp%'
                            OR LOWER(COALESCE(m.relativePath,'')) LIKE '%telegram%'
                            OR LOWER(COALESCE(m.relativePath,'')) LIKE '%screenshot%'
                            OR LOWER(COALESCE(m.relativePath,'')) LIKE 'android/%' THEN 3
                        ELSE 2 END ASC,
                    (CAST(m.width AS INTEGER) * m.height) DESC,
                    m.timelineSortMillis DESC, m.volumeName ASC, m.mediaStoreId ASC) AS keepRank
            FROM duplicate_hashes h JOIN media_items m ON m.volumeName=h.volumeName
                AND m.mediaStoreId=h.mediaStoreId
            WHERE h.hashVersion=:hashVersion AND h.sha256 IS NOT NULL
                AND h.generationModified=m.generationModified AND h.sizeBytes=m.sizeBytes
                AND m.isAccessible=1 AND m.isTrashed=0)
        SELECT groupId, sha256, sizeBytes, memberCount, recoverableBytes,
            recommendedVolumeName, recommendedMediaStoreId FROM ranked
        WHERE keepRank=1 AND memberCount>1 AND (
            :afterRecoverableBytes IS NULL OR recoverableBytes<:afterRecoverableBytes OR
            (recoverableBytes=:afterRecoverableBytes AND groupId>:afterGroupId))
        ORDER BY recoverableBytes DESC, groupId ASC LIMIT :limit""",
    )
    suspend fun exactDuplicateGroups(
        hashVersion: String,
        afterRecoverableBytes: Long?,
        afterGroupId: String?,
        limit: Int,
    ): List<ExactDuplicateGroupRow>

    @Query(
        "SELECT m.* FROM duplicate_hashes h JOIN media_items m ON m.volumeName=h.volumeName " +
            "AND m.mediaStoreId=h.mediaStoreId WHERE h.hashVersion=:hashVersion " +
            "AND h.sha256=:sha256 AND h.sizeBytes=:sizeBytes AND h.generationModified=m.generationModified " +
            "AND m.sizeBytes=h.sizeBytes AND m.isAccessible=1 AND m.isTrashed=0 AND " +
            "(:afterVolume IS NULL OR m.volumeName>:afterVolume OR " +
            "(m.volumeName=:afterVolume AND m.mediaStoreId>:afterId)) " +
            "ORDER BY m.volumeName ASC, m.mediaStoreId ASC LIMIT :limit",
    )
    suspend fun exactDuplicateMembers(
        hashVersion: String,
        sha256: String,
        sizeBytes: Long,
        afterVolume: String?,
        afterId: Long,
        limit: Int,
    ): List<MediaItemEntity>

    @Query("DELETE FROM duplicate_hashes")
    suspend fun purgeDuplicateHashes(): Int

    @Query(
        "SELECT m.* FROM media_items m WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0 " +
            "AND NOT EXISTS (SELECT 1 FROM similarity_features f WHERE f.volumeName=m.volumeName " +
            "AND f.mediaStoreId=m.mediaStoreId AND f.generationModified=m.generationModified " +
            "AND f.algorithmVersion=:algorithmVersion) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun pendingSimilarityCandidates(algorithmVersion: String, limit: Int): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSimilarityFeature(feature: SimilarityFeatureEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSimilarityFeatures(features: List<SimilarityFeatureEntity>)

    @Query("SELECT * FROM similarity_features WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun similarityFeature(volumeName: String, mediaStoreId: Long): SimilarityFeatureEntity?

    @Query("DELETE FROM similarity_features WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun deleteSimilarityFeature(volumeName: String, mediaStoreId: Long): Int

    @Query(
        "SELECT f.* FROM similarity_features f JOIN media_items m ON m.volumeName=f.volumeName " +
            "AND m.mediaStoreId=f.mediaStoreId LEFT JOIN similarity_exclusions x " +
            "ON x.volumeName=f.volumeName AND x.mediaStoreId=f.mediaStoreId " +
            "WHERE f.algorithmVersion=:algorithmVersion AND f.generationModified=m.generationModified " +
            "AND m.isAccessible=1 AND m.isTrashed=0 AND x.mediaStoreId IS NULL " +
            "AND (f.volumeName!=:volumeName OR f.mediaStoreId!=:mediaStoreId) AND " +
            "(f.lsh0=:lsh0 OR f.lsh1=:lsh1 OR f.lsh2=:lsh2 OR f.lsh3=:lsh3) " +
            "ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit",
    )
    suspend fun similarityLshCandidates(
        algorithmVersion: String,
        volumeName: String,
        mediaStoreId: Long,
        lsh0: Int,
        lsh1: Int,
        lsh2: Int,
        lsh3: Int,
        limit: Int,
    ): List<SimilarityFeatureEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSimilarityEdges(edges: List<SimilarityEdgeEntity>)

    @Query("DELETE FROM similarity_edges WHERE (aVolumeName=:volumeName AND aMediaStoreId=:mediaStoreId) OR (bVolumeName=:volumeName AND bMediaStoreId=:mediaStoreId)")
    suspend fun deleteSimilarityEdges(volumeName: String, mediaStoreId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSimilarityMemberships(memberships: List<SimilarityMembershipEntity>)

    @Query("SELECT * FROM similarity_memberships WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun similarityMembership(volumeName: String, mediaStoreId: Long): SimilarityMembershipEntity?

    @Query("SELECT COUNT(*) FROM similarity_memberships WHERE clusterId=:clusterId")
    suspend fun similarityClusterSize(clusterId: String): Int

    @Query("UPDATE similarity_memberships SET clusterId=:toClusterId WHERE clusterId=:fromClusterId")
    suspend fun moveSimilarityCluster(fromClusterId: String, toClusterId: String): Int

    @Query("DELETE FROM similarity_memberships WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun deleteSimilarityMembership(volumeName: String, mediaStoreId: Long): Int

    @Query(
        "SELECT f.* FROM similarity_memberships s JOIN similarity_features f " +
            "ON f.volumeName=s.volumeName AND f.mediaStoreId=s.mediaStoreId " +
            "WHERE s.clusterId=:clusterId ORDER BY f.volumeName, f.mediaStoreId LIMIT :limit",
    )
    suspend fun similarityClusterFeatures(clusterId: String, limit: Int): List<SimilarityFeatureEntity>

    @Query(
        "SELECT e.* FROM similarity_edges e JOIN similarity_memberships a " +
            "ON a.volumeName=e.aVolumeName AND a.mediaStoreId=e.aMediaStoreId " +
            "JOIN similarity_memberships b ON b.volumeName=e.bVolumeName AND b.mediaStoreId=e.bMediaStoreId " +
            "WHERE a.clusterId=:clusterId AND b.clusterId=:clusterId",
    )
    suspend fun similarityClusterEdges(clusterId: String): List<SimilarityEdgeEntity>

    @Query("DELETE FROM similarity_memberships WHERE clusterId=:clusterId")
    suspend fun deleteSimilarityClusterMemberships(clusterId: String): Int

    @Query(
        """WITH ranked AS (
            SELECT s.clusterId AS clusterId,
                COUNT(*) OVER (PARTITION BY s.clusterId) AS memberCount,
                MAX(s.bestScore) OVER (PARTITION BY s.clusterId) AS bestScore,
                m.volumeName AS recommendedVolumeName, m.mediaStoreId AS recommendedMediaStoreId,
                ROW_NUMBER() OVER (PARTITION BY s.clusterId ORDER BY m.isFavorite DESC,
                    (CAST(m.width AS INTEGER) * m.height) DESC, s.bestScore DESC,
                    m.timelineSortMillis DESC, m.volumeName, m.mediaStoreId) AS keepRank
            FROM similarity_memberships s JOIN media_items m ON m.volumeName=s.volumeName
                AND m.mediaStoreId=s.mediaStoreId WHERE m.isAccessible=1 AND m.isTrashed=0)
        SELECT clusterId, memberCount, bestScore, recommendedVolumeName, recommendedMediaStoreId
        FROM ranked WHERE keepRank=1 AND memberCount>1 AND (:afterClusterId IS NULL OR clusterId>:afterClusterId)
        ORDER BY clusterId ASC LIMIT :limit""",
    )
    suspend fun similarityStacks(afterClusterId: String?, limit: Int): List<SimilarityStackRow>

    @Query(
        "SELECT m.* FROM similarity_memberships s JOIN media_items m ON m.volumeName=s.volumeName " +
            "AND m.mediaStoreId=s.mediaStoreId WHERE s.clusterId=:clusterId AND " +
            "(:afterVolume IS NULL OR m.volumeName>:afterVolume OR " +
            "(m.volumeName=:afterVolume AND m.mediaStoreId>:afterId)) " +
            "ORDER BY m.volumeName, m.mediaStoreId LIMIT :limit",
    )
    suspend fun similarityStackMembers(
        clusterId: String,
        afterVolume: String?,
        afterId: Long,
        limit: Int,
    ): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun excludeSimilarity(exclusion: SimilarityExclusionEntity)

    @Query("DELETE FROM similarity_exclusions WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun restoreSimilarity(volumeName: String, mediaStoreId: Long): Int

    @Query("SELECT EXISTS(SELECT 1 FROM similarity_exclusions WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId)")
    suspend fun isSimilarityExcluded(volumeName: String, mediaStoreId: Long): Boolean

    @Query("DELETE FROM similarity_features")
    suspend fun purgeSimilarityFeatures(): Int

    @Query("DELETE FROM similarity_exclusions")
    suspend fun purgeSimilarityExclusions(): Int

    @Query(
        """SELECT
            (SELECT COUNT(*) FROM (SELECT 1 FROM duplicate_hashes h JOIN media_items m
                ON m.volumeName=h.volumeName AND m.mediaStoreId=h.mediaStoreId
                WHERE h.hashVersion=:hashVersion AND h.sha256 IS NOT NULL
                    AND h.generationModified=m.generationModified AND h.sizeBytes=m.sizeBytes
                    AND m.isAccessible=1 AND m.isTrashed=0 GROUP BY h.sizeBytes,h.sha256 HAVING COUNT(*)>1))
                AS exactGroupCount,
            COALESCE((SELECT SUM(recoverable) FROM (SELECT h.sizeBytes*(COUNT(*)-1) AS recoverable
                FROM duplicate_hashes h JOIN media_items m ON m.volumeName=h.volumeName
                    AND m.mediaStoreId=h.mediaStoreId WHERE h.hashVersion=:hashVersion
                    AND h.sha256 IS NOT NULL AND h.generationModified=m.generationModified
                    AND h.sizeBytes=m.sizeBytes AND m.isAccessible=1 AND m.isTrashed=0
                    GROUP BY h.sizeBytes,h.sha256 HAVING COUNT(*)>1)),0) AS exactRecoverableBytes,
            (SELECT COUNT(*) FROM media_items WHERE mediaType=3 AND sizeBytes>=:largeVideoBytes
                AND isAccessible=1 AND isTrashed=0) AS largeVideoCount,
            COALESCE((SELECT SUM(sizeBytes) FROM media_items WHERE mediaType=3 AND sizeBytes>=:largeVideoBytes
                AND isAccessible=1 AND isTrashed=0),0) AS largeVideoBytes,
            (SELECT COUNT(*) FROM media_items WHERE mediaType=1 AND isAccessible=1 AND isTrashed=0
                AND (LOWER(COALESCE(bucketDisplayName,'')) LIKE '%screenshot%'
                OR LOWER(COALESCE(relativePath,'')) LIKE '%screenshot%'
                OR LOWER(COALESCE(displayName,'')) LIKE '%screenshot%')) AS screenshotCount,
            COALESCE((SELECT SUM(sizeBytes) FROM media_items WHERE mediaType=1 AND isAccessible=1 AND isTrashed=0
                AND (LOWER(COALESCE(bucketDisplayName,'')) LIKE '%screenshot%'
                OR LOWER(COALESCE(relativePath,'')) LIKE '%screenshot%'
                OR LOWER(COALESCE(displayName,'')) LIKE '%screenshot%')),0) AS screenshotBytes,
            (SELECT COUNT(*) FROM similarity_features f JOIN media_items m ON m.volumeName=f.volumeName
                AND m.mediaStoreId=f.mediaStoreId WHERE f.algorithmVersion=:similarityVersion
                AND f.generationModified=m.generationModified AND f.blurScore<=:maximumBlurScore
                AND m.isAccessible=1 AND m.isTrashed=0) AS blurryCandidateCount,
            COALESCE((SELECT SUM(m.sizeBytes) FROM similarity_features f JOIN media_items m
                ON m.volumeName=f.volumeName AND m.mediaStoreId=f.mediaStoreId
                WHERE f.algorithmVersion=:similarityVersion AND f.generationModified=m.generationModified
                AND f.blurScore<=:maximumBlurScore AND m.mediaType=1
                AND m.isAccessible=1 AND m.isTrashed=0),0) AS blurryBytes""",
    )
    fun cleanupSummaryFlow(
        hashVersion: String,
        similarityVersion: String,
        largeVideoBytes: Long,
        maximumBlurScore: Float,
    ): Flow<CleanupSummaryRow>

    @Query(StorageBreakdownSql)
    fun storageBreakdown(): Flow<List<StorageCategoryRow>>

    @Query(
        """SELECT volumeName, relativePath, MAX(bucketId) AS bucketId, MAX(bucketDisplayName) AS displayName,
            COUNT(*) AS itemCount, SUM(sizeBytes) AS totalBytes
        FROM media_items WHERE isAccessible=1 AND isTrashed=0
        GROUP BY volumeName, relativePath, CASE WHEN relativePath IS NULL THEN bucketId END
        ORDER BY totalBytes DESC, volumeName, relativePath LIMIT :limit""",
    )
    fun biggestFolders(limit: Int): Flow<List<StorageFolderRow>>

    @Query("SELECT * FROM cleanup_keep_choices")
    suspend fun cleanupKeepChoices(): List<CleanupKeepChoiceEntity>

    @Upsert
    suspend fun upsertCleanupKeepChoice(choice: CleanupKeepChoiceEntity)

    @Query("DELETE FROM cleanup_keep_choices WHERE groupId=:groupId")
    suspend fun deleteCleanupKeepChoice(groupId: String)

    @Upsert
    suspend fun upsertMediaRows(items: List<MediaItemEntity>)

    @Query("SELECT * FROM portable_timeline_overrides WHERE volumeName=:volume AND mediaStoreId IN (:ids)")
    suspend fun portableDateChoices(volume: String, ids: List<Long>): List<PortableTimelineOverrideEntity>

    @Transaction
    suspend fun upsertMedia(items: List<MediaItemEntity>) {
        // Indexed bounded queries, not one database lookup per scanned photo.
        val choices = items.groupBy { it.volumeName }.flatMap { (volume, rows) ->
            rows.map { it.mediaStoreId }.chunked(500).flatMap { portableDateChoices(volume, it) }
        }.associateBy { it.volumeName to it.mediaStoreId }
        // Verified foreground/restore publications have no scanner token. If a full scan is
        // active, preserve their visibility even when its cursor already passed this row.
        // This transaction serializes with scan completion; absent, unverified rows still hide.
        val activeScans = items.filter { it.isAccessible && it.lastSeenScanId == 0L }
            .map { it.volumeName }.distinct().associateWith { checkpoint(it)?.activeScanId }
        // Pages are indexed raw. A raw row of a file that did not change keeps what an earlier probe found,
        // so rewriting it (folder refresh, a hint) neither loses that nor queues the file again.
        val known = items.filter { it.needsProbe }.groupBy { it.volumeName }
            .flatMap { (volume, rows) ->
                rows.map { it.mediaStoreId }.chunked(500).flatMap { knownMediaGenerations(volume, it) }
                    .map { volume to it }
            }.associate { (volume, row) -> (volume to row.mediaStoreId) to row }
        upsertMediaRows(items.map { raw ->
            val before = known[raw.volumeName to raw.mediaStoreId]
            val row = raw.keepingKnownDetails(before).withSortKeys()
            val choice = choices[row.volumeName to row.mediaStoreId]?.takeIf { it.generationAdded == row.generationAdded }
            val dated = if (choice == null) row else row.copy(timelineSortMillis = choice.timelineSortMillis, dateTakenMillis = choice.dateTakenMillis)
            val activeScan = activeScans[row.volumeName]
            if (dated.isAccessible && dated.lastSeenScanId == 0L && activeScan != null)
                dated.copy(lastSeenScanId = activeScan)
            else dated
        })
    }

    @Upsert
    suspend fun upsertCheckpoint(checkpoint: MediaStoreCheckpointEntity)

    @Upsert
    suspend fun upsertAlbumAggregates(aggregates: List<AlbumAggregateEntity>)

    @Upsert
    suspend fun upsertExif(exif: MediaExifEntity)

    @Query("SELECT * FROM media_exif_cache WHERE volumeName = :volumeName AND mediaStoreId = :id")
    suspend fun exif(volumeName: String, id: Long): MediaExifEntity?

    @Query("DELETE FROM media_exif_cache WHERE volumeName = :volumeName AND mediaStoreId = :id")
    suspend fun deleteExif(volumeName: String, id: Long): Int

    /**
     * Records a location written into the file: the cache row follows the item's new generation so the
     * Places queries accept it. Returns 0 when the item has no cache row (the scanner reads it later).
     */
    @Query(
        """
        UPDATE media_exif_cache SET generationModified = :generation, latitude = :latitude,
            longitude = :longitude, locationReadWithPermission = 1
        WHERE volumeName = :volumeName AND mediaStoreId = :id
        """,
    )
    suspend fun setExifLocation(volumeName: String, id: Long, generation: Long, latitude: Double?, longitude: Double?): Int

    @Query(
        """
        UPDATE media_exif_cache SET latitude = NULL, longitude = NULL,
            locationReadWithPermission = 0
        """,
    )
    suspend fun purgeCachedLocations(): Int

    @Transaction
    suspend fun commitMediaPage(
        items: List<MediaItemEntity>,
        checkpoint: MediaStoreCheckpointEntity,
    ) {
        upsertMedia(items)
        upsertCheckpoint(checkpoint)
    }

    @Query(
        "SELECT mediaStoreId, generationModified, durationMillis, width, isAnimated, height, needsProbe, " +
            "dateTakenMillis, timelineSortMillis, generationAdded FROM media_items " +
            "WHERE volumeName=:volumeName AND mediaStoreId IN (:mediaStoreIds)",
    )
    suspend fun knownMediaGenerations(
        volumeName: String,
        mediaStoreIds: List<Long>,
    ): List<KnownMediaGeneration>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScanMarks(marks: List<MediaScanMarkEntity>)

    /** Only rows that were hidden and reappeared match, so a page of unchanged rows writes nothing to media_items. */
    @Query(
        "UPDATE media_items SET isAccessible=1 " +
            "WHERE volumeName=:volumeName AND mediaStoreId IN (:mediaStoreIds) AND isAccessible=0",
    )
    suspend fun revealReappearedMedia(volumeName: String, mediaStoreIds: List<Long>): Int

    @Query("DELETE FROM media_scan_marks WHERE volumeName=:volumeName")
    suspend fun clearScanMarks(volumeName: String)

    @Query("DELETE FROM media_scan_marks WHERE volumeName=:volumeName AND scanId!=:scanId")
    suspend fun clearStaleScanMarks(volumeName: String, scanId: Long)

    /**
     * Full reconciliation writes complete entities only for new/stale files. Rows seen again are recorded in
     * media_scan_marks, not media_items: every UPDATE of media_items invalidates each observed timeline/folder query.
     */
    @Transaction
    suspend fun reconcileMediaPage(
        items: List<MediaItemEntity>,
        checkpoint: MediaStoreCheckpointEntity,
    ) {
        if (items.isNotEmpty()) {
            val volumeName = items.first().volumeName
            require(items.all { it.volumeName == volumeName && it.isAccessible })
            val known = knownMediaGenerations(volumeName, items.map(MediaItemEntity::mediaStoreId))
                .associateBy(KnownMediaGeneration::mediaStoreId)
            val scanId = items.first().lastSeenScanId
            val ids = items.map(MediaItemEntity::mediaStoreId)
            upsertScanMarks(ids.map { MediaScanMarkEntity(volumeName, it, scanId) })
            revealReappearedMedia(volumeName, ids)
            val newOrChanged = items.filter { item ->
                val row = known[item.mediaStoreId]
                // Also rewrite rows whose duration or size were missing and are now known (FLV and
                // other files MediaProvider cannot parse, probed by the reader since index format +lf2), and
                // rows of an upgraded library that the header sniff (index format +lf3) now finds animated.
                row == null || row.generationModified != item.generationModified ||
                    (row.durationMillis <= 0 && item.durationMillis > 0) || (row.width <= 0 && item.width > 0) ||
                    (!row.isAnimated && item.isAnimated)
            }
            if (newOrChanged.isNotEmpty()) upsertMedia(newOrChanged)
        }
        upsertCheckpoint(checkpoint)
    }

    /** Rows shown as the other kind than their name ending says. One pass over the table, no file is opened. */
    @Query(
        "SELECT volumeName, mediaStoreId, mediaType, mimeType, width, height, durationMillis, sizeBytes, dateModifiedSeconds " +
            "FROM media_items WHERE width > 0 AND height > 0 AND mimeType IS NOT NULL AND (" +
            "(mediaType = 1 AND (displayName LIKE '%.mp4' OR displayName LIKE '%.m4v' OR displayName LIKE '%.mov' " +
            "OR displayName LIKE '%.3gp' OR displayName LIKE '%.mkv' OR displayName LIKE '%.webm' OR displayName LIKE '%.avi')) " +
            "OR (mediaType = 3 AND (displayName LIKE '%.jpg' OR displayName LIKE '%.jpeg' OR displayName LIKE '%.png' " +
            "OR displayName LIKE '%.webp' OR displayName LIKE '%.gif' OR displayName LIKE '%.heic' OR displayName LIKE '%.heif' " +
            "OR displayName LIKE '%.avif' OR displayName LIKE '%.bmp')))",
    )
    suspend fun mislabelledRows(): List<MislabelledRow>

    /** The newest accessible rows still waiting for their file to be read. */
    @Query(
        "SELECT volumeName, mediaStoreId, mediaType, mimeType, generationModified, dateModifiedSeconds, " +
            "durationMillis, width, height, dateTakenMillis FROM media_items WHERE needsProbe = 1 AND isAccessible = 1 " +
            "ORDER BY timelineSortMillis DESC, mediaStoreId DESC LIMIT :limit",
    )
    suspend fun pendingProbeRows(limit: Int): List<PendingProbeRow>

    @Query("SELECT COUNT(*) FROM media_items WHERE needsProbe = 1 AND isAccessible = 1")
    suspend fun pendingProbeCount(): Int

    /**
     * Fills only what the probe found (a positive stored value is never overwritten) and clears the flag.
     * A row rewritten since it was read (another generation) is left alone. A capture date only fills a row
     * that has none, and never moves an item whose date the person chose. A file read without finding a date
     * goes to the day of the file ([undatedPlaceMillis]), so a date that was undone does not hold it on the wrong day.
     */
    @Query(
        "UPDATE media_items SET " +
            "durationMillis = CASE WHEN durationMillis <= 0 AND :durationMillis > 0 THEN :durationMillis ELSE durationMillis END, " +
            "width = CASE WHEN width <= 0 AND :width > 0 THEN :width ELSE width END, " +
            "height = CASE WHEN height <= 0 AND :height > 0 THEN :height ELSE height END, " +
            "isAnimated = CASE WHEN :isAnimated THEN 1 ELSE isAnimated END, " +
            "timelineSortMillis = CASE WHEN dateTakenMillis IS NULL AND :dateTakenMillis > 0 AND NOT EXISTS (" + ChosenDateSql + ") " +
            "THEN :dateTakenMillis WHEN dateTakenMillis IS NULL AND :hasNoCaptureDate AND NOT EXISTS (" + ChosenDateSql + ") " +
            "THEN " + UndatedPlaceSql + " ELSE timelineSortMillis END, " +
            "dateTakenMillis = CASE WHEN dateTakenMillis IS NULL AND :dateTakenMillis > 0 AND NOT EXISTS (" + ChosenDateSql + ") " +
            "THEN :dateTakenMillis ELSE dateTakenMillis END, needsProbe = 0, " +
            "mediaType = CASE WHEN :mediaType > 0 THEN :mediaType ELSE mediaType END, " +
            "mimeType = COALESCE(:mimeType, mimeType) " +
            "WHERE volumeName = :volumeName AND mediaStoreId = :mediaStoreId AND generationModified = :generationModified",
    )
    suspend fun applyProbedDetails(
        volumeName: String,
        mediaStoreId: Long,
        generationModified: Long,
        durationMillis: Long,
        width: Int,
        height: Int,
        isAnimated: Boolean,
        dateTakenMillis: Long,
        hasNoCaptureDate: Boolean,
        mediaType: Int = 0,
        mimeType: String? = null,
    ): Int

    /** One transaction per batch, so the timeline is invalidated once. */
    @Transaction
    suspend fun applyProbeResults(results: List<ProbeResultRow>): Int =
        results.sumOf {
            applyProbedDetails(
                it.volumeName, it.mediaStoreId, it.generationModified,
                it.durationMillis, it.width, it.height, it.isAnimated, it.dateTakenMillis, it.hasNoCaptureDate,
                it.mediaType, it.mimeType,
            )
        }

    /** After an index-format upgrade: queue every row whose file may now give more than it did. */
    @Query(
        "UPDATE media_items SET needsProbe = 1 WHERE volumeName = :volumeName AND (LOWER(COALESCE(mimeType, '')) IN (:sniffedMimeTypes) " +
            "OR (mediaType = 1 AND dateTakenMillis IS NULL AND LOWER(COALESCE(mimeType, '')) != 'image/gif') " +
            "OR (mediaType = 1 AND (width <= 0 OR height <= 0)) " +
            "OR (mediaType = 3 AND (durationMillis <= 0 OR width <= 0 OR height <= 0)))",
    )
    suspend fun markProbeEligibleRowsPending(volumeName: String, sniffedMimeTypes: List<String>): Int

    @Transaction
    suspend fun resetVolumeForScan(checkpoint: MediaStoreCheckpointEntity) {
        // Marks of an abandoned scan; a resumed scan keeps its own (same activeScanId).
        checkpoint.activeScanId?.let { clearStaleScanMarks(checkpoint.volumeName, it) }
        upsertCheckpoint(checkpoint)
    }

    @Query(
        "DELETE FROM media_items WHERE volumeName=:volumeName AND NOT " +
            "(lastSeenScanId=:scanId OR EXISTS (SELECT 1 FROM media_scan_marks k WHERE k.volumeName=media_items.volumeName AND k.mediaStoreId=media_items.mediaStoreId AND k.scanId=:scanId))",
    )
    suspend fun deleteItemsNotSeenInScan(volumeName: String, scanId: Long): Int

    @Query(
        "UPDATE media_items SET isAccessible=0 WHERE volumeName=:volumeName AND isAccessible=1 AND NOT " +
            "(lastSeenScanId=:scanId OR EXISTS (SELECT 1 FROM media_scan_marks k WHERE k.volumeName=media_items.volumeName AND k.mediaStoreId=media_items.mediaStoreId AND k.scanId=:scanId))",
    )
    suspend fun hideItemsNotSeenInScan(volumeName: String, scanId: Long): Int

    @Transaction
    suspend fun completeVolumeScan(checkpoint: MediaStoreCheckpointEntity, scanId: Long) {
        // A provider scan cannot distinguish deleted media from revoked selected-photo access.
        // Hide absent rows without cascading away saved decisions; an explicit fully-authorized
        // deletion hint remains the path for removal. Reappearing rows retain their identity.
        hideItemsNotSeenInScan(checkpoint.volumeName, scanId)
        clearScanMarks(checkpoint.volumeName)
        upsertCheckpoint(checkpoint)
    }

    @Query(
        """
        SELECT * FROM media_items
        WHERE isAccessible = 1 AND isTrashed = 0
            AND NOT EXISTS (SELECT 1 FROM archived_media a
                WHERE a.volumeName=media_items.volumeName AND a.mediaStoreId=media_items.mediaStoreId)
        ORDER BY timelineSortMillis DESC, mediaStoreId DESC, volumeName DESC
        LIMIT :limit
        """,
    )
    suspend fun firstTimelinePage(limit: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isAccessible = 1 AND isTrashed = 1
        ORDER BY COALESCE(dateExpiresSeconds, 9223372036854775807) ASC, mediaStoreId ASC, volumeName ASC
        LIMIT :limit
        """,
    )
    suspend fun firstTrashPage(limit: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isAccessible = 1 AND isTrashed = 1 AND (
            COALESCE(dateExpiresSeconds, 9223372036854775807) > :afterExpiry OR
            (COALESCE(dateExpiresSeconds, 9223372036854775807) = :afterExpiry
                AND mediaStoreId > :afterMediaStoreId) OR
            (COALESCE(dateExpiresSeconds, 9223372036854775807) = :afterExpiry
                AND mediaStoreId = :afterMediaStoreId AND volumeName > :afterVolumeName)
        )
        ORDER BY COALESCE(dateExpiresSeconds, 9223372036854775807) ASC, mediaStoreId ASC, volumeName ASC
        LIMIT :limit
        """,
    )
    suspend fun trashPageAfter(
        afterExpiry: Long,
        afterMediaStoreId: Long,
        afterVolumeName: String,
        limit: Int,
    ): List<MediaItemEntity>

    @Query("SELECT COUNT(*) FROM media_items WHERE isAccessible = 1 AND isTrashed = 1")
    suspend fun trashCount(): Long

    @Query("SELECT COUNT(*) FROM media_items WHERE isAccessible = 1 AND isTrashed = 1")
    fun observeTrashCount(): Flow<Long>

    @Query(
        """
        SELECT * FROM media_items
        WHERE isAccessible = 1 AND isTrashed = 0 AND (
            timelineSortMillis < :afterSortMillis OR
            (timelineSortMillis = :afterSortMillis AND mediaStoreId < :afterMediaStoreId) OR
            (timelineSortMillis = :afterSortMillis AND mediaStoreId = :afterMediaStoreId
                AND volumeName < :afterVolumeName)
        )
        AND NOT EXISTS (SELECT 1 FROM archived_media a
            WHERE a.volumeName=media_items.volumeName AND a.mediaStoreId=media_items.mediaStoreId)
        ORDER BY timelineSortMillis DESC, mediaStoreId DESC, volumeName DESC
        LIMIT :limit
        """,
    )
    suspend fun timelinePageAfter(
        afterSortMillis: Long,
        afterMediaStoreId: Long,
        afterVolumeName: String,
        limit: Int,
    ): List<MediaItemEntity>

    /** Rows newer than the key, nearest first; the caller reverses them into display order. */
    @Query(
        """
        SELECT * FROM media_items
        WHERE isAccessible = 1 AND isTrashed = 0 AND (
            timelineSortMillis > :beforeSortMillis OR
            (timelineSortMillis = :beforeSortMillis AND mediaStoreId > :beforeMediaStoreId) OR
            (timelineSortMillis = :beforeSortMillis AND mediaStoreId = :beforeMediaStoreId
                AND volumeName > :beforeVolumeName)
        )
        AND NOT EXISTS (SELECT 1 FROM archived_media a
            WHERE a.volumeName=media_items.volumeName AND a.mediaStoreId=media_items.mediaStoreId)
        ORDER BY timelineSortMillis ASC, mediaStoreId ASC, volumeName ASC
        LIMIT :limit
        """,
    )
    suspend fun timelinePageBefore(
        beforeSortMillis: Long,
        beforeMediaStoreId: Long,
        beforeVolumeName: String,
        limit: Int,
    ): List<MediaItemEntity>

    @RawQuery(observedEntities = [MediaItemEntity::class, ArchivedMediaEntity::class,
        PhotoStackEntity::class, PhotoStackMemberEntity::class])
    fun timelineDayCounts(query: SupportSQLiteQuery): Flow<List<TimelineDayCountRow>>

    @RawQuery
    suspend fun timelineRowCount(query: SupportSQLiteQuery): Int

    @Query(
        """
        SELECT m.* FROM archived_media a
        JOIN media_items m ON m.volumeName=a.volumeName AND m.mediaStoreId=a.mediaStoreId
        WHERE m.isAccessible=1 AND m.isTrashed=0
        ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC
        LIMIT :limit
        """,
    )
    suspend fun firstArchivePage(limit: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM archived_media a
        JOIN media_items m ON m.volumeName=a.volumeName AND m.mediaStoreId=a.mediaStoreId
        WHERE m.isAccessible=1 AND m.isTrashed=0 AND (
            m.timelineSortMillis < :afterSortMillis OR
            (m.timelineSortMillis = :afterSortMillis AND m.mediaStoreId < :afterMediaStoreId) OR
            (m.timelineSortMillis = :afterSortMillis AND m.mediaStoreId = :afterMediaStoreId
                AND m.volumeName < :afterVolumeName)
        )
        ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC
        LIMIT :limit
        """,
    )
    suspend fun archivePageAfter(
        afterSortMillis: Long,
        afterMediaStoreId: Long,
        afterVolumeName: String,
        limit: Int,
    ): List<MediaItemEntity>

    @Query(
        """SELECT COUNT(*) FROM archived_media a JOIN media_items m
            ON m.volumeName=a.volumeName AND m.mediaStoreId=a.mediaStoreId
            WHERE m.isAccessible=1 AND m.isTrashed=0""",
    )
    fun observeArchiveCount(): Flow<Long>

    @Upsert
    suspend fun upsertArchived(media: ArchivedMediaEntity)

    @Query("DELETE FROM archived_media WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun deleteArchived(volumeName: String, mediaStoreId: Long): Int

    @Query("SELECT EXISTS(SELECT 1 FROM archived_media WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId)")
    fun observeArchived(volumeName: String, mediaStoreId: Long): Flow<Boolean>

    /** "volumeName:mediaStoreId" keys, so mixed-archive surfaces such as Search can badge them. */
    @Query("SELECT volumeName || ':' || mediaStoreId FROM archived_media")
    fun observeArchivedMediaKeys(): Flow<List<String>>

    /** Blocking, for the widget's worker thread; external MediaStore IDs are unique across volumes. */
    @Query("SELECT mediaStoreId FROM archived_media")
    fun archivedMediaStoreIds(): List<Long>

    /** Emits whenever a card above Photos could change: the library, the archive or what is hidden from memories. */
    @Query(
        """SELECT COUNT(*) + 0 * (SELECT COUNT(*) FROM memory_date_exclusions) + 0 * (SELECT COUNT(*) FROM memory_person_exclusions)
            + 0 * (SELECT COUNT(*) FROM memory_person_sources) + 0 * (SELECT COUNT(*) FROM person_memberships)
            + 0 * (SELECT COUNT(*) FROM person_clusters)
            FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0
            AND NOT EXISTS (SELECT 1 FROM archived_media a
                WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId)""",
    )
    fun observeHighlightInvalidation(): Flow<Long>

    /** Changes when what is hidden from memories does (a date, a person, a photo found to show one), and only then. */
    @Query(
        "SELECT IFNULL((SELECT group_concat(ruleId) FROM memory_date_exclusions),'') || '|' || " +
            "IFNULL((SELECT group_concat(ruleId) FROM memory_person_exclusions),'') || '|' || " +
            "(SELECT COUNT(*) FROM memory_person_sources) || '|' || " +
            "IFNULL((SELECT group_concat(clusterId) FROM person_clusters WHERE isHidden=1),'')",
    )
    fun observeHiddenFromMemories(): Flow<String>

    /** The newest item of the window that memories may show, or null. */
    @Query(
        MemoryHiddenCte + "SELECT m.* FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 " +
            "AND m.timelineSortMillis>=:fromMillis AND m.timelineSortMillis<:toMillis AND " + MemoryAllowed +
            " ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT 1",
    )
    suspend fun highlightCover(fromMillis: Long, toMillis: Long): MediaItemEntity?

    /** The newest item of the selfie folders that memories may show, or null. */
    @Query(
        MemoryHiddenCte + "SELECT m.* FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 " +
            "AND m.bucketId IS NOT NULL AND (LOWER(COALESCE(m.bucketDisplayName,'')) LIKE '%selfie%' " +
            "OR LOWER(COALESCE(m.relativePath,'')) LIKE '%selfie%') AND " + MemoryAllowed +
            " ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT 1",
    )
    suspend fun selfieHighlightCover(): MediaItemEntity?

    /** Blocking, for the widget worker: newest showable image of the day window, or null.
     * MediaStore ids are unique across the phone's volumes, so the id alone finds the photo. */
    @Query(
        MemoryHiddenCte + "SELECT m.mediaStoreId FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0 " +
            "AND m.mediaType=1 AND m.timelineSortMillis>=:fromMillis AND m.timelineSortMillis<:toMillis AND " + MemoryAllowed +
            " ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC LIMIT 1",
    )
    fun widgetHighlightCoverId(fromMillis: Long, toMillis: Long): Long?

    @Query(
        """SELECT m.volumeName AS volumeName, m.bucketId AS bucketId,
            MAX(m.bucketDisplayName) AS displayName, MAX(m.relativePath) AS relativePath,
            COUNT(*) AS itemCount,
            MAX(m.timelineSortMillis) AS latestSortMillis,
            (SELECT cover.mediaStoreId FROM media_items cover
                WHERE cover.volumeName=m.volumeName AND cover.bucketId=m.bucketId
                    AND cover.isAccessible=1 AND cover.isTrashed=0
                    AND NOT EXISTS (SELECT 1 FROM archived_media ca
                        WHERE ca.volumeName=cover.volumeName AND ca.mediaStoreId=cover.mediaStoreId)
                ORDER BY cover.timelineSortMillis DESC LIMIT 1) AS coverMediaStoreId,
            1 AS isAvailable
            FROM media_items m
            WHERE m.bucketId IS NOT NULL AND m.isAccessible=1 AND m.isTrashed=0
                AND (LOWER(COALESCE(m.bucketDisplayName,'')) LIKE '%selfie%'
                    OR LOWER(COALESCE(m.relativePath,'')) LIKE '%selfie%')
                AND NOT EXISTS (SELECT 1 FROM archived_media a
                    WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId)
            GROUP BY m.volumeName,m.bucketId ORDER BY latestSortMillis DESC""",
    )
    suspend fun selfieFolders(): List<PhysicalAlbumRow>

    /** Which of [ids] sit in a selfie folder: the same rule as [selfieFolders] (`type:selfie`). */
    @Query(
        """SELECT mediaStoreId FROM media_items WHERE volumeName = :volumeName AND isAccessible = 1 AND isTrashed = 0
            AND mediaStoreId IN (:ids) AND bucketId IS NOT NULL
            AND (LOWER(COALESCE(bucketDisplayName,'')) LIKE '%selfie%'
                OR LOWER(COALESCE(relativePath,'')) LIKE '%selfie%')""",
    )
    suspend fun idsInSelfieFolders(volumeName: String, ids: List<Long>): List<Long>

    /** The ids among [ids] with at least one stored QR code, for the `has:qr` filter of an index search. */
    @Query(
        """SELECT mediaStoreId FROM media_items WHERE volumeName = :volumeName AND isAccessible = 1 AND isTrashed = 0
            AND mediaStoreId IN (:ids)
            AND EXISTS (SELECT 1 FROM media_qr_codes q WHERE q.volumeName = media_items.volumeName AND q.mediaStoreId = media_items.mediaStoreId)""",
    )
    suspend fun idsWithQr(volumeName: String, ids: List<Long>): List<Long>

    @RawQuery
    suspend fun rawIds(query: SupportSQLiteQuery): List<Long>

    /** Counts behind the Search tab's content-type suggestions; same visibility rules as the library. */
    @Query(
        """SELECT
            (SELECT COUNT(*) FROM media_items m WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0
                AND (LOWER(COALESCE(m.bucketDisplayName,'')) LIKE '%screenshot%'
                    OR LOWER(COALESCE(m.relativePath,'')) LIKE '%screenshot%'
                    OR LOWER(COALESCE(m.displayName,'')) LIKE '%screenshot%')) AS screenshots,
            (SELECT COUNT(*) FROM media_items m WHERE m.mediaType=3 AND m.isAccessible=1 AND m.isTrashed=0) AS videos,
            (SELECT COUNT(*) FROM media_items m WHERE m.isAccessible=1 AND m.isTrashed=0
                AND (LOWER(COALESCE(m.bucketDisplayName,''))='camera'
                    OR LOWER(COALESCE(m.relativePath,'')) LIKE '%dcim/camera%')) AS camera""",
    )
    suspend fun searchTypeCounts(): SearchTypeCountsRow

    @Query("SELECT * FROM media_items WHERE volumeName = :volumeName AND mediaStoreId = :id")
    suspend fun media(volumeName: String, id: Long): MediaItemEntity?

    /** Every file name the index knows in one folder, trashed ones included: a rename must not take them. */
    @Query("SELECT displayName FROM media_items WHERE volumeName = :volumeName AND relativePath = :relativePath AND displayName IS NOT NULL")
    suspend fun displayNamesInFolder(volumeName: String, relativePath: String): List<String>

    @Query("SELECT isFavorite FROM media_items WHERE volumeName = :volumeName AND mediaStoreId = :id")
    fun observeIsFavorite(volumeName: String, id: Long): Flow<Boolean?>

    @Query("DELETE FROM media_items WHERE volumeName = :volumeName AND mediaStoreId = :id")
    suspend fun deleteMedia(volumeName: String, id: Long): Int

    @Query("SELECT * FROM media_store_checkpoints WHERE volumeName = :volumeName")
    suspend fun checkpoint(volumeName: String): MediaStoreCheckpointEntity?

    @Query("SELECT COUNT(*) FROM media_items")
    suspend fun mediaCount(): Long

    /** Hides one row without touching its identity or saved state; a hidden file is not a deletion. */
    @Query("UPDATE media_items SET isAccessible = 0 WHERE volumeName = :volumeName AND mediaStoreId = :id")
    suspend fun markMediaInaccessible(volumeName: String, id: Long): Int

    @Query("UPDATE media_items SET isAccessible = 0 WHERE volumeName = :volumeName AND mediaStoreId IN (:ids)")
    suspend fun markMediaIdsInaccessible(volumeName: String, ids: List<Long>): Int

    /** Accessible rows whose folder is [relativePathPrefix] or below it ("" matches the whole volume). */
    @Query(
        "SELECT mediaStoreId FROM media_items WHERE volumeName = :volumeName AND isAccessible = 1 " +
            "AND instr(COALESCE(relativePath, ''), :relativePathPrefix) = 1",
    )
    suspend fun accessibleIdsUnderPrefix(volumeName: String, relativePathPrefix: String): List<Long>

    /**
     * Which of [ids] are accessible rows inside the folder (or below it) matching the LIKE [pattern] over the
     * relative path; used to scope a search with `in:`.
     */
    @Query(
        "SELECT mediaStoreId FROM media_items WHERE volumeName = :volumeName AND isAccessible = 1 " +
            "AND mediaStoreId IN (:ids) AND COALESCE(relativePath, '') LIKE :pattern ESCAPE '\\'",
    )
    suspend fun idsInFolder(volumeName: String, ids: List<Long>, pattern: String): List<Long>

    /** Hides the rows under a folder prefix that a MediaStore read did not return. */
    @Transaction
    suspend fun hideFolderRowsNotIn(volumeName: String, relativePathPrefix: String, seenIds: Set<Long>): Int {
        val missing = accessibleIdsUnderPrefix(volumeName, relativePathPrefix).filter { it !in seenIds }
        missing.chunked(500).forEach { markMediaIdsInaccessible(volumeName, it) }
        return missing.size
    }

    @RawQuery
    suspend fun rawCount(query: SupportSQLiteQuery): Long

    /** Only rows still shown are written, so repeating it on a volume that is already gone changes nothing. */
    @Query("UPDATE media_items SET isAccessible = 0 WHERE volumeName = :volumeName AND isAccessible = 1")
    suspend fun markVolumeInaccessible(volumeName: String): Int

    @Query("SELECT * FROM media_store_checkpoints")
    suspend fun checkpoints(): List<MediaStoreCheckpointEntity>

    /** Hides every row of a volume that is not connected and records why, in one step. */
    @Transaction
    suspend fun hideVolume(checkpoint: MediaStoreCheckpointEntity): Int {
        val hidden = markVolumeInaccessible(checkpoint.volumeName)
        // This runs on every library check while the volume is away.
        if (checkpoint(checkpoint.volumeName) != checkpoint) upsertCheckpoint(checkpoint)
        return hidden
    }

    /**
     * Ghost rule of the physical album lists: a folder whose rows are all inaccessible is listed only when its
     * whole volume has no accessible row (an unmounted volume). On a mounted volume it is a folder that was
     * hidden, moved, renamed or deleted, and it is left out instead of showing "storage unavailable".
     */
    @Query(
        """
        SELECT m.volumeName, m.bucketId, MAX(m.bucketDisplayName) AS displayName,
            MAX(m.relativePath) AS relativePath,
            CASE WHEN MAX(m.isAccessible) = 1 THEN SUM(m.isAccessible) ELSE COUNT(*) END AS itemCount,
            MAX(m.timelineSortMillis) AS latestSortMillis,
            (SELECT cover.mediaStoreId FROM media_items AS cover
             WHERE cover.volumeName = m.volumeName AND cover.bucketId = m.bucketId
                AND cover.isTrashed = 0
             ORDER BY cover.isAccessible DESC, cover.timelineSortMillis DESC,
                cover.mediaStoreId DESC LIMIT 1) AS coverMediaStoreId,
            MAX(m.isAccessible) AS isAvailable
        FROM media_items AS m
        WHERE m.bucketId IS NOT NULL AND m.isTrashed = 0
        GROUP BY m.volumeName, m.bucketId
        HAVING MAX(m.isAccessible) = 1
            OR NOT EXISTS (SELECT 1 FROM media_items AS live WHERE live.volumeName = m.volumeName AND live.isAccessible = 1)
        ORDER BY latestSortMillis DESC, m.bucketId DESC, m.volumeName DESC
        """,
    )
    fun physicalAlbums(): androidx.paging.PagingSource<Int, PhysicalAlbumRow>

    @Query(
        """
        SELECT m.volumeName, m.bucketId, MAX(m.bucketDisplayName) AS displayName,
            MAX(m.relativePath) AS relativePath,
            CASE WHEN MAX(m.isAccessible) = 1 THEN SUM(m.isAccessible) ELSE COUNT(*) END AS itemCount,
            MAX(m.timelineSortMillis) AS latestSortMillis,
            (SELECT cover.mediaStoreId FROM media_items AS cover
             WHERE cover.volumeName=m.volumeName AND cover.bucketId=m.bucketId AND cover.isTrashed=0
             ORDER BY cover.isAccessible DESC, cover.timelineSortMillis DESC, cover.mediaStoreId DESC LIMIT 1)
                AS coverMediaStoreId,
            MAX(m.isAccessible) AS isAvailable
        FROM media_items AS m
        WHERE m.bucketId IS NOT NULL AND m.isTrashed=0
        GROUP BY m.volumeName, m.bucketId
        HAVING MAX(m.isAccessible) = 1
            OR NOT EXISTS (SELECT 1 FROM media_items AS live WHERE live.volumeName = m.volumeName AND live.isAccessible = 1)
        ORDER BY latestSortMillis DESC, m.bucketId DESC, m.volumeName DESC
        """,
    )
    fun physicalAlbumOptions(): Flow<List<PhysicalAlbumRow>>

    /**
     * Live folder inventory for the explorer. Counts, bytes, dates and the cover use accessible,
     * non-trashed, non-archived rows, the same set the folder paging source lists. Groups made
     * only of inaccessible rows are still returned, with `accessibleCount = 0`, so the caller can
     * tell an unmounted volume from a hidden folder. Folders with a path group by (volume, path);
     * path-less rows group per
     * (volume, bucket), mirroring how Settings keys them. Rows with neither stay in one group per volume.
     */
    @Query(
        """
        SELECT m.volumeName, m.relativePath, MAX(m.bucketId) AS bucketId,
            MAX(m.bucketDisplayName) AS displayName,
            SUM(CASE WHEN m.isAccessible = 1 THEN 1 ELSE 0 END) AS directCount,
            SUM(CASE WHEN m.isAccessible = 1 AND m.mediaType = 1 THEN 1 ELSE 0 END) AS imageCount,
            SUM(CASE WHEN m.isAccessible = 1 AND m.mediaType = 3 THEN 1 ELSE 0 END) AS videoCount,
            SUM(CASE WHEN m.isAccessible = 1 THEN m.sizeBytes ELSE 0 END) AS totalBytes,
            COALESCE(MIN(CASE WHEN m.isAccessible = 1 THEN m.timelineSortMillis END), 0) AS minSortMillis,
            COALESCE(MAX(CASE WHEN m.isAccessible = 1 THEN m.timelineSortMillis END), 0) AS maxSortMillis,
            COALESCE(MAX(CASE WHEN m.isAccessible = 1 THEN m.dateModifiedSeconds END), 0) AS maxModifiedSeconds,
            (SELECT cover.mediaStoreId FROM media_items AS cover
             WHERE cover.volumeName = m.volumeName AND cover.isTrashed = 0 AND cover.isAccessible = 1
                AND ((m.relativePath IS NOT NULL AND cover.relativePath = m.relativePath)
                  OR (m.relativePath IS NULL AND cover.relativePath IS NULL
                      AND cover.bucketId IS m.bucketId))
                AND NOT EXISTS (SELECT 1 FROM archived_media ca
                    WHERE ca.volumeName = cover.volumeName AND ca.mediaStoreId = cover.mediaStoreId)
             ORDER BY (LOWER(COALESCE(cover.mimeType, '')) IN ($FolderCoverUndecodableMimes) ),
                cover.timelineSortMillis DESC,
                cover.mediaStoreId DESC LIMIT 1) AS coverMediaStoreId,
            (SELECT GROUP_CONCAT(n.mediaStoreId || ':' || n.timelineSortMillis) FROM
                (SELECT cover.mediaStoreId, cover.timelineSortMillis FROM media_items AS cover
                 WHERE cover.volumeName = m.volumeName AND cover.isTrashed = 0 AND cover.isAccessible = 1
                    AND ((m.relativePath IS NOT NULL AND cover.relativePath = m.relativePath)
                      OR (m.relativePath IS NULL AND cover.relativePath IS NULL
                          AND cover.bucketId IS m.bucketId))
                    AND NOT EXISTS (SELECT 1 FROM archived_media ca
                        WHERE ca.volumeName = cover.volumeName AND ca.mediaStoreId = cover.mediaStoreId)
                    AND LOWER(COALESCE(cover.mimeType, '')) NOT IN ($FolderCoverUndecodableMimes)
                 ORDER BY cover.timelineSortMillis DESC, cover.mediaStoreId DESC LIMIT 3) AS n) AS newestItems,
            MAX(m.isAccessible) AS isAvailable,
            SUM(CASE WHEN m.isAccessible = 1 THEN 1 ELSE 0 END) AS accessibleCount
        FROM media_items AS m
        WHERE m.isTrashed = 0
            AND NOT EXISTS (SELECT 1 FROM archived_media a
                WHERE a.volumeName = m.volumeName AND a.mediaStoreId = m.mediaStoreId)
        GROUP BY m.volumeName, m.relativePath,
            CASE WHEN m.relativePath IS NULL THEN m.bucketId END
        """,
    )
    fun folderSummaries(): Flow<List<FolderSummaryRow>>

    @Insert
    suspend fun insertVirtualAlbum(album: VirtualAlbumEntity): Long

    @Query("SELECT * FROM virtual_albums WHERE albumId = :albumId")
    suspend fun virtualAlbum(albumId: Long): VirtualAlbumEntity?

    /** One atomic statement validates membership/access at the write, or clears explicitly. */
    @Query("""
        UPDATE virtual_albums SET chosenCoverVolumeName=:volumeName,
            chosenCoverMediaStoreId=:mediaStoreId, updatedAtMillis=:updatedAtMillis
        WHERE albumId=:albumId AND (
            (:volumeName IS NULL AND :mediaStoreId IS NULL) OR EXISTS (
                SELECT 1 FROM virtual_album_media vm JOIN media_items m
                ON m.volumeName=vm.volumeName AND m.mediaStoreId=vm.mediaStoreId
                WHERE vm.albumId=:albumId AND vm.volumeName=:volumeName AND vm.mediaStoreId=:mediaStoreId
                AND m.isAccessible=1 AND m.isTrashed=0))
    """)
    suspend fun setVirtualAlbumCover(albumId: Long, volumeName: String?, mediaStoreId: Long?, updatedAtMillis: Long): Int

    @Query("SELECT COUNT(*) FROM virtual_album_media WHERE albumId = :albumId")
    suspend fun virtualAlbumMediaCount(albumId: Long): Long

    /**
     * Live item count of one device folder: the rows its grid lists. Unlike [physicalAlbums] it never counts
     * inaccessible rows, or a folder whose files are all gone would be empty and still report them.
     */
    @Query(
        """
        SELECT COUNT(*) FROM media_items
        WHERE volumeName = :volumeName AND bucketId = :bucketId AND isAccessible = 1 AND isTrashed = 0
        """,
    )
    fun observePhysicalAlbumCount(volumeName: String, bucketId: Long): Flow<Long>

    @Query(
        """
        SELECT COUNT(*) FROM media_items
        WHERE volumeName = :volumeName AND bucketId = :bucketId AND isAccessible = 1 AND isTrashed = 0
        """,
    )
    suspend fun physicalAlbumCount(volumeName: String, bucketId: Long): Long

    @Query(
        """
        SELECT COUNT(m.mediaStoreId) FROM virtual_album_media vm
        JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
            AND m.isAccessible = 1 AND m.isTrashed = 0
        WHERE vm.albumId = :albumId
        """,
    )
    suspend fun virtualAlbumCount(albumId: Long): Long

    /** Emits after every write to the tables the album counts read; the value means nothing. */
    @Query("SELECT EXISTS(SELECT 1 FROM media_items) + EXISTS(SELECT 1 FROM virtual_album_media)")
    fun observeAlbumContents(): Flow<Int>

    /** How many of [ids] each device folder still lists. */
    @Query(
        """
        SELECT bucketId AS albumRef, COUNT(*) AS itemCount FROM media_items
        WHERE volumeName = :volumeName AND mediaStoreId IN (:ids) AND bucketId IS NOT NULL
            AND isAccessible = 1 AND isTrashed = 0
        GROUP BY bucketId
        """,
    )
    suspend fun listedPerPhysicalAlbum(volumeName: String, ids: List<Long>): List<ListedPerAlbumRow>

    /** How many of [ids] each album still lists. */
    @Query(
        """
        SELECT vm.albumId AS albumRef, COUNT(*) AS itemCount FROM virtual_album_media vm
        JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
            AND m.isAccessible = 1 AND m.isTrashed = 0
        WHERE vm.volumeName = :volumeName AND vm.mediaStoreId IN (:ids)
        GROUP BY vm.albumId
        """,
    )
    suspend fun listedPerVirtualAlbum(volumeName: String, ids: List<Long>): List<ListedPerAlbumRow>

    /** What [ids] still add to each folder of [folderSummaries]; the groups match its groups. */
    @Query(
        """
        SELECT m.relativePath, MAX(m.bucketId) AS bucketId, COUNT(*) AS itemCount,
            SUM(CASE WHEN m.mediaType = 1 THEN 1 ELSE 0 END) AS imageCount,
            SUM(CASE WHEN m.mediaType = 3 THEN 1 ELSE 0 END) AS videoCount,
            SUM(m.sizeBytes) AS totalBytes
        FROM media_items m
        WHERE m.volumeName = :volumeName AND m.mediaStoreId IN (:ids) AND m.isAccessible = 1 AND m.isTrashed = 0
            AND NOT EXISTS (SELECT 1 FROM archived_media a
                WHERE a.volumeName = m.volumeName AND a.mediaStoreId = m.mediaStoreId)
        GROUP BY m.relativePath, CASE WHEN m.relativePath IS NULL THEN m.bucketId END
        """,
    )
    suspend fun listedPerFolder(volumeName: String, ids: List<Long>): List<ListedPerFolderRow>

    /**
     * What the grid of a device folder shows while the items [hiddenIds] are kept out of it. One transaction, so
     * an item that is recorded as trashed meanwhile is never taken off twice or left in.
     */
    @Transaction
    suspend fun visiblePhysicalAlbumCount(volumeName: String, bucketId: Long, hiddenIds: List<Long>): Long {
        var count = physicalAlbumCount(volumeName, bucketId)
        for (ids in hiddenIds.chunked(500)) {
            count -= listedPerPhysicalAlbum(volumeName, ids).firstOrNull { it.albumRef == bucketId }?.itemCount ?: 0
        }
        return count
    }

    /** [visiblePhysicalAlbumCount] for an album, whose items can be on several volumes. */
    @Transaction
    suspend fun visibleVirtualAlbumCount(albumId: Long, hiddenIdsByVolume: Map<String, List<Long>>): Long {
        var count = virtualAlbumCount(albumId)
        for ((volumeName, hiddenIds) in hiddenIdsByVolume) for (ids in hiddenIds.chunked(500)) {
            count -= listedPerVirtualAlbum(volumeName, ids).firstOrNull { it.albumRef == albumId }?.itemCount ?: 0
        }
        return count
    }

    /** Live item count of one album, counted like [virtualAlbums]. */
    @Query(
        """
        SELECT COUNT(m.mediaStoreId) FROM virtual_album_media vm
        JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
            AND m.isAccessible = 1 AND m.isTrashed = 0
        WHERE vm.albumId = :albumId
        """,
    )
    fun observeVirtualAlbumCount(albumId: Long): Flow<Long>

    @Query(
        """
        UPDATE virtual_albums SET name = :name, normalizedName = :normalizedName,
            updatedAtMillis = :updatedAtMillis WHERE albumId = :albumId
        """,
    )
    suspend fun renameVirtualAlbum(
        albumId: Long,
        name: String,
        normalizedName: String,
        updatedAtMillis: Long,
    ): Int

    @Query("DELETE FROM virtual_albums WHERE albumId = :albumId")
    suspend fun deleteVirtualAlbum(albumId: Long): Int

    // ---- Album folders (F17) ----

    @Insert
    suspend fun insertAlbumFolder(folder: AlbumFolderEntity): Long

    @Query("SELECT * FROM album_folders WHERE folderId = :folderId")
    suspend fun albumFolder(folderId: Long): AlbumFolderEntity?

    @Query("UPDATE album_folders SET name = :name, normalizedName = :normalizedName, updatedAtMillis = :updatedAtMillis WHERE folderId = :folderId")
    suspend fun renameAlbumFolder(folderId: Long, name: String, normalizedName: String, updatedAtMillis: Long): Int

    @Query("UPDATE album_folders SET parentFolderId = :parentFolderId, updatedAtMillis = :updatedAtMillis WHERE folderId = :folderId")
    suspend fun setAlbumFolderParent(folderId: Long, parentFolderId: Long?, updatedAtMillis: Long): Int

    @Query("DELETE FROM album_folders WHERE folderId = :folderId")
    suspend fun deleteAlbumFolder(folderId: Long): Int

    /** Children of a parent; null parent = top level. */
    @Query("SELECT * FROM album_folders WHERE parentFolderId IS :parentFolderId ORDER BY normalizedName, folderId")
    suspend fun childAlbumFolders(parentFolderId: Long?): List<AlbumFolderEntity>

    /** Id of a sibling with this normalized name (null parent = top level), ignoring [exceptFolderId]. */
    @Query("SELECT folderId FROM album_folders WHERE parentFolderId IS :parentFolderId AND normalizedName = :normalizedName AND folderId != :exceptFolderId LIMIT 1")
    suspend fun siblingAlbumFolderId(parentFolderId: Long?, normalizedName: String, exceptFolderId: Long): Long?

    @Query("SELECT * FROM album_folders")
    fun observeAlbumFolders(): Flow<List<AlbumFolderEntity>>

    /** Ancestors of a folder including itself, root first. */
    @Query(
        """
        WITH RECURSIVE chain(folderId, parentFolderId, depth) AS (
            SELECT folderId, parentFolderId, 0 FROM album_folders WHERE folderId = :folderId
            UNION ALL
            SELECT f.folderId, f.parentFolderId, chain.depth + 1
            FROM album_folders f JOIN chain ON f.folderId = chain.parentFolderId
        )
        SELECT f.* FROM chain JOIN album_folders f ON f.folderId = chain.folderId ORDER BY chain.depth DESC
        """,
    )
    suspend fun albumFolderPath(folderId: Long): List<AlbumFolderEntity>

    /** Descendants of a folder including itself, with their depth below it (0 = itself). */
    @Query(
        """
        WITH RECURSIVE sub(folderId, depth) AS (
            SELECT folderId, 0 FROM album_folders WHERE folderId = :folderId
            UNION ALL
            SELECT f.folderId, sub.depth + 1 FROM album_folders f JOIN sub ON f.parentFolderId = sub.folderId
        )
        SELECT folderId, depth FROM sub
        """,
    )
    suspend fun albumFolderSubtree(folderId: Long): List<AlbumFolderDepthRow>

    @Query("SELECT * FROM album_folder_members WHERE folderId = :folderId")
    suspend fun albumFolderMembers(folderId: Long): List<AlbumFolderMemberEntity>

    @Query("SELECT * FROM album_folder_members WHERE kind = :kind AND volumeName = :volumeName AND albumRef = :albumRef")
    suspend fun albumFolderMemberOf(kind: String, volumeName: String, albumRef: Long): AlbumFolderMemberEntity?

    @Upsert
    suspend fun upsertAlbumFolderMembers(members: List<AlbumFolderMemberEntity>)

    @Query("DELETE FROM album_folder_members WHERE kind = :kind AND volumeName = :volumeName AND albumRef = :albumRef")
    suspend fun deleteAlbumFolderMember(kind: String, volumeName: String, albumRef: Long): Int

    @Query("SELECT COUNT(*) FROM album_folder_members WHERE folderId = :folderId")
    suspend fun albumFolderMemberCount(folderId: Long): Int

    @Query("UPDATE album_folder_members SET folderId = :toFolderId WHERE folderId = :fromFolderId")
    suspend fun reparentAlbumFolderMembers(fromFolderId: Long, toFolderId: Long): Int

    @Query("DELETE FROM album_folder_members WHERE folderId = :folderId")
    suspend fun deleteAlbumFolderMembers(folderId: Long): Int

    /** Live members of every folder with the cover for the mosaic; orphans (deleted album, vanished bucket) are excluded. */
    @Query(
        """
        SELECT fm.kind, fm.volumeName, fm.albumRef, fm.folderId,
            (SELECT vm2.volumeName FROM virtual_album_media vm2
             JOIN virtual_albums choice ON choice.albumId = vm2.albumId
             JOIN media_items m2 ON m2.volumeName = vm2.volumeName AND m2.mediaStoreId = vm2.mediaStoreId
             WHERE vm2.albumId = va.albumId AND m2.isAccessible = 1 AND m2.isTrashed = 0
             ORDER BY CASE WHEN vm2.volumeName = choice.chosenCoverVolumeName AND vm2.mediaStoreId = choice.chosenCoverMediaStoreId THEN 0 ELSE 1 END,
                m2.timelineSortMillis DESC, m2.mediaStoreId DESC, m2.volumeName DESC LIMIT 1) AS coverVolumeName,
            (SELECT vm2.mediaStoreId FROM virtual_album_media vm2
             JOIN virtual_albums choice ON choice.albumId = vm2.albumId
             JOIN media_items m2 ON m2.volumeName = vm2.volumeName AND m2.mediaStoreId = vm2.mediaStoreId
             WHERE vm2.albumId = va.albumId AND m2.isAccessible = 1 AND m2.isTrashed = 0
             ORDER BY CASE WHEN vm2.volumeName = choice.chosenCoverVolumeName AND vm2.mediaStoreId = choice.chosenCoverMediaStoreId THEN 0 ELSE 1 END,
                m2.timelineSortMillis DESC, m2.mediaStoreId DESC, m2.volumeName DESC LIMIT 1) AS coverMediaStoreId
        FROM album_folder_members fm JOIN virtual_albums va ON fm.kind = 'V' AND fm.albumRef = va.albumId
        UNION ALL
        SELECT fm.kind, fm.volumeName, fm.albumRef, fm.folderId, fm.volumeName AS coverVolumeName,
            (SELECT cover.mediaStoreId FROM media_items AS cover
             WHERE cover.volumeName = fm.volumeName AND cover.bucketId = fm.albumRef AND cover.isTrashed = 0
             ORDER BY cover.isAccessible DESC, cover.timelineSortMillis DESC, cover.mediaStoreId DESC LIMIT 1) AS coverMediaStoreId
        FROM album_folder_members fm
        WHERE fm.kind = 'P' AND EXISTS (SELECT 1 FROM media_items live
            WHERE live.volumeName = fm.volumeName AND live.bucketId = fm.albumRef AND live.isTrashed = 0)
        """,
    )
    fun observeAlbumFolderMembers(): Flow<List<AlbumFolderMemberCoverRow>>

    /** Virtual albums that sit directly in a folder, newest first. */
    @Query(
        """
        SELECT a.albumId, a.name, COUNT(m.mediaStoreId) AS itemCount,
            MAX(m.timelineSortMillis) AS latestSortMillis,
            (SELECT vm2.volumeName FROM virtual_album_media vm2
             JOIN virtual_albums choice ON choice.albumId=vm2.albumId
             JOIN media_items m2 ON m2.volumeName = vm2.volumeName AND m2.mediaStoreId = vm2.mediaStoreId
             WHERE vm2.albumId = a.albumId AND m2.isAccessible = 1 AND m2.isTrashed = 0
             ORDER BY CASE WHEN vm2.volumeName=choice.chosenCoverVolumeName AND vm2.mediaStoreId=choice.chosenCoverMediaStoreId THEN 0 ELSE 1 END,
                m2.timelineSortMillis DESC, m2.mediaStoreId DESC, m2.volumeName DESC LIMIT 1) AS coverVolumeName,
            (SELECT vm2.mediaStoreId FROM virtual_album_media vm2
             JOIN virtual_albums choice ON choice.albumId=vm2.albumId
             JOIN media_items m2 ON m2.volumeName = vm2.volumeName AND m2.mediaStoreId = vm2.mediaStoreId
             WHERE vm2.albumId = a.albumId AND m2.isAccessible = 1 AND m2.isTrashed = 0
             ORDER BY CASE WHEN vm2.volumeName=choice.chosenCoverVolumeName AND vm2.mediaStoreId=choice.chosenCoverMediaStoreId THEN 0 ELSE 1 END,
                m2.timelineSortMillis DESC, m2.mediaStoreId DESC, m2.volumeName DESC LIMIT 1) AS coverMediaStoreId
        FROM virtual_albums a
        JOIN album_folder_members fm ON fm.kind = 'V' AND fm.albumRef = a.albumId AND fm.folderId = :folderId
        LEFT JOIN virtual_album_media vm ON vm.albumId = a.albumId
        LEFT JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
            AND m.isAccessible = 1 AND m.isTrashed = 0
        GROUP BY a.albumId
        ORDER BY a.updatedAtMillis DESC, a.albumId DESC
        """,
    )
    fun observeFolderVirtualAlbums(folderId: Long): Flow<List<VirtualAlbumRow>>

    /** Device-folder albums that sit directly in a folder; same ghost rule as [physicalAlbums]. */
    @Query(
        """
        SELECT m.volumeName, m.bucketId, MAX(m.bucketDisplayName) AS displayName,
            MAX(m.relativePath) AS relativePath,
            CASE WHEN MAX(m.isAccessible) = 1 THEN SUM(m.isAccessible) ELSE COUNT(*) END AS itemCount,
            MAX(m.timelineSortMillis) AS latestSortMillis,
            (SELECT cover.mediaStoreId FROM media_items AS cover
             WHERE cover.volumeName = m.volumeName AND cover.bucketId = m.bucketId
                AND cover.isTrashed = 0
             ORDER BY cover.isAccessible DESC, cover.timelineSortMillis DESC,
                cover.mediaStoreId DESC LIMIT 1) AS coverMediaStoreId,
            MAX(m.isAccessible) AS isAvailable
        FROM media_items AS m
        JOIN album_folder_members fm ON fm.kind = 'P' AND fm.volumeName = m.volumeName
            AND fm.albumRef = m.bucketId AND fm.folderId = :folderId
        WHERE m.bucketId IS NOT NULL AND m.isTrashed = 0
        GROUP BY m.volumeName, m.bucketId
        HAVING MAX(m.isAccessible) = 1
            OR NOT EXISTS (SELECT 1 FROM media_items AS live WHERE live.volumeName = m.volumeName AND live.isAccessible = 1)
        ORDER BY latestSortMillis DESC, m.bucketId DESC, m.volumeName DESC
        """,
    )
    fun observeFolderPhysicalAlbums(folderId: Long): Flow<List<PhysicalAlbumRow>>

    @Query("SELECT albumId FROM virtual_album_media WHERE volumeName = :volumeName AND mediaStoreId = :mediaStoreId")
    suspend fun virtualAlbumIdsOf(volumeName: String, mediaStoreId: Long): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addVirtualAlbumMedia(items: List<VirtualAlbumMediaEntity>): List<Long>

    @Query(
        """
        DELETE FROM virtual_album_media
        WHERE albumId = :albumId AND volumeName = :volumeName AND mediaStoreId = :mediaStoreId
        """,
    )
    suspend fun removeVirtualAlbumMedia(albumId: Long, volumeName: String, mediaStoreId: Long): Int

    @Query(
        """
        SELECT a.albumId, a.name, COUNT(m.mediaStoreId) AS itemCount,
            MAX(m.timelineSortMillis) AS latestSortMillis,
            (SELECT vm2.volumeName FROM virtual_album_media vm2
             JOIN virtual_albums choice ON choice.albumId=vm2.albumId
             JOIN media_items m2 ON m2.volumeName = vm2.volumeName AND m2.mediaStoreId = vm2.mediaStoreId
             WHERE vm2.albumId = a.albumId AND m2.isAccessible = 1 AND m2.isTrashed = 0
             ORDER BY CASE WHEN vm2.volumeName=choice.chosenCoverVolumeName AND vm2.mediaStoreId=choice.chosenCoverMediaStoreId THEN 0 ELSE 1 END,
                m2.timelineSortMillis DESC, m2.mediaStoreId DESC, m2.volumeName DESC LIMIT 1) AS coverVolumeName,
            (SELECT vm2.mediaStoreId FROM virtual_album_media vm2
             JOIN virtual_albums choice ON choice.albumId=vm2.albumId
             JOIN media_items m2 ON m2.volumeName = vm2.volumeName AND m2.mediaStoreId = vm2.mediaStoreId
             WHERE vm2.albumId = a.albumId AND m2.isAccessible = 1 AND m2.isTrashed = 0
             ORDER BY CASE WHEN vm2.volumeName=choice.chosenCoverVolumeName AND vm2.mediaStoreId=choice.chosenCoverMediaStoreId THEN 0 ELSE 1 END,
                m2.timelineSortMillis DESC, m2.mediaStoreId DESC, m2.volumeName DESC LIMIT 1) AS coverMediaStoreId
        FROM virtual_albums a
        LEFT JOIN virtual_album_media vm ON vm.albumId = a.albumId
        LEFT JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
            AND m.isAccessible = 1 AND m.isTrashed = 0
        GROUP BY a.albumId
        ORDER BY a.updatedAtMillis DESC, a.albumId DESC
        """,
    )
    fun virtualAlbums(): androidx.paging.PagingSource<Int, VirtualAlbumRow>

    @Query(
        """
        SELECT m.* FROM media_items m
        WHERE m.volumeName = :volumeName AND m.bucketId = :bucketId
            AND m.isAccessible = 1 AND m.isTrashed = 0
            AND (:mediaType = 0 OR m.mediaType = :mediaType)
        ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit
        """,
    )
    suspend fun firstPhysicalAlbumPage(
        volumeName: String,
        bucketId: Long,
        mediaType: Int,
        limit: Int,
    ): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM media_items m
        WHERE m.volumeName = :volumeName AND m.bucketId = :bucketId
            AND m.isAccessible = 1 AND m.isTrashed = 0
            AND (:mediaType = 0 OR m.mediaType = :mediaType) AND (
                m.timelineSortMillis < :afterSortMillis OR
                (m.timelineSortMillis = :afterSortMillis AND m.mediaStoreId < :afterMediaStoreId)
            )
        ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit
        """,
    )
    suspend fun physicalAlbumPageAfter(
        volumeName: String,
        bucketId: Long,
        mediaType: Int,
        afterSortMillis: Long,
        afterMediaStoreId: Long,
        limit: Int,
    ): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM media_items m
        WHERE m.volumeName = :volumeName AND m.bucketId = :bucketId
            AND m.isAccessible = 1 AND m.isTrashed = 0
            AND (:mediaType = 0 OR m.mediaType = :mediaType)
        ORDER BY m.timelineSortMillis ASC, m.mediaStoreId ASC, m.volumeName ASC LIMIT :limit
        """,
    )
    suspend fun firstPhysicalAlbumPageOldest(
        volumeName: String,
        bucketId: Long,
        mediaType: Int,
        limit: Int,
    ): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM media_items m
        WHERE m.volumeName = :volumeName AND m.bucketId = :bucketId
            AND m.isAccessible = 1 AND m.isTrashed = 0
            AND (:mediaType = 0 OR m.mediaType = :mediaType) AND (
                m.timelineSortMillis > :afterSortMillis OR
                (m.timelineSortMillis = :afterSortMillis AND m.mediaStoreId > :afterMediaStoreId)
            )
        ORDER BY m.timelineSortMillis ASC, m.mediaStoreId ASC, m.volumeName ASC LIMIT :limit
        """,
    )
    suspend fun physicalAlbumPageAfterOldest(
        volumeName: String,
        bucketId: Long,
        mediaType: Int,
        afterSortMillis: Long,
        afterMediaStoreId: Long,
        limit: Int,
    ): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM virtual_album_media vm
        JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
        WHERE vm.albumId = :albumId AND m.isAccessible = 1 AND m.isTrashed = 0
            AND (:mediaType = 0 OR m.mediaType = :mediaType)
        ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit
        """,
    )
    suspend fun firstVirtualAlbumPage(albumId: Long, mediaType: Int, limit: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM virtual_album_media vm
        JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
        WHERE vm.albumId = :albumId AND m.isAccessible = 1 AND m.isTrashed = 0
            AND (:mediaType = 0 OR m.mediaType = :mediaType) AND (
                m.timelineSortMillis < :afterSortMillis OR
                (m.timelineSortMillis = :afterSortMillis AND m.mediaStoreId < :afterMediaStoreId) OR
                (m.timelineSortMillis = :afterSortMillis AND m.mediaStoreId = :afterMediaStoreId
                    AND m.volumeName < :afterVolumeName)
            )
        ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit
        """,
    )
    suspend fun virtualAlbumPageAfter(
        albumId: Long,
        mediaType: Int,
        afterSortMillis: Long,
        afterMediaStoreId: Long,
        afterVolumeName: String,
        limit: Int,
    ): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM virtual_album_media vm
        JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
        WHERE vm.albumId = :albumId AND m.isAccessible = 1 AND m.isTrashed = 0
            AND (:mediaType = 0 OR m.mediaType = :mediaType)
        ORDER BY m.timelineSortMillis ASC, m.mediaStoreId ASC, m.volumeName ASC LIMIT :limit
        """,
    )
    suspend fun firstVirtualAlbumPageOldest(albumId: Long, mediaType: Int, limit: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM virtual_album_media vm
        JOIN media_items m ON m.volumeName = vm.volumeName AND m.mediaStoreId = vm.mediaStoreId
        WHERE vm.albumId = :albumId AND m.isAccessible = 1 AND m.isTrashed = 0
            AND (:mediaType = 0 OR m.mediaType = :mediaType) AND (
                m.timelineSortMillis > :afterSortMillis OR
                (m.timelineSortMillis = :afterSortMillis AND m.mediaStoreId > :afterMediaStoreId) OR
                (m.timelineSortMillis = :afterSortMillis AND m.mediaStoreId = :afterMediaStoreId
                    AND m.volumeName > :afterVolumeName)
            )
        ORDER BY m.timelineSortMillis ASC, m.mediaStoreId ASC, m.volumeName ASC LIMIT :limit
        """,
    )
    suspend fun virtualAlbumPageAfterOldest(
        albumId: Long,
        mediaType: Int,
        afterSortMillis: Long,
        afterMediaStoreId: Long,
        afterVolumeName: String,
        limit: Int,
    ): List<MediaItemEntity>

    @Query(
        """
        SELECT CASE WHEN COUNT(*) = 0 THEN 0 ELSE MAX(isAccessible) END FROM media_items
        WHERE volumeName = :volumeName AND bucketId = :bucketId
        """,
    )
    suspend fun isPhysicalAlbumAvailable(volumeName: String, bucketId: Long): Boolean

    @Query("DELETE FROM media_items WHERE volumeName = :volumeName")
    suspend fun deleteVolumeIndex(volumeName: String): Int
}
