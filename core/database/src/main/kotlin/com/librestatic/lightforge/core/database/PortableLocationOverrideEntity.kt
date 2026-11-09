package com.librestatic.lightforge.core.database

import androidx.room.*

/**
 * A location the user chose for an item whose file is never written (videos). It overlays the EXIF cache in
 * the Places queries and, like a date choice, never attaches to a reused MediaStore identity.
 */
@Entity(tableName = "portable_location_overrides", primaryKeys = ["volumeName", "mediaStoreId"],
    foreignKeys = [ForeignKey(entity = MediaItemEntity::class, parentColumns = ["volumeName", "mediaStoreId"],
        childColumns = ["volumeName", "mediaStoreId"], onDelete = ForeignKey.CASCADE)])
data class PortableLocationOverrideEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val generationAdded: Long,
    val latitude: Double,
    val longitude: Double,
)

@Dao
interface PortableLocationOverrideDao {
    @Upsert suspend fun put(value: PortableLocationOverrideEntity)
    @Query("SELECT * FROM portable_location_overrides WHERE volumeName=:volume AND mediaStoreId=:id")
    suspend fun get(volume: String, id: Long): PortableLocationOverrideEntity?
    @Query("DELETE FROM portable_location_overrides WHERE volumeName=:volume AND mediaStoreId=:id")
    suspend fun remove(volume: String, id: Long): Int
}
