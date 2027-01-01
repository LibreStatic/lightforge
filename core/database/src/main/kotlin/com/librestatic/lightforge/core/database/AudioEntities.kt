package com.librestatic.lightforge.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Audio files of the device. Kept out of media_items so that no query about photos and videos has to leave
 * them out. The columns both tables have share name and type, so a later mixed view can join them with UNION ALL.
 *
 * Everything here is read again from MediaStore when needed; nothing the person decided is stored in it.
 */
@Entity(
    tableName = "audio_items",
    primaryKeys = ["volumeName", "mediaStoreId"],
    indices = [
        Index(
            name = "index_audio_timeline_keyset",
            value = ["timelineSortMillis", "mediaStoreId", "volumeName"],
            orders = [Index.Order.DESC, Index.Order.DESC, Index.Order.DESC],
        ),
        Index(name = "index_audio_volume_bucket", value = ["volumeName", "bucketId"]),
        Index(name = "index_audio_volume_relative_path", value = ["volumeName", "relativePath"]),
    ],
)
data class AudioItemEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    /** [com.librestatic.lightforge.core.model.AudioKind.key]. Every kind is stored; the person's choice filters the reads. */
    val kind: String,
    val mimeType: String?,
    val displayName: String?,
    val title: String?,
    val artist: String?,
    val album: String?,
    val albumId: Long?,
    val trackNumber: Int?,
    val sizeBytes: Long,
    val durationMillis: Long,
    val dateTakenMillis: Long?,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val timelineSortMillis: Long,
    val generationAdded: Long,
    val generationModified: Long,
    val bucketId: Long?,
    val bucketDisplayName: String?,
    val relativePath: String?,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    val dateExpiresSeconds: Long?,
    /** False while the audio permission is off or the drive is not connected. */
    val isAccessible: Boolean,
    val lastSeenScanId: Long,
    val nameSortKey: String = nameSortKey(displayName),
    val pathSortKey: String = pathSortKey(volumeName, relativePath, displayName),
)

/** How far the audio of a volume has been read; apart from media_store_checkpoints, which follows photos and videos. */
@Entity(tableName = "audio_checkpoints")
data class AudioCheckpointEntity(
    @PrimaryKey val volumeName: String,
    val providerVersion: String,
    val generation: Long,
    val lastScannedId: Long,
    val activeScanId: Long?,
    val scanState: String,
    val lastSuccessfulSyncMillis: Long?,
)
