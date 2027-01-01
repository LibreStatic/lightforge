package com.librestatic.lightforge

import com.librestatic.lightforge.core.data.ServerAudioRepository
import com.librestatic.lightforge.core.data.ServerFile
import com.librestatic.lightforge.core.data.ServerItemsRepository
import com.librestatic.lightforge.core.data.ServerSound
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.remotealbums.RemoteIndexedPhoto
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaTypes
import com.librestatic.lightforge.feature.remotealbums.RemotePhotosIndex

/** Puts what the server screens read in the library that Photos shows. */
internal class ServerPhotosIndex(private val items: ServerItemsRepository, private val audio: ServerAudioRepository) : RemotePhotosIndex {
    override suspend fun begin(connectionId: String, root: RemotePath, address: String) =
        items.begin(connectionId, root.toString(), address)

    override suspend fun completedAt(connectionId: String, root: RemotePath, rules: String) =
        items.completedAt(connectionId, root.toString(), rules)

    override suspend fun save(connectionId: String, folder: RemotePath, photos: List<RemoteIndexedPhoto>, whole: Boolean) =
        items.saveFolder(connectionId, folder.toString(), photos.map { it.file() }, whole)

    override suspend fun saveSounds(connectionId: String, folder: RemotePath, sounds: List<RemoteIndexedPhoto>, whole: Boolean) =
        audio.saveFolder(
            connectionId, folder.toString(),
            sounds.map { ServerSound(it.ref.name, it.ref.mimeType, it.ref.size, it.ref.modifiedMillis, it.fileDateMillis) }, whole,
        )

    override suspend fun finish(connectionId: String, root: RemotePath, rules: String, seen: Set<RemotePath>, unread: Set<RemotePath>, cut: Boolean) {
        val read = seen.mapTo(HashSet()) { it.toString() }
        val unknown = unread.mapTo(HashSet()) { it.toString() }
        audio.finish(connectionId, root.toString(), read, unknown)
        items.finish(connectionId, root.toString(), rules, read, unknown, cut)
    }

    override suspend fun show(
        servers: Set<String>?,
        collections: Set<Pair<String, RemotePath>>,
        shown: (connectionId: String, folder: RemotePath) -> Boolean,
    ) {
        val isShown = { connectionId: String, folder: String -> shown(connectionId, RemotePath(folder.split('/').filter { it.isNotEmpty() })) }
        audio.show(servers, isShown)
        items.show(servers, collections.mapTo(HashSet()) { it.first to it.second.toString() }, isShown)
    }

    override suspend fun learn(photo: RemoteIndexedPhoto, width: Int, height: Int, durationMillis: Long, takenMillis: Long?) {
        val ref = photo.ref
        val folder = ref.path.parent ?: return
        items.learn(
            ref.connectionId, folder.toString(), ref.name, ref.size, ref.modifiedMillis, width, height, durationMillis, takenMillis,
            photo.fileDateMillis,
        )
    }

    override suspend fun moved(connectionId: String, from: RemotePath, to: RemotePath) {
        audio.moved(connectionId, from.toString(), to.toString())
        items.moved(connectionId, from.toString(), to.toString())
    }

    override suspend fun deleted(connectionId: String, path: RemotePath) {
        audio.deleted(connectionId, path.toString())
        items.deleted(connectionId, path.toString())
    }

    private fun RemoteIndexedPhoto.file() =
        ServerFile(
            name = ref.name,
            isVideo = ref.kind == MediaKind.Video,
            mimeType = ref.mimeType,
            sizeBytes = ref.size,
            modifiedMillis = ref.modifiedMillis,
            isAnimated = RemoteMediaTypes.isAnimated(ref.mimeType),
            fileDateMillis = fileDateMillis,
        )
}
