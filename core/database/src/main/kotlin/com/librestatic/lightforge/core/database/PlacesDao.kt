package com.librestatic.lightforge.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** The position of an item: a library override (videos, or an image whose EXIF row is absent) beats the EXIF cache. */
private const val PlaceLat = "COALESCE(o.latitude,e.latitude)"
private const val PlaceLon = "COALESCE(o.longitude,e.longitude)"
private const val EligiblePlaces = """ FROM media_items m LEFT JOIN media_exif_cache e
    ON e.volumeName=m.volumeName AND e.mediaStoreId=m.mediaStoreId
    AND e.generationModified=m.generationModified AND e.locationReadWithPermission=1
    LEFT JOIN portable_location_overrides o ON o.volumeName=m.volumeName AND o.mediaStoreId=m.mediaStoreId
    WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType IN (1,3)
    AND COALESCE(o.latitude,e.latitude) BETWEEN -90.0 AND 90.0
    AND COALESCE(o.longitude,e.longitude) BETWEEN -180.0 AND 180.0
    AND NOT EXISTS(SELECT 1 FROM archived_media a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId) """
private const val PlacesViewport = """ AND COALESCE(o.latitude,e.latitude) BETWEEN :south AND :north
    AND ((:west<=:east AND COALESCE(o.longitude,e.longitude) BETWEEN :west AND :east)
      OR (:west>:east AND (COALESCE(o.longitude,e.longitude)>=:west OR COALESCE(o.longitude,e.longitude)<=:east)))
    AND (:startMillis IS NULL OR m.timelineSortMillis>=:startMillis)
    AND (:endMillis IS NULL OR m.timelineSortMillis<:endMillis) """

data class PlacesMediaRow(val volumeName: String,val mediaStoreId: Long,val latitude: Double,
    val longitude: Double,val timelineSortMillis: Long,val generationModified: Long,
    val mediaType: Int,val displayName: String?,val durationMillis: Long,val isFavorite: Boolean,val needsProbe: Boolean)
data class PlacesMediaSnapshot(val rows: List<PlacesMediaRow>,val total: Long)

/** Geotagged media grouped into ~0.1 degree cells (about 11 km), for place suggestions. */
data class PlaceCellRow(val latitude: Double, val longitude: Double, val itemCount: Long)

@Dao
interface PlacesDao {
    /** Busiest cells first; the cap bounds the geocoding work however large the library is. */
    @Query("SELECT ROUND(" + PlaceLat + ",1) AS latitude, ROUND(" + PlaceLon + ",1) AS longitude, COUNT(*) AS itemCount" +
        EligiblePlaces + " GROUP BY ROUND(" + PlaceLat + ",1), ROUND(" + PlaceLon + ",1) ORDER BY itemCount DESC LIMIT :limit")
    suspend fun placeCells(limit: Int): List<PlaceCellRow>

    /** Observes these tables without scanning all rows. Consumers turn each invalidation into an epoch. */
    @Query("""SELECT EXISTS(SELECT 1 FROM media_items LIMIT 1)
        + EXISTS(SELECT 1 FROM media_exif_cache LIMIT 1)
        + EXISTS(SELECT 1 FROM portable_location_overrides LIMIT 1)
        + EXISTS(SELECT 1 FROM archived_media LIMIT 1)""")
    fun observeInputs(): Flow<Int>

    /** Keyset traversal prevents corrupt/unsupported files from blocking later photos. */
    @Query("""SELECT m.* FROM media_items m LEFT JOIN media_exif_cache e
        ON e.volumeName=m.volumeName AND e.mediaStoreId=m.mediaStoreId
        WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType=1
        AND (m.volumeName>:afterVolume OR (m.volumeName=:afterVolume AND m.mediaStoreId>:afterId))
        AND NOT EXISTS(SELECT 1 FROM archived_media a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId)
        AND (e.mediaStoreId IS NULL OR e.generationModified<>m.generationModified OR e.locationReadWithPermission=0)
        ORDER BY m.volumeName,m.mediaStoreId LIMIT :limit""")
    suspend fun pendingExifPage(afterVolume:String,afterId:Long,limit:Int):List<MediaItemEntity>

    /** Every photo that has a usable position; only grows while locations are being read. */
@Query("SELECT COUNT(*)" + EligiblePlaces)
fun observeLocatedCount(): Flow<Int>

/** Photos whose location has not been read yet, or could not be read; see [pendingExifPage]. */
@Query("""SELECT COUNT(*) FROM media_items m LEFT JOIN media_exif_cache e
ON e.volumeName=m.volumeName AND e.mediaStoreId=m.mediaStoreId
WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType=1
AND NOT EXISTS(SELECT 1 FROM archived_media a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId)
AND (e.mediaStoreId IS NULL OR e.generationModified<>m.generationModified OR e.locationReadWithPermission=0)""")
fun observeUnreadLocationCount(): Flow<Int>

@Query("SELECT DISTINCT CAST(strftime('%Y',m.timelineSortMillis/1000.0,'unixepoch') AS INTEGER)" + EligiblePlaces +
        " AND strftime('%Y',m.timelineSortMillis/1000.0,'unixepoch') IS NOT NULL ORDER BY 1 DESC")
    suspend fun years(): List<Int>

    @Query("SELECT COUNT(*)" + EligiblePlaces + PlacesViewport)
    suspend fun count(south:Double,north:Double,west:Double,east:Double,startMillis:Long?,endMillis:Long?):Long

    @Query("SELECT m.volumeName,m.mediaStoreId," + PlaceLat + " AS latitude," + PlaceLon + " AS longitude,m.timelineSortMillis,m.generationModified," +
        "m.mediaType,m.displayName,m.durationMillis,m.isFavorite,m.needsProbe" +
        EligiblePlaces + PlacesViewport + " ORDER BY m.timelineSortMillis DESC,m.volumeName,m.mediaStoreId LIMIT :limit")
    suspend fun page(south:Double,north:Double,west:Double,east:Double,startMillis:Long?,endMillis:Long?,limit:Int):List<PlacesMediaRow>

    @Transaction
    suspend fun snapshot(south:Double,north:Double,west:Double,east:Double,startMillis:Long?,endMillis:Long?,limit:Int):PlacesMediaSnapshot {
        require(limit in 1..2000)
        require(south.isFinite() && north.isFinite() && west.isFinite() && east.isFinite())
        require(south in -90.0..90.0 && north in south..90.0 && west in -180.0..180.0 && east in -180.0..180.0)
        require(startMillis==null || endMillis==null || startMillis<endMillis)
        val rows=page(south,north,west,east,startMillis,endMillis,limit)
        return PlacesMediaSnapshot(rows,count(south,north,west,east,startMillis,endMillis))
    }
}
