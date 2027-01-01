package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.isServer
import kotlinx.coroutines.flow.Flow

/**
 * What the app itself remembers about a photo, wherever the photo is. Being a favourite is only here for the ones of
 * servers: Android remembers it for the photos of the device, after asking the person.
 */
class LibraryMarks(private val archive: GalleryArchiveRepository, private val servers: ServerItemsRepository) {
    suspend fun setArchived(keys: Collection<MediaKey>, archived: Boolean) {
        val (onServers, onDevice) = keys.partition { it.isServer }
        if (onDevice.isNotEmpty()) archive.setArchived(onDevice, archived)
        if (onServers.isNotEmpty()) servers.setArchived(onServers.map { it.mediaStoreId }, archived)
    }

    fun isArchived(key: MediaKey): Flow<Boolean> =
        if (key.isServer) servers.isArchived(key.mediaStoreId) else archive.isArchived(key)

    /** Only for [keys] of servers; false when one of them is on the device, and then nothing changes. */
    suspend fun setServerFavorite(keys: Collection<MediaKey>, favorite: Boolean): Boolean {
        if (!keys.all { it.isServer }) return false
        servers.setFavorite(keys.map { it.mediaStoreId }, favorite)
        return true
    }
}
