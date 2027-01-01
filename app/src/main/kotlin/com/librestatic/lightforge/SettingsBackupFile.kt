package com.librestatic.lightforge

import android.content.Context
import android.provider.MediaStore
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.preferences.FavoriteBackupRecord
import com.librestatic.lightforge.core.preferences.GalleryBackupCodec
import org.json.JSONObject

/**
 * The settings file: the same for an export by hand and for the one kept beside the copies on a server. It has
 * the servers and their albums, and never a password or a key.
 */
internal fun settingsBackupFile(
    context: Context,
    settings: JSONObject,
    favorites: List<MediaItemEntity>,
    createdAtMillis: Long = System.currentTimeMillis(),
): String =
    GalleryBackupCodec.encode(
        settings,
        favorites.map { it.toFavoriteBackupRecord() },
        createdAtMillis,
        remoteServers = remoteServersSection(context),
    ).toString(2)

internal fun MediaItemEntity.toFavoriteBackupRecord() = FavoriteBackupRecord(
    volumeName = volumeName,
    mediaStoreId = mediaStoreId,
    mediaKind = if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) "video" else "image",
    displayName = displayName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    dateTakenMillis = dateTakenMillis,
    dateModifiedSeconds = dateModifiedSeconds,
    relativePath = relativePath,
)
