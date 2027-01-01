package com.librestatic.lightforge.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** Lists of ids are bound one by one: at most a few hundred in each call. */
@Dao
interface ServerItemsDao {
    @Query("SELECT * FROM server_items WHERE itemId=:id")
    suspend fun item(id: Long): ServerItemEntity?

    @Query("SELECT * FROM server_items WHERE connectionId=:connectionId AND folder=:folder AND displayName=:name")
    suspend fun item(connectionId: String, folder: String, name: String): ServerItemEntity?

    @Query(
        "SELECT itemId, displayName, mediaType, mimeType, sizeBytes, modifiedMillis, missingSinceMillis " +
            "FROM server_items WHERE connectionId=:connectionId AND folder=:folder",
    )
    suspend fun versions(connectionId: String, folder: String): List<ServerItemVersion>

    @Query("SELECT COUNT(*) FROM server_items WHERE missingSinceMillis IS NULL")
    fun observeCount(): Flow<Long>

    @Insert
    suspend fun insert(items: List<ServerItemEntity>)

    /** The file changed. What was read from inside it goes, except its date: another one takes its place when it is known. */
    @Query(
        "UPDATE server_items SET mediaType=:mediaType, mimeType=:mimeType, sizeBytes=:sizeBytes, modifiedMillis=:modifiedMillis, " +
            "timelineSortMillis=COALESCE(dateTakenMillis, :fileDateMillis), width=0, height=0, durationMillis=0, " +
            "isAnimated=:isAnimated, missingSinceMillis=NULL, pictureVersion=0 WHERE itemId=:id",
    )
    suspend fun replaceVersion(
        id: Long, mediaType: Int, mimeType: String, sizeBytes: Long, modifiedMillis: Long, fileDateMillis: Long, isAnimated: Boolean,
    )

    /** The same file, whose contents turned out to be of another type, or that is back. */
    @Query(
        "UPDATE server_items SET mediaType=:mediaType, mimeType=:mimeType, isAnimated=:isAnimated, missingSinceMillis=NULL " +
            "WHERE itemId=:id",
    )
    suspend fun correctType(id: Long, mediaType: Int, mimeType: String, isAnimated: Boolean)

    /** What the contents of that version of the file say. Changes nothing, and wakes nobody, when it was already known. */
    @Query(
        "UPDATE server_items SET width=:width, height=:height, durationMillis=:durationMillis, dateTakenMillis=:takenMillis, " +
            "timelineSortMillis=COALESCE(:takenMillis, :fileDateMillis) " +
            "WHERE connectionId=:connectionId AND folder=:folder AND displayName=:name AND sizeBytes=:sizeBytes " +
            "AND modifiedMillis=:modifiedMillis AND (width!=:width OR height!=:height OR durationMillis!=:durationMillis " +
            "OR dateTakenMillis IS NOT :takenMillis)",
    )
    suspend fun setDetails(
        connectionId: String, folder: String, name: String, sizeBytes: Long, modifiedMillis: Long,
        width: Int, height: Int, durationMillis: Long, takenMillis: Long?, fileDateMillis: Long,
    ): Int

    @Query("UPDATE server_items SET missingSinceMillis=:now WHERE itemId IN (:ids) AND missingSinceMillis IS NULL")
    suspend fun setMissing(ids: List<Long>, now: Long): Int

    @Query(
        "UPDATE server_items SET missingSinceMillis=:now WHERE connectionId=:connectionId AND folder=:folder AND missingSinceMillis IS NULL",
    )
    suspend fun setFolderMissing(connectionId: String, folder: String, now: Long): Int

    @Query("SELECT DISTINCT folder FROM server_items WHERE connectionId=:connectionId AND missingSinceMillis IS NULL")
    suspend fun shownFolders(connectionId: String): List<String>

    @Query("SELECT DISTINCT folder FROM server_items WHERE connectionId=:connectionId")
    suspend fun folders(connectionId: String): List<String>

    /** One file that is no longer on the server. */
    @Query(
        "UPDATE server_items SET missingSinceMillis=:now WHERE connectionId=:connectionId AND folder=:folder AND displayName=:name " +
            "AND missingSinceMillis IS NULL",
    )
    suspend fun setFileMissing(connectionId: String, folder: String, name: String, now: Long): Int

