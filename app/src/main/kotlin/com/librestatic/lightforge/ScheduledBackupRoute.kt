package com.librestatic.lightforge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupController
import com.librestatic.lightforge.feature.scheduledbackup.AlbumOption
import com.librestatic.lightforge.feature.scheduledbackup.BackupStatusCard
import com.librestatic.lightforge.feature.scheduledbackup.ScheduledBackupSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Own servers screen section: scheduled automatic backup to the saved servers. */
@Composable
internal fun ScheduledBackupRoute(controller: RemoteBackupController) {
    val context = LocalContext.current
    val scheduleStore = remember { ScheduledBackupStores.schedule(context) }
    val statusFlow = remember { ScheduledBackupStores.statusFlow(context) }
    val schedule by scheduleStore.schedule.collectAsState()
    val status by statusFlow.collectAsState(initial = remember { ScheduledBackupStores.status(context).status.value })
    val profiles by controller.profiles.collectAsState()
    fun locationGranted() =
        context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
    val gate = remember { LocationAccessGate { locationGranted() } }
    LocationAccessLauncher(gate)
    var granted by remember { mutableStateOf(locationGranted()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = locationGranted()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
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
            val enabling = next.isPeriodic && !schedule.isPeriodic
            val save = {
                scheduleStore.update { next }
                ScheduledBackupInstaller.apply(context, next)
            }
            // Enabling asks for the location permission first; the schedule is applied whatever the answer.
            if (enabling) {
                gate.run {
                    granted = locationGranted()
                    save()
                }
            } else {
                save()
            }
        },
    )
}

/** Top-of-screen status card for the Own servers screen: last, pending and next backup plus run actions. */
@Composable
internal fun BackupStatusHeaderRoute(controller: RemoteBackupController) {
    val context = LocalContext.current
    val scheduleStore = remember { ScheduledBackupStores.schedule(context) }
    val statusFlow = remember { ScheduledBackupStores.statusFlow(context) }
    val schedule by scheduleStore.schedule.collectAsState()
    val status by statusFlow.collectAsState(initial = remember { ScheduledBackupStores.status(context).status.value })
    val profiles by controller.profiles.collectAsState()
    fun locationGranted() =
        context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
    val gate = remember { LocationAccessGate { locationGranted() } }
    LocationAccessLauncher(gate)
    var granted by remember { mutableStateOf(locationGranted()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = locationGranted()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    BackupStatusCard(
        schedule = schedule,
        status = status,
        profiles = profiles,
        onBackUpNow = { ScheduledBackupInstaller.backUpNow(context) },
        onCancel = { GalleryScheduledBackupWorker.cancelRunning() },
        locationMissing = schedule.isPeriodic && !granted,
        onAllowLocation = {
            gate.run {
                granted = locationGranted()
                if (!granted) {
                    // Permanently denied: the system dialog no longer shows, so send the user to the settings.
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        },
    )
}
