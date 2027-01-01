package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.typeForName
import com.librestatic.lightforge.feature.remotealbums.isAudio
import android.Manifest
import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.AndroidRemoteCredentialVault
import com.librestatic.lightforge.feature.remotealbums.EngineRemotePictures
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsController
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsEngine
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotealbums.RemoteDeviceSaver
import com.librestatic.lightforge.feature.remotealbums.RemoteFileChanges
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.core.mediastore.LocalShareSanitizer
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import com.librestatic.lightforge.feature.remotealbums.RemoteDestructiveLock
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.remotealbums.RemoteFolderPlaces
import com.librestatic.lightforge.feature.remotealbums.RemoteScreen
import com.librestatic.lightforge.feature.remotealbums.RemoteTransferKind
import com.librestatic.lightforge.feature.remotealbums.RemoteUpload
import com.librestatic.lightforge.feature.remotealbums.publicMimeType
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import com.librestatic.lightforge.feature.viewer.AppAudioPlayer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

internal fun createRemoteAlbumsEngine(context: Context) =
    RemoteAlbumsEngine(
        context,
        AndroidRemoteCredentialVault(context),
        savedConnections = { RemoteBackupProfiles.read(context) },
        saveConnection = { RemoteBackupProfiles.add(context, it) },
        updateConnection = { RemoteBackupProfiles.update(context, it) },
        identityAccepted = { server, shown -> acceptServerIdentity(context, server, shown) },
        networkAllowed = { ownStorageNetworkAllowed(context) },
    ).also { engine ->
        engine.onGone = { connectionId, path ->
            MainScope().launch { removeGoneAudio(AppAudioPlayer.get(context), connectionId, path, engine::known) }
        }
    }

/** Remote albums for the whole activity: Collections, the folder explorer and the screens share it. */
internal class RemoteAlbumsViewModel(application: Application) : AndroidViewModel(application) {
    val engine = (application as RemoteAlbumsHost).remoteAlbums
    val pictures = EngineRemotePictures(engine)
    private val settings = GallerySettingsRepository(application).settings
    val controller =
        RemoteAlbumsController(
            engine,
            viewModelScope,
            uri = { RemoteMediaProvider.uri(application, it) },
            saver = GalleryRemoteSaver(application.contentResolver),
            lock = RemoteDestructiveLock { settings.first().security.destructiveActionLockEnabled },
        )

    val sharing = RemoteSharing(
        withoutLocation = { settings.first().operations.shareWithoutLocationByDefault },
        original = { SharedCopy(RemoteMediaProvider.uri(application, it), it.publicMimeType) },
        clean = { ref ->
            LocalShareSanitizer(application).prepare(RemoteMediaProvider.uri(application, ref), ref.kind).let { SharedCopy(it.uri, it.mimeType) }
        },
    )

    val places = RemoteFolderPlaces()

    val videoPositions = ServerVideoPositions(File(application.noBackupFilesDir, "remote-albums/video-positions.txt"))

    private var openedFrom = SurfaceRoute.Root

    /** Where Back goes from the first screen. A new album is shown in Collections, wherever it was added from. */
    fun returnTo() = if (controller.added.value.isEmpty()) openedFrom else SurfaceRoute.Root

    init {
        viewModelScope.launch {
            engine.transfers.state
                .map { it != null && !it.finished && it.kind in setOf(RemoteTransferKind.Upload, RemoteTransferKind.Download) }
                .distinctUntilChanged()
                .collectLatest { running ->
                    if (running) {
                        // A short one ends before a notification would be of any use.
                        delay(1_500)
                        RemoteTransferWorker.keepAwake(application)
                    }
                }
        }
    }

    fun open(screen: RemoteScreen, from: SurfaceRoute) {
        controller.close()
        places.forget()
        // One that was never seen, because its section is hidden, does not count for this visit.
        controller.forgetAdded()
        openedFrom = from
        controller.open(screen)
    }
}

/** Saves to Pictures, Movies or Music, in a folder named after the album. */
private class GalleryRemoteSaver(private val resolver: ContentResolver) : RemoteDeviceSaver {
    override fun save(ref: RemoteMediaRef, albumName: String, write: (OutputStream) -> Unit) {
        val name = RemoteFileChanges.safeName(ref.name)
        // Android refuses a file in the place of another kind, and goes by the ending of the name.
        val type = typeForName(name, ref.publicMimeType)
        val video = if (type == ref.publicMimeType) ref.kind == MediaKind.Video else type.startsWith("video/")
        val (collection, base) =
            when {
                ref.isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MUSIC
                video -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES
                else -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_PICTURES
            }
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$base/${RemoteFileChanges.safeName(albumName.ifBlank { "Lightforge" })}")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        val uri =
            try {
                resolver.insert(collection, values)
            } catch (error: IllegalArgumentException) {
                throw IOException(error)
            } ?: throw IOException("The gallery did not accept the file")
        try {
            (resolver.openOutputStream(uri, "w") ?: throw IOException("The new file could not be opened")).use(write)
            // Before it is published: Android reads the date of the file at that moment.
            runCatching { keepFileDate(uri, ref.modifiedMillis) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    /** For files that do not say when they were taken. Android takes that date from the file and refuses it from apps. */
    private fun keepFileDate(uri: Uri, millis: Long) {
        if (millis <= 0) return
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) File(cursor.getString(0)).setLastModified(millis)
        }
    }
}

/** What the system picker returned, ready to send. Reads the names and sizes: call it off the main thread. */
internal fun remoteUploads(context: Context, uris: List<Uri>): List<RemoteUpload> =
    uris.mapNotNull { uri ->
        runCatching {
            var name: String? = null
            var size = -1L
            var modified = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use
                fun column(name: String) = cursor.getColumnIndex(name).takeIf { it >= 0 && !cursor.isNull(it) }
                column(OpenableColumns.DISPLAY_NAME)?.let { name = cursor.getString(it) }
                column(OpenableColumns.SIZE)?.let { size = cursor.getLong(it) }
                column(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.let { modified = cursor.getLong(it) }
            }
            RemoteUpload(name ?: uri.lastPathSegment ?: "photo", size, modified) { openComplete(context, uri) }
        }.getOrNull()
    }

/** With the place where the photo was taken, which Android removes unless it is asked for. */
private fun openComplete(context: Context, uri: Uri): InputStream {
    val resolver = context.contentResolver
    if (context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED) {
        val original = runCatching { MediaStore.setRequireOriginal(MediaStore.getMediaUri(context, uri)!!) }.getOrNull()
        original?.let { runCatching { resolver.openInputStream(it) }.getOrNull() }?.let { return it }
    }
    return resolver.openInputStream(uri) ?: throw IOException("The file could not be opened")
}
