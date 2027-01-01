package com.librestatic.lightforge

import android.app.Application
import android.content.Context
import android.content.ComponentCallbacks2
import android.net.Uri
import android.provider.MediaStore
import com.librestatic.lightforge.core.editing.image.grade.PhotoGraders
import com.librestatic.lightforge.core.ml.DetectedContentRuntime
import com.librestatic.lightforge.core.ml.ModelDownloads
import com.librestatic.lightforge.core.model.DeviceVolumes
import com.librestatic.lightforge.feature.petrecognition.PetModelDownloadWorker
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotealbums.RemoteInUse
import com.librestatic.lightforge.core.ml.ServerPhotoAnalysisWorker
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.feature.settings.LegacyAppLanguage
import com.librestatic.lightforge.feature.viewer.OwnVideos
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class LightforgeApplication : Application(), RemoteAlbumsHost, OwnVideos {
    override val remoteAlbums by lazy { createRemoteAlbumsEngine(this) }

    internal val serverPhotos by lazy { ServerPhotos(this) { remoteAlbums } }

    override fun ownVideo(uri: Uri) = RemoteMediaProvider.video(this, uri)

    override fun isServerVideo(uri: Uri) = RemoteMediaProvider.connectionOf(this, uri) != null

    override fun isServerGone(uri: Uri) = RemoteMediaProvider.connectionOf(this, uri)?.let(remoteAlbums.sessions::isGone) == true

    override fun tryServerAgain(uri: Uri) {
        RemoteMediaProvider.connectionOf(this, uri)?.let(remoteAlbums.sessions::retry)
    }

    // Below Android 13 the per-app language is applied here too, so workers and notifications
    // started after the next process start use it.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LegacyAppLanguage.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        DeviceVolumes.install { MediaStore.getExternalVolumeNames(this) }
        com.librestatic.lightforge.core.model.MislabelledMedia.install(java.io.File(noBackupFilesDir, "mislabelled-media.tsv"))
        RemoteInUse.watch(this)
        DetectedContentRuntime.install(this)
        com.librestatic.lightforge.feature.cast.CastStartup.clearStaleCache(this)
        DocumentAutoArchiveWorker.install(this)
        // Only what is already here: this never asks a server for a photo.
        ServerPhotoAnalysisWorker.install { photo -> remoteAlbums.originals.saved(photo.ref()) }
        ScheduledBackupInstaller.install(this)
        PrivateAlbumShortcut.install(this)
        ImportAttachOffer.install(this)
        com.librestatic.lightforge.feature.widget.MemoryWidgetRefresh.install(this)
        com.librestatic.lightforge.feature.petrecognition.PetIdentityRuntime.install { context ->
            GalleryPetIdentityRepository(com.librestatic.lightforge.core.database.GalleryDatabaseFactory.open(context), context.contentResolver)
        }
        ModelDownloads.install(this, listOf(PetModelDownloadWorker::updateIfNeeded))
    }

    // The photo editor's GL context is rebuilt on demand, so it goes as soon as the UI is hidden.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) PhotoGraders.trim(this)
    }
}
