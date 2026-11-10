package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupController
import com.librestatic.lightforge.feature.scheduledbackup.AlbumOption
import com.librestatic.lightforge.feature.scheduledbackup.ScheduledBackupSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Own servers screen section: scheduled automatic backup to the saved servers. */
@Composable
internal fun ScheduledBackupRoute(controller: RemoteBackupController) {
    val context = LocalContext.current
    val scheduleStore = remember { ScheduledBackupStores.schedule(context) }
    val statusStore = remember { ScheduledBackupStores.status(context) }
    val schedule by scheduleStore.schedule.collectAsState()
    val status by statusStore.status.collectAsState()
    val profiles by controller.profiles.collectAsState()
    var albums by remember { mutableStateOf<List<AlbumOption>>(emptyList()) }
    LaunchedEffect(Unit) {
        albums =
            withContext(Dispatchers.IO) {
                runCatching {
                        GalleryDatabaseFactory.open(context).libraryDao().scheduledBackupAlbums()
                    }
                    .getOrDefault(emptyList())
                    .map { AlbumOption(it.bucketId, it.name ?: it.bucketId.toString(), it.itemCount) }
            }
    }
    ScheduledBackupSettings(
        schedule = schedule,
        status = status,
        profiles = profiles,
        albums = albums,
        onScheduleChange = { next ->
            scheduleStore.update { next }
            ScheduledBackupInstaller.apply(context, next)
        },
        onBackUpNow = { ScheduledBackupInstaller.backUpNow(context) },
        onCancel = { GalleryScheduledBackupWorker.cancelRunning() },
    )
}
