package com.librestatic.lightforge

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.cast.CastPrivacy
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsEngine
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.remotealbums.publicMimeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** One local MP4 that may repair the original video. */
internal data class RepairLocalVideo(val uri: Uri, val name: String)

/** Local MP4s of one folder of the device, as MediaStore groups them. */
internal data class RepairLocalFolder(val path: String, val videos: List<RepairLocalVideo>)

/** What a server folder offers to the picker: subfolders and MP4s, without private or original items. */
internal data class RepairRemoteFolder(
    val folders: List<String>,
    val videos: List<RemoteMediaRef>,
    val truncated: Boolean,
)

private const val Mp4Mime = "video/mp4"

/**
 * All local MP4 files the library can read, grouped by their folder. Rows that are in the trash or still
 * being written are left out, and so are the original video and anything that belongs to the private album.
 * Blocking: call it off the main thread.
 */
internal fun readLocalMp4Videos(context: Context, original: Uri): List<RepairLocalFolder> {
    val resolver = context.contentResolver
    val volumes =
        runCatching { MediaStore.getExternalVolumeNames(context) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: setOf(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val projection =
        arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
        )
    val selection =
        "(${MediaStore.MediaColumns.MIME_TYPE} = ? OR ${MediaStore.MediaColumns.MIME_TYPE} IS NULL)" +
            " AND ${MediaStore.MediaColumns.IS_PENDING} = 0" +
            " AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"
    val args = arrayOf(Mp4Mime)
    val byFolder = HashMap<String, MutableList<RepairLocalVideo>>()
    for (volume in volumes) {
        val collection = MediaStore.Video.Media.getContentUri(volume)
        resolver.query(collection, projection, selection, args, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            val bucketColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val name = cursor.getString(nameColumn) ?: continue
                val mime = cursor.getString(mimeColumn)
                if (!mime.isNullOrEmpty() && !mime.equals(Mp4Mime, ignoreCase = true)) continue
                if (mime.isNullOrEmpty() && !name.endsWith(".mp4", ignoreCase = true)) continue
                // A photo named .mp4 is listed by Android as a video.
                if (com.librestatic.lightforge.core.model.MislabelledMedia.find(volume, id)?.kind == com.librestatic.lightforge.core.model.MediaKind.Image) continue
                val uri = ContentUris.withAppendedId(collection, id)
                if (sameVideoItem(uri, original)) continue
                if (CastPrivacy.isPrivate(uri.toString(), uri.scheme, uri.authority)) continue
                val folder =
                    cursor.getString(pathColumn)?.trim('/')?.takeIf { it.isNotEmpty() }
                        ?: cursor.getString(bucketColumn)?.trim('/')?.takeIf { it.isNotEmpty() }
                        ?: ""
                byFolder.getOrPut(folder) { mutableListOf() } += RepairLocalVideo(uri, name)
            }
        }
    }
    return byFolder
        .map { (path, videos) -> RepairLocalFolder(path, videos.sortedBy { it.name.lowercase() }) }
        .sortedBy { it.path.lowercase() }
}

/** The configured root of the server, where browsing starts and where going back stops before leaving the server. */
internal suspend fun firstFolderForPicker(engine: RemoteAlbumsEngine, connectionId: String): RemotePath =
    withContext(Dispatchers.IO) {
        ensureActive()
        RemotePath.parse(requireNotNull(engine.connection(connectionId)).root)
    }

/**
 * Reads one folder of a server for the picker. Only subfolders and MP4 files are offered; the original
 * video and hidden items the library leaves out of folders stay out. Blocking: call it off the main thread.
 */
internal suspend fun readRemoteFolderForPicker(
    engine: RemoteAlbumsEngine,
    connectionId: String,
    path: RemotePath,
    original: Uri,
    context: Context,
): RepairRemoteFolder =
    withContext(Dispatchers.IO) {
        ensureActive()
        val root = RemotePath.parse(requireNotNull(engine.connection(connectionId)).root)
        require(root.contains(path))
        engine.sessions.retry(connectionId)
        val folder =
            engine.folders.load(
                connectionId,
                path,
                maxAgeMillis = 60_000,
                first = true,
                all = false,
            )
        ensureActive()
        val folders = if (path.segments.size >= RemotePath.MaxDepth) emptyList() else folder.folders.map { it.name }
        val videos =
            folder.media.filter { ref ->
                ref.kind == MediaKind.Video &&
                    ref.publicMimeType.equals(Mp4Mime, ignoreCase = true) &&
                    !sameVideoItem(RemoteMediaProvider.uri(context, ref), original)
            }
        RepairRemoteFolder(folders, videos, folder.truncated)
    }

/**
 * Whether two addresses name the same video. MediaStore can give the same row through its combined volume
 * ("external") or its own volume ("external_primary"); both are the same library item.
 */
internal fun sameVideoItem(first: Uri, second: Uri): Boolean {
    if (first == second) return true
    if (first.scheme != "content" || second.scheme != "content") return false
    if (first.authority != "media" || second.authority != "media") return false
    val a = first.pathSegments
    val b = second.pathSegments
    if (a.size != 4 || b.size != 4) return false
    if (a[1] != "video" || b[1] != "video" || a[2] != "media" || b[2] != "media" || a[3] != b[3]) return false
    return a[0] == b[0] || a[0] == MediaStore.VOLUME_EXTERNAL || b[0] == MediaStore.VOLUME_EXTERNAL
}
