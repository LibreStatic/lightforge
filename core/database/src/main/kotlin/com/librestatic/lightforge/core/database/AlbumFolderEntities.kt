package com.librestatic.lightforge.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A virtual grouping of albums. Name uniqueness among siblings is enforced by the repository because SQLite
 * treats NULL parents as distinct in a unique index.
 */
@Entity(
    tableName = "album_folders",
    foreignKeys = [
        ForeignKey(
            entity = AlbumFolderEntity::class,
            parentColumns = ["folderId"],
            childColumns = ["parentFolderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(name = "index_album_folders_parent", value = ["parentFolderId"])],
)
data class AlbumFolderEntity(
    @PrimaryKey(autoGenerate = true) val folderId: Long = 0,
    val parentFolderId: Long?,
    val name: String,
    val normalizedName: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/** Kind 'V' = virtual album (albumRef = albumId, volumeName = ''); 'P' = device bucket (albumRef = bucketId). */
@Entity(
    tableName = "album_folder_members",
    primaryKeys = ["kind", "volumeName", "albumRef"],
    foreignKeys = [
        ForeignKey(
            entity = AlbumFolderEntity::class,
            parentColumns = ["folderId"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(name = "index_album_folder_members_folder", value = ["folderId"])],
)
data class AlbumFolderMemberEntity(
    val kind: String,
    val volumeName: String,
    val albumRef: Long,
    val folderId: Long,
) {
    companion object {
        const val Virtual = "V"
        const val Physical = "P"
    }
}

/** A live (non-orphan) member with the cover used by the folder mosaic. */
data class AlbumFolderMemberCoverRow(
    val kind: String,
    val volumeName: String,
    val albumRef: Long,
    val folderId: Long,
    val coverVolumeName: String?,
    val coverMediaStoreId: Long?,
)

/** A folder id with its depth below a subtree root (0 = the root itself). */
data class AlbumFolderDepthRow(val folderId: Long, val depth: Int)
