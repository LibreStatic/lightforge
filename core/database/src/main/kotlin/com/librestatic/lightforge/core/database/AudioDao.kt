package com.librestatic.lightforge.core.database

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface AudioDao {
    @Query("SELECT * FROM audio_checkpoints WHERE volumeName=:volumeName")
    suspend fun checkpoint(volumeName: String): AudioCheckpointEntity?

    @Query("SELECT * FROM audio_checkpoints")
    suspend fun checkpoints(): List<AudioCheckpointEntity>

    @Upsert
    suspend fun upsertCheckpoint(checkpoint: AudioCheckpointEntity)

    @Upsert
    suspend fun upsertItems(items: List<AudioItemEntity>)

    /** A page of a scan and how far it got, together: an interrupted scan goes on from here. */
    @Transaction
    suspend fun commitPage(items: List<AudioItemEntity>, checkpoint: AudioCheckpointEntity) {
        upsertItems(items)
        upsertCheckpoint(checkpoint)
    }

    @Query("DELETE FROM audio_items WHERE volumeName=:volumeName AND lastSeenScanId!=:scanId")
    suspend fun deleteNotSeen(volumeName: String, scanId: Long): Int

    @Transaction
    suspend fun completeScan(checkpoint: AudioCheckpointEntity, scanId: Long): Int {
        val deleted = deleteNotSeen(checkpoint.volumeName, scanId)
        upsertCheckpoint(checkpoint)
        return deleted
    }

    @Query("SELECT mediaStoreId FROM audio_items WHERE volumeName=:volumeName ORDER BY mediaStoreId")
    suspend fun ids(volumeName: String): List<Long>

    /** At most a few hundred ids at a time: they are bound one by one. */
    @Query("DELETE FROM audio_items WHERE volumeName=:volumeName AND mediaStoreId IN (:ids)")
    suspend fun deleteIds(volumeName: String, ids: List<Long>): Int

    @Query("UPDATE audio_items SET isAccessible=0 WHERE volumeName=:volumeName AND isAccessible=1")
    suspend fun hideItems(volumeName: String): Int

    /** Hides the audio of a volume; [scanState] makes the next sync read it whole again before showing it. */
    @Transaction
    suspend fun hideVolume(volumeName: String, scanState: String): Int {
        val current = checkpoint(volumeName)
        val hidden = current?.copy(scanState = scanState, activeScanId = null)
        if (hidden != null && hidden != current) upsertCheckpoint(hidden)
        return hideItems(volumeName)
    }

    @Query("SELECT * FROM audio_items WHERE volumeName=:volumeName AND mediaStoreId=:id AND isAccessible=1")
    suspend fun item(volumeName: String, id: Long): AudioItemEntity?

    /** The audio of one folder (not of the folders in it) by name, as its queue plays it. */
    @Query(
        "SELECT * FROM audio_items WHERE volumeName=:volumeName AND relativePath=:relativePath AND kind IN (:kinds) " +
            "AND isAccessible=1 AND isTrashed=0 ORDER BY nameSortKey, mediaStoreId",
    )
    suspend fun folderItems(volumeName: String, relativePath: String, kinds: List<String>): List<AudioItemEntity>

    /** What a backup takes along when the person asked for audio. Files of a server are not on the device. */
    @Query(
        "SELECT * FROM audio_items WHERE kind IN (:kinds) AND isAccessible=1 AND isTrashed=0 " +
            "AND volumeName NOT LIKE 'server:%' ORDER BY volumeName, mediaStoreId",
    )
    suspend fun backupItems(kinds: List<String>): List<AudioItemEntity>

    /** The audio of the device, without the one of servers. */
    @Query(
        "SELECT COUNT(*) FROM audio_items WHERE kind IN (:kinds) AND isAccessible=1 AND isTrashed=0 " +
            "AND volumeName NOT LIKE 'server:%'",
    )
    fun observeCount(kinds: List<String>): Flow<Long>

    /** A list of audio; the SQL and its order come from whoever asks. */
    @RawQuery(observedEntities = [AudioItemEntity::class])
    fun list(query: SupportSQLiteQuery): PagingSource<Int, AudioItemEntity>

    @RawQuery(observedEntities = [AudioItemEntity::class])
    fun observeNumber(query: SupportSQLiteQuery): Flow<Long>

    @RawQuery
    suspend fun items(query: SupportSQLiteQuery): List<AudioItemEntity>

    /** The folders of the device with audio, to be joined with [LibraryDao.folderSummaries]. */
    @Query(
        "SELECT volumeName, relativePath, MIN(bucketId) AS bucketId, MIN(bucketDisplayName) AS displayName, COUNT(*) AS directCount, " +
            "0 AS imageCount, 0 AS videoCount, SUM(sizeBytes) AS totalBytes, MIN(timelineSortMillis) AS minSortMillis, " +
            "MAX(timelineSortMillis) AS maxSortMillis, NULL AS coverMediaStoreId, 1 AS isAvailable, COUNT(*) AS accessibleCount, " +
            "MAX(dateModifiedSeconds) AS maxModifiedSeconds, NULL AS newestItems FROM audio_items " +
            "WHERE isAccessible=1 AND isTrashed=0 AND kind IN (:kinds) AND volumeName NOT LIKE 'server:%' " +
            "GROUP BY volumeName, relativePath, CASE WHEN relativePath IS NULL THEN bucketId END",
    )
    fun folderSummaries(kinds: List<String>): Flow<List<FolderSummaryRow>>

    /** The folders of [folderSummaries] without a single photo or video that is shown, by date. */
    @Query(
        "SELECT a.volumeName, MIN(a.relativePath) AS relativePath, a.bucketId, MIN(a.bucketDisplayName) AS displayName, " +
            "COUNT(*) AS directCount, 0 AS imageCount, 0 AS videoCount, SUM(a.sizeBytes) AS totalBytes, " +
            "MIN(a.timelineSortMillis) AS minSortMillis, MAX(a.timelineSortMillis) AS maxSortMillis, NULL AS coverMediaStoreId, " +
            "1 AS isAvailable, COUNT(*) AS accessibleCount, MAX(a.dateModifiedSeconds) AS maxModifiedSeconds, NULL AS newestItems " +
            "FROM audio_items a WHERE a.isAccessible=1 AND a.isTrashed=0 AND a.kind IN (:kinds) AND a.bucketId IS NOT NULL " +
            "AND a.volumeName NOT LIKE 'server:%' AND NOT EXISTS (SELECT 1 FROM media_items m WHERE m.volumeName=a.volumeName " +
            "AND m.bucketId=a.bucketId AND m.isTrashed=0) GROUP BY a.volumeName, a.bucketId ORDER BY maxSortMillis DESC LIMIT 300",
    )
    fun onlyAudioFolders(kinds: List<String>): Flow<List<FolderSummaryRow>>

    /** Between which dates the shown audio is, again each time some of it changes. */
    @Query(
        "SELECT MIN(timelineSortMillis) AS oldest, MAX(timelineSortMillis) AS newest FROM audio_items " +
            "WHERE isAccessible=1 AND isTrashed=0 AND kind IN (:kinds)",
    )
    fun observeDates(kinds: List<String>): Flow<ServerDates>

    @RawQuery
    suspend fun dayCounts(query: SupportSQLiteQuery): List<TimelineDayCountRow>

    /** Everything known about one folder of a server. */
    @Query("SELECT * FROM audio_items WHERE volumeName=:volumeName AND relativePath=:relativePath")
    suspend fun inFolder(volumeName: String, relativePath: String): List<AudioItemEntity>

    @Query("SELECT DISTINCT relativePath FROM audio_items WHERE volumeName=:volumeName AND relativePath IS NOT NULL")
    suspend fun folders(volumeName: String): List<String>

    @Query("SELECT DISTINCT volumeName FROM audio_items WHERE volumeName LIKE 'server:%'")
    suspend fun serverVolumes(): List<String>

    @Query("DELETE FROM audio_items WHERE volumeName=:volumeName AND relativePath=:relativePath")
    suspend fun deleteFolder(volumeName: String, relativePath: String): Int

    @Query("DELETE FROM audio_items WHERE volumeName=:volumeName")
    suspend fun deleteVolume(volumeName: String): Int

    @Query(
        "UPDATE audio_items SET durationMillis=:durationMillis WHERE volumeName=:volumeName AND mediaStoreId=:id " +
            "AND durationMillis!=:durationMillis",
    )
    suspend fun setDuration(volumeName: String, id: Long, durationMillis: Long): Int
}

/** The volume of the audio of the server [connectionId]. Volumes of the device never have a colon. */
fun serverAudioVolume(connectionId: String): String = "$ServerAudioPrefix$connectionId"

/** The server whose audio is in this volume; null for a volume of the device. */
fun audioServer(volumeName: String): String? =
    volumeName.takeIf { it.startsWith(ServerAudioPrefix) }?.removePrefix(ServerAudioPrefix)

private const val ServerAudioPrefix = "server:"