    /** There is a good picture of these now. */
    @Query("UPDATE server_items SET pictureVersion=(pictureVersion+1)%1000 WHERE itemId IN (:ids) AND pictureVersion%2=0")
    suspend fun setPictureReady(ids: List<Long>): Int

    /** The picture of these could not be had, and is worth another try. */
    @Query("UPDATE server_items SET pictureVersion=(pictureVersion+2)%1000 WHERE itemId IN (:ids)")
    suspend fun retryPicture(ids: List<Long>): Int

    /**
     * The photos that Photos shows and that still miss one of the analyses asked for, each by the version of what makes
     * it, or null when it is not wanted. The last ones that came go first.
     */
    @Query(
        "SELECT * FROM server_items s WHERE s.mediaType=1 AND s.missingSinceMillis IS NULL AND s.itemId<:before AND (" +
            "(:labels IS NOT NULL AND NOT EXISTS (SELECT 1 FROM media_label_runs r WHERE r.volumeName='$ServerItemsVolume' AND r.mediaStoreId=s.itemId AND r.modelVersion=:labels)) OR " +
            "(:codes IS NOT NULL AND NOT EXISTS (SELECT 1 FROM media_qr_runs r WHERE r.volumeName='$ServerItemsVolume' AND r.mediaStoreId=s.itemId AND r.modelVersion=:codes)) OR " +
            "(:faces IS NOT NULL AND NOT EXISTS (SELECT 1 FROM face_detection_runs r WHERE r.volumeName='$ServerItemsVolume' AND r.mediaStoreId=s.itemId AND r.modelVersion=:faces))) " +
            "ORDER BY s.itemId DESC LIMIT :limit",
    )
    suspend fun pendingAnalysis(labels: String?, codes: String?, faces: String?, before: Long, limit: Int): List<ServerItemEntity>

    /** The versions of what already looked at this photo: labels, codes and faces have different ones. */
    @Query(
        "SELECT modelVersion FROM media_label_runs WHERE volumeName='$ServerItemsVolume' AND mediaStoreId=:id " +
            "UNION SELECT modelVersion FROM media_qr_runs WHERE volumeName='$ServerItemsVolume' AND mediaStoreId=:id " +
            "UNION SELECT modelVersion FROM face_detection_runs WHERE volumeName='$ServerItemsVolume' AND mediaStoreId=:id",
    )
    suspend fun analysedWith(id: Long): List<String>

    /** What nobody saw for long and the person decided nothing about. */
    @Query("DELETE FROM server_items WHERE missingSinceMillis<:before AND $NothingDecided")
    suspend fun deleteMissing(before: Long): Int

    @Query("DELETE FROM server_items WHERE connectionId=:connectionId AND $NothingDecided")
    suspend fun deleteUnmarked(connectionId: String): Int

    @Query("UPDATE server_items SET isFavorite=:favorite WHERE itemId IN (:ids) AND isFavorite!=:favorite")
    suspend fun setFavorite(ids: List<Long>, favorite: Boolean): Int

    /** What was archived before keeps its date. */
    @Query("UPDATE server_items SET archivedAtMillis=:atMillis WHERE itemId IN (:ids) AND archivedAtMillis IS NULL")
    suspend fun archive(ids: List<Long>, atMillis: Long): Int

    @Query("UPDATE server_items SET archivedAtMillis=NULL WHERE itemId IN (:ids) AND archivedAtMillis IS NOT NULL")
    suspend fun unarchive(ids: List<Long>): Int

    @Query(
        "SELECT connectionId, folder, displayName, isFavorite, archivedAtMillis FROM server_items " +
            "WHERE isFavorite=1 OR archivedAtMillis IS NOT NULL ORDER BY connectionId, folder, displayName LIMIT :limit",
    )
    suspend fun marks(limit: Int): List<ServerMarkRow>

    /** Adds a decision to the one there may be; it never takes one back. */
    @Query(
        "UPDATE server_items SET isFavorite=MAX(isFavorite, :favorite), archivedAtMillis=COALESCE(archivedAtMillis, :archivedAtMillis) " +
            "WHERE itemId=:id",
    )
    suspend fun addMarks(id: Long, favorite: Boolean, archivedAtMillis: Long?)

    @Query("SELECT * FROM server_items WHERE connectionId=:connectionId AND itemId>:after ORDER BY itemId LIMIT 500")
    suspend fun itemsOf(connectionId: String, after: Long): List<ServerItemEntity>

    @Query("SELECT * FROM server_items WHERE connectionId=:connectionId AND folder=:folder")
    suspend fun itemsIn(connectionId: String, folder: String): List<ServerItemEntity>

    @Query(
        "SELECT * FROM server_items WHERE isFavorite=1 AND missingSinceMillis IS NULL AND archivedAtMillis IS NULL " +
            "ORDER BY timelineSortMillis DESC, itemId DESC LIMIT :limit",
    )
    suspend fun favorites(limit: Int): List<ServerItemEntity>

    @Query("SELECT COUNT(*) FROM server_items WHERE missingSinceMillis IS NULL AND archivedAtMillis IS NOT NULL")
    fun observeArchivedCount(): Flow<Long>

    @Query("SELECT isFavorite FROM server_items WHERE itemId=:id")
    fun observeFavorite(id: Long): Flow<Boolean?>

    @Query("SELECT archivedAtMillis IS NOT NULL FROM server_items WHERE itemId=:id")
    fun observeArchived(id: Long): Flow<Boolean?>

    /** The same photo in another place; its id and its marks go with it. */
    @Query(
        "UPDATE server_items SET connectionId=:connectionId, folder=:folder, displayName=:name, nameSortKey=:nameSortKey, " +
            "pathSortKey=:pathSortKey WHERE itemId=:id",
    )
    suspend fun setPlace(id: Long, connectionId: String, folder: String, name: String, nameSortKey: String, pathSortKey: String)

    @Query("DELETE FROM server_items WHERE itemId=:id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM server_sources")
    suspend fun sources(): List<ServerSourceEntity>

    @Query("SELECT * FROM server_sources WHERE connectionId=:connectionId AND root=:root")
    suspend fun source(connectionId: String, root: String): ServerSourceEntity?

    @Query("SELECT * FROM server_sources WHERE isCut=1")
    fun observeCutSources(): Flow<List<ServerSourceEntity>>

    @Upsert
    suspend fun upsertSource(source: ServerSourceEntity)

    @Query("DELETE FROM server_sources WHERE connectionId=:connectionId")
    suspend fun deleteSources(connectionId: String)

    @Query("DELETE FROM server_sources WHERE connectionId=:connectionId AND root=:root")
    suspend fun deleteSource(connectionId: String, root: String)

    /** Between which dates the shown photos are, again each time one of them changes. */
    @Query(
        "SELECT (SELECT MIN(timelineSortMillis) FROM server_items WHERE missingSinceMillis IS NULL AND archivedAtMillis IS NULL) AS oldest, " +
            "(SELECT MAX(timelineSortMillis) FROM server_items WHERE missingSinceMillis IS NULL AND archivedAtMillis IS NULL) AS newest",
    )
    fun observeDates(): Flow<ServerDates>

    @RawQuery
    suspend fun numbers(query: SupportSQLiteQuery): List<Long>

    @RawQuery
    suspend fun dayCounts(query: SupportSQLiteQuery): List<TimelineDayCountRow>

    /** Only the photos of servers, with the columns of media_items. */
    @RawQuery(observedEntities = [ServerItemEntity::class])
    fun serverPagingSource(query: SupportSQLiteQuery): androidx.paging.PagingSource<Int, MediaItemEntity>

    @RawQuery(
        observedEntities = [
            MediaItemEntity::class, ArchivedMediaEntity::class, PhotoStackEntity::class, PhotoStackMemberEntity::class,
            ServerItemEntity::class,
        ],
    )
    fun timelineDayCounts(query: SupportSQLiteQuery): Flow<List<TimelineDayCountRow>>
}

/** Neither a favourite, nor archived, nor put in a kind of document, nor in a memory that the person kept. */
private const val NothingDecided =
    "isFavorite=0 AND archivedAtMillis IS NULL AND NOT EXISTS (SELECT 1 FROM document_annotations d " +
        "WHERE d.volumeName='$ServerItemsVolume' AND d.mediaStoreId=server_items.itemId) AND NOT EXISTS (SELECT 1 FROM moment_members mm JOIN moments mo ON mo.momentId=mm.momentId " +
        "WHERE mm.volumeName='$ServerItemsVolume' AND mm.mediaStoreId=server_items.itemId AND (mo.state='SAVED' OR mo.isUserEdited=1))"
